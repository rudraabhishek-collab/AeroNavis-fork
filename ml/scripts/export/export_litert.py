#!/usr/bin/env python3
"""Export CausalSpeedChangeTCN (#38/#39) to float32 and INT8 LiteRT models (Issue #40).

Run with a Python environment that has TensorFlow and ai-edge-litert (or tensorflow.lite)
installed. Binary .tflite artifacts default to gitignored ml/outputs/export/.

Usage:
    python ml/scripts/export/export_litert.py --output-dir ml/outputs/export
"""

from __future__ import annotations

import argparse
import hashlib
import json
import platform
import sys
import time
from pathlib import Path
from typing import Any

import numpy as np

REPO_ROOT = Path(__file__).resolve().parents[3]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))
sys.path.insert(0, str(REPO_ROOT / "ml" / "scripts" / "car-experiments"))

from run_ledger import verify_no_holdout_leakage

from ml.scripts.export.compatibility import (
    EXPECTED_CHANNELS,
    EXPECTED_OUTPUT_NAMES,
    PREPROCESSING_VERSION,
    SCHEMA_VERSION,
    UNCERTAINTY_TYPE,
    bytes_sha256,
    compute_norm_stats,
    decide_promotion,
    dequantize_int8,
    evaluate_numerical_comparison,
    normalize_windows,
    quantize_int8,
    validate_compatibility_manifest,
)
from ml.src.models.tcn.causal_tcn import CausalSpeedChangeTCN

GRAVITY_MPS2 = 9.80665
SEQ_LEN = 200
NUM_CHANNELS = 6


def _load_json(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def build_frozen_checkpoint(model_cfg: dict[str, Any], expected_sha256: str) -> tuple[CausalSpeedChangeTCN, str]:
    """Reproduce the exact frozen synthetic checkpoint from #38/#39 (seed=42)."""
    seed = int(model_cfg["seed"])
    rng = np.random.default_rng(seed)
    model = CausalSpeedChangeTCN(
        in_channels=NUM_CHANNELS,
        channels=list(model_cfg["channels"]),
        kernel_size=int(model_cfg["kernel_size"]),
        dilations=list(model_cfg["dilations"]),
        sigma_floor_mps=float(model_cfg["sigma_floor_mps"]),
        seed=seed,
    )
    x_train = rng.normal(0.0, 0.5, size=(4, SEQ_LEN, NUM_CHANNELS))
    y_train = rng.normal(0.0, 1.0, size=(4,))
    model.train_step_head(x_train, y_train, lr=float(model_cfg["learning_rate"]))

    # BLAS reductions can differ by a few ULPs across CPUs. Check training
    # numerically, but export only the exact, digest-verified #39 head.
    frozen = _load_json(REPO_ROOT / "ml/configs/synthetic_head_issue39.json")
    weight = np.asarray(frozen["head_weight"], dtype="<f8")
    bias = np.asarray(frozen["head_bias"], dtype="<f8")
    checkpoint_sha256 = hashlib.sha256(weight.tobytes() + bias.tobytes()).hexdigest()
    if checkpoint_sha256 != expected_sha256:
        raise RuntimeError(
            f"Frozen checkpoint digest mismatch: got {checkpoint_sha256}, expected {expected_sha256}"
        )
    for trained, reference in ((model.head_weight, weight), (model.head_bias, bias)):
        if trained.shape != reference.shape or not np.allclose(
            trained, reference, rtol=1e-12, atol=1e-14
        ):
            raise RuntimeError("Synthetic training diverged from frozen checkpoint")
    model.head_weight[...] = weight
    model.head_bias[...] = bias
    return model, checkpoint_sha256


def _make_synthetic_drive_windows(
    count: int,
    seed: int,
    split: str,
    include_edge_probes: bool = False,
) -> tuple[np.ndarray, list[str], list[str]]:
    """Generate synthetic VEHICLE_FLU 100 Hz windows across driving regimes."""
    rng = np.random.default_rng(seed)
    t = np.linspace(0.0, 1.99, SEQ_LEN, dtype=np.float64)
    windows = np.zeros((count, SEQ_LEN, NUM_CHANNELS), dtype=np.float64)
    regimes: list[str] = []

    for i in range(count):
        if include_edge_probes and i == 0:
            # Stationary zero-motion
            w = np.tile([0.0, 0.0, GRAVITY_MPS2, 0.0, 0.0, 0.0], (SEQ_LEN, 1))
            regime = "stationary_zero"
        elif include_edge_probes and i == 1:
            # Constant-velocity ambiguity probe (identical IMU to stationary_zero)
            w = np.tile([0.0, 0.0, GRAVITY_MPS2, 0.0, 0.0, 0.0], (SEQ_LEN, 1))
            regime = "constant_velocity_ambiguity"
        elif include_edge_probes and i == 2:
            # Hard braking maneuver
            w = np.zeros((SEQ_LEN, NUM_CHANNELS), dtype=np.float64)
            w[:, 0] = -4.5 + 0.3 * np.sin(2.0 * np.pi * 1.5 * t)
            w[:, 2] = GRAVITY_MPS2 + 0.2 * np.cos(2.0 * np.pi * 3.0 * t)
            w[:, 5] = 0.05 * np.sin(2.0 * np.pi * 0.5 * t)
            regime = "hard_braking"
        elif include_edge_probes and i == 3:
            # Sustained turn + acceleration
            w = np.zeros((SEQ_LEN, NUM_CHANNELS), dtype=np.float64)
            w[:, 0] = 2.1 + 0.2 * np.sin(2.0 * np.pi * 0.8 * t)
            w[:, 1] = 2.4
            w[:, 2] = GRAVITY_MPS2 + 0.15 * np.sin(2.0 * np.pi * 2.5 * t)
            w[:, 5] = 0.32
            regime = "turn_accel"
        else:
            mode = i % 5
            if mode == 0:  # stationary / idle jitter
                ax, ay, wz = 0.0, 0.0, 0.0
                noise_scale = 0.05
                regime = "idle"
            elif mode == 1:  # gentle cruise
                ax = rng.normal(0.0, 0.3)
                ay = rng.normal(0.0, 0.2)
                wz = rng.normal(0.0, 0.03)
                noise_scale = 0.12
                regime = "cruise"
            elif mode == 2:  # urban acceleration
                ax = rng.uniform(0.8, 3.2)
                ay = rng.normal(0.0, 0.4)
                wz = rng.normal(0.0, 0.08)
                noise_scale = 0.2
                regime = "accel"
            elif mode == 3:  # braking / deceleration
                ax = rng.uniform(-3.8, -0.8)
                ay = rng.normal(0.0, 0.3)
                wz = rng.normal(0.0, 0.06)
                noise_scale = 0.2
                regime = "brake"
            else:  # cornering / speed-bump excitation
                ax = rng.uniform(-1.0, 1.5)
                ay = rng.uniform(-2.8, 2.8)
                wz = rng.uniform(-0.35, 0.35)
                noise_scale = 0.25
                regime = "turn_rough"

            w = np.zeros((SEQ_LEN, NUM_CHANNELS), dtype=np.float64)
            w[:, 0] = ax + rng.normal(0.0, noise_scale, SEQ_LEN)
            w[:, 1] = ay + rng.normal(0.0, noise_scale, SEQ_LEN)
            w[:, 2] = GRAVITY_MPS2 + rng.normal(0.0, noise_scale * 1.5, SEQ_LEN)
            w[:, 3] = rng.normal(0.0, 0.04, SEQ_LEN)
            w[:, 4] = rng.normal(0.0, 0.04, SEQ_LEN)
            w[:, 5] = wz + rng.normal(0.0, 0.02, SEQ_LEN)

        windows[i] = w
        regimes.append(regime)

    drive_ids = [f"syn-{split}-{i:03d}" for i in range(count)]
    return windows, regimes, drive_ids


def _build_tf_module(model: CausalSpeedChangeTCN):
    import tensorflow as tf

    class FrozenCausalTCN(tf.Module):
        def __init__(self, src: CausalSpeedChangeTCN) -> None:
            super().__init__()
            self.blocks = []
            for blk in src.blocks:
                c1_w = tf.constant(np.transpose(blk.conv1.weight, (2, 1, 0)).astype(np.float32))
                c1_b = tf.constant(blk.conv1.bias.astype(np.float32))
                c2_w = tf.constant(np.transpose(blk.conv2.weight, (2, 1, 0)).astype(np.float32))
                c2_b = tf.constant(blk.conv2.bias.astype(np.float32))
                res_w = (
                    tf.constant(np.transpose(blk.res_proj[None, :, :], (0, 2, 1)).astype(np.float32))
                    if blk.res_proj is not None
                    else None
                )
                self.blocks.append((blk.conv1.left_pad, blk.conv1.dilation, c1_w, c1_b, c2_w, c2_b, res_w))
            self.head_w = tf.constant(src.head_weight.astype(np.float32))
            self.head_b = tf.constant(src.head_bias.astype(np.float32))
            self.sigma_floor = tf.constant(float(src.sigma_floor_mps), dtype=tf.float32)

        def _causal_conv(self, x, left_pad: int, dilation: int, w, b):
            # Use 4D NHWC conv2d with height=1 for clean builtin CONV_2D lowering in LiteRT
            x_pad = tf.pad(x, [[0, 0], [left_pad, 0], [0, 0]], mode="CONSTANT", constant_values=0.0)
            x_4d = tf.expand_dims(x_pad, axis=1)  # [1, 1, T+pad, C_in]
            w_4d = tf.expand_dims(w, axis=0)  # [1, K, C_in, C_out]
            y_4d = tf.nn.conv2d(
                x_4d,
                w_4d,
                strides=[1, 1, 1, 1],
                padding="VALID",
                dilations=[1, 1, dilation, 1],
            )
            y = tf.squeeze(y_4d, axis=1)
            return y + b

        @tf.function(
            input_signature=[tf.TensorSpec(shape=[1, SEQ_LEN, NUM_CHANNELS], dtype=tf.float32, name="imu_window")]
        )
        def __call__(self, imu_window):
            h = imu_window
            for left_pad, dilation, c1_w, c1_b, c2_w, c2_b, res_w in self.blocks:
                z = tf.nn.relu(self._causal_conv(h, left_pad, dilation, c1_w, c1_b))
                z = tf.nn.relu(self._causal_conv(z, left_pad, dilation, c2_w, c2_b))
                if res_w is not None:
                    res = self._causal_conv(h, 0, 1, res_w, tf.zeros([res_w.shape[-1]], dtype=tf.float32))
                else:
                    res = h
                h = tf.nn.relu(z + res)

            h_last = h[:, -1:, :]  # [1, 1, C]
            logits = tf.squeeze(tf.matmul(h_last, self.head_w) + self.head_b, axis=1)  # [1, 2]
            dv = logits[:, 0:1]
            sigma = tf.maximum(self.sigma_floor, tf.math.softplus(logits[:, 1:2]))
            return {"output": tf.concat([dv, sigma], axis=-1)}

    return FrozenCausalTCN(model)


def _create_interpreter(tflite_bytes: bytes, disable_default_delegates: bool = False):
    try:
        from ai_edge_litert.interpreter import Interpreter, OpResolverType

        runtime_pkg = "ai_edge_litert"
        import ai_edge_litert as pkg

        runtime_ver = getattr(pkg, "__version__", "unknown")
        kwargs: dict[str, Any] = {"model_content": tflite_bytes, "num_threads": 1}
        if disable_default_delegates:
            kwargs["experimental_op_resolver_type"] = OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES
        interp = Interpreter(**kwargs)
        return interp, runtime_pkg, runtime_ver
    except ImportError:
        import tensorflow as tf

        kwargs = {"model_content": tflite_bytes, "num_threads": 1}
        if disable_default_delegates:
            kwargs["experimental_op_resolver_type"] = (
                tf.lite.experimental.OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES
            )
        interp = tf.lite.Interpreter(**kwargs)
        return interp, "tensorflow.lite", tf.__version__


def _extract_tensor_descriptor(detail: dict[str, Any]) -> dict[str, Any]:
    dtype = np.dtype(detail["dtype"])
    desc: dict[str, Any] = {
        "name": str(detail["name"]),
        "index": int(detail["index"]),
        "shape": [int(v) for v in detail["shape"]],
        "dtype": dtype.name,
        "signed": dtype.kind in ("i", "f"),
    }
    qp = detail.get("quantization_parameters", {})
    scales = qp.get("scales", np.array([]))
    zps = qp.get("zero_points", np.array([]))
    if dtype == np.int8:
        scale_val = float(scales[0]) if len(scales) > 0 else float(detail["quantization"][0])
        zp_val = int(zps[0]) if len(zps) > 0 else int(detail["quantization"][1])
        desc["quantization"] = {
            "scale": scale_val,
            "zero_point": zp_val,
            "per_channel": bool(len(scales) > 1),
            "quantized_dimension": int(qp.get("quantized_dimension", 0)),
        }
    return desc


def _extract_operator_names(tflite_bytes: bytes) -> list[str]:
    """Inspect true graph operators without runtime-inserted default delegate nodes."""
    interp, _pkg, _ver = _create_interpreter(tflite_bytes, disable_default_delegates=True)
    interp.allocate_tensors()
    details = interp._get_ops_details()
    return sorted({str(op["op_name"]) for op in details if op.get("op_name")})


def _run_litert_inference(
    tflite_bytes: bytes,
    norm_windows: np.ndarray,
    is_int8: bool,
) -> dict[str, Any]:
    ops = _extract_operator_names(tflite_bytes)
    t0 = time.perf_counter_ns()
    interp, runtime_pkg, runtime_ver = _create_interpreter(tflite_bytes)
    interp.allocate_tensors()
    init_ms = (time.perf_counter_ns() - t0) / 1e6

    in_detail = interp.get_input_details()[0]
    out_detail = interp.get_output_details()[0]
    in_desc = _extract_tensor_descriptor(in_detail)
    out_desc = _extract_tensor_descriptor(out_detail)

    n = norm_windows.shape[0]
    outputs = np.zeros((n, 2), dtype=np.float64)
    in_q_all = np.zeros((n, SEQ_LEN, NUM_CHANNELS), dtype=np.int8) if is_int8 else None
    out_q_all = np.zeros((n, 2), dtype=np.int8) if is_int8 else None

    if is_int8:
        in_scale = in_desc["quantization"]["scale"]
        in_zp = in_desc["quantization"]["zero_point"]
        out_scale = out_desc["quantization"]["scale"]
        out_zp = out_desc["quantization"]["zero_point"]

    # Warmup (2 runs, excluded from steady-state latency)
    sample0 = norm_windows[0:1]
    warm_in = quantize_int8(sample0, in_scale, in_zp) if is_int8 else sample0.astype(np.float32)
    for _ in range(2):
        interp.set_tensor(in_detail["index"], warm_in)
        interp.invoke()
        _ = interp.get_tensor(out_detail["index"])

    latencies_ms: list[float] = []
    for i in range(n):
        t_start = time.perf_counter_ns()
        x_i = norm_windows[i : i + 1]
        if is_int8:
            x_q = quantize_int8(x_i, in_scale, in_zp)
            in_q_all[i] = x_q[0]
            interp.set_tensor(in_detail["index"], x_q)
            interp.invoke()
            y_q = interp.get_tensor(out_detail["index"])
            out_q_all[i] = y_q[0]
            outputs[i] = dequantize_int8(y_q[0], out_scale, out_zp)
        else:
            interp.set_tensor(in_detail["index"], x_i.astype(np.float32))
            interp.invoke()
            outputs[i] = interp.get_tensor(out_detail["index"])[0].astype(np.float64)
        latencies_ms.append((time.perf_counter_ns() - t_start) / 1e6)

    return {
        "outputs": outputs,
        "input_quantized_int8": in_q_all,
        "output_quantized_int8": out_q_all,
        "input_tensor": in_desc,
        "output_tensor": out_desc,
        "required_operators": ops,
        "runtime_package": runtime_pkg,
        "runtime_package_version": runtime_ver,
        "host_latency_ms": {
            "scope": "host_cpu_reference_only_not_android_tier",
            "threads": 1,
            "cold_init_ms": round(init_ms, 4),
            "p50_ms": round(float(np.percentile(latencies_ms, 50)), 4),
            "p95_ms": round(float(np.percentile(latencies_ms, 95)), 4),
            "max_ms": round(float(np.max(latencies_ms)), 4),
        },
    }


def _build_manifest(
    export_cfg: dict[str, Any],
    runtime: str,
    checkpoint_sha256: str,
    norm_stats: dict[str, Any],
    tflite_bytes: bytes,
    run_info: dict[str, Any],
    toolchain: dict[str, str],
    calibration_meta: dict[str, Any] | None,
    comparison: dict[str, Any],
    promotion: dict[str, Any],
) -> dict[str, Any]:
    manifest: dict[str, Any] = {
        "model_id": export_cfg["model_id"],
        "model_version": export_cfg["model_version"],
        "schema_version": SCHEMA_VERSION,
        "preprocessing_version": PREPROCESSING_VERSION,
        "runtime": runtime,
        "uncertainty_type": UNCERTAINTY_TYPE,
        "input_domain": export_cfg["input_domain"],
        "channels": list(EXPECTED_CHANNELS),
        "output_names": list(EXPECTED_OUTPUT_NAMES),
        "source_checkpoint_sha256": checkpoint_sha256,
        "norm_stats": norm_stats,
        "input_tensor": run_info["input_tensor"],
        "output_tensor": run_info["output_tensor"],
        "required_operators": run_info["required_operators"],
        "delegate_policy": "CPU_BUILTIN_ONLY_NO_FLEX_NO_CUSTOM",
        "artifact_size_bytes": len(tflite_bytes),
        "artifact_sha256": bytes_sha256(tflite_bytes),
        "toolchain": toolchain,
        "validation_summary": {
            "passed_predeclared_tolerances": comparison["passed"],
            "failures": comparison["failures"],
            "host_latency_ms": run_info["host_latency_ms"],
        },
        "promotion_status": promotion["decision"],
        "promoted_to_default": False,
    }
    if calibration_meta is not None:
        manifest["calibration"] = calibration_meta
    return manifest


def run_export(output_dir: Path, config_path: Path) -> dict[str, Any]:
    import tensorflow as tf

    export_cfg = _load_json(config_path)
    model_cfg = _load_json(REPO_ROOT / export_cfg["model_config_path"])

    output_dir.mkdir(parents=True, exist_ok=True)
    tf.random.set_seed(int(model_cfg["seed"]))

    # 1. Freeze exact #38/#39 source checkpoint
    model, checkpoint_sha256 = build_frozen_checkpoint(
        model_cfg, export_cfg["expected_source_checkpoint_sha256_issue_39"]
    )

    # 2. Construct disjoint synthetic splits; sealed_test is never accessed
    cal_policy = export_cfg["calibration_policy"]
    train_raw, _train_regimes, train_ids = _make_synthetic_drive_windows(
        count=int(cal_policy["representative_window_count"]),
        seed=int(cal_policy["seed"]),
        split="train",
    )
    val_raw, val_regimes, val_ids = _make_synthetic_drive_windows(
        count=24,
        seed=int(cal_policy["seed"]) + 1000,
        split="calibration",
        include_edge_probes=True,
    )
    split_manifest = {
        "splits": {
            "train": train_ids,
            "calibration": val_ids,
            "sealed_test": ["syn-sealed-000", "syn-sealed-001"],
        }
    }
    verify_no_holdout_leakage(split_manifest, set(train_ids) | set(val_ids))

    # 3. Compute training-only normalization stats & normalize
    norm_stats = compute_norm_stats(train_raw, ["train"] * len(train_raw))
    train_norm = normalize_windows(train_raw, norm_stats)
    val_norm = normalize_windows(val_raw, norm_stats)

    # 4. Also load #5 contract golden valid window (normalized with frozen train stats)
    golden_path = REPO_ROOT / "docs" / "contracts" / "motion" / "golden_vectors.json"
    golden_data = _load_json(golden_path)
    golden_raw = np.asarray(golden_data["valid_window"]["flat_values"], dtype=np.float64).reshape(
        1, SEQ_LEN, NUM_CHANNELS
    )
    golden_norm = normalize_windows(golden_raw, norm_stats)

    eval_norm = np.concatenate([val_norm, golden_norm], axis=0)
    eval_regimes = val_regimes + ["contract_golden_window"]

    # 5. Source NumPy float64 reference predictions
    src_dv, src_sig = model.forward(eval_norm)
    src_out = np.stack([src_dv, src_sig], axis=1)

    # 6. Export float32 LiteRT reference first
    tf_module = _build_tf_module(model)
    concrete = tf_module.__call__.get_concrete_function()

    float_converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete], tf_module)
    float_converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    float_bytes = float_converter.convert()

    # 7. Export INT8 LiteRT model calibrated with representative training windows ONLY
    def representative_dataset():
        verify_no_holdout_leakage(split_manifest, set(train_ids))
        for i in range(train_norm.shape[0]):
            yield [train_norm[i : i + 1].astype(np.float32)]

    int8_converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete], tf_module)
    int8_converter.optimizations = [tf.lite.Optimize.DEFAULT]
    int8_converter.representative_dataset = representative_dataset
    int8_converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    int8_converter.inference_input_type = tf.int8
    int8_converter.inference_output_type = tf.int8
    int8_bytes = int8_converter.convert()

    # 8. Write binary artifacts to gitignored output directory
    float_path = output_dir / f"{export_cfg['model_id']}_float32.tflite"
    int8_path = output_dir / f"{export_cfg['model_id']}_int8.tflite"
    float_path.write_bytes(float_bytes)
    int8_path.write_bytes(int8_bytes)

    # 9. Verify both artifacts using LiteRT interpreter on identical validation sequences
    float_run = _run_litert_inference(float_bytes, eval_norm, is_int8=False)
    int8_run = _run_litert_inference(int8_bytes, eval_norm, is_int8=True)

    anchor_speed = float(export_cfg["validation_policy"]["anchor_speed_mps"])
    dt_s = float(export_cfg["validation_policy"]["window_duration_s"])

    float_cmp = evaluate_numerical_comparison(
        src_out,
        float_run["outputs"],
        export_cfg["predeclared_tolerances"]["float32_vs_source"],
        anchor_speed_mps=anchor_speed,
        window_duration_s=dt_s,
    )
    int8_cmp = evaluate_numerical_comparison(
        src_out,
        int8_run["outputs"],
        export_cfg["predeclared_tolerances"]["int8_vs_source"],
        input_quantized_int8=int8_run["input_quantized_int8"],
        output_quantized_int8=int8_run["output_quantized_int8"],
        anchor_speed_mps=anchor_speed,
        window_duration_s=dt_s,
    )

    toolchain = {
        "python": platform.python_version(),
        "platform": platform.platform(),
        "numpy": np.__version__,
        "tensorflow": tf.__version__,
        "inference_runtime": float_run["runtime_package"],
        "inference_runtime_version": float_run["runtime_package_version"],
    }
    calibration_meta = {
        "source_splits": ["train"],
        "window_count": int(train_norm.shape[0]),
        "seed": int(cal_policy["seed"]),
        "sealed_test_accessed": False,
        "calibration_split_accessed_for_quantization": False,
    }

    # Constant-speed ambiguity check (indices 0 and 1 have identical IMU)
    ambiguity = {
        "source_identical": bool(np.array_equal(src_out[0], src_out[1])),
        "float32_identical": bool(np.array_equal(float_run["outputs"][0], float_run["outputs"][1])),
        "int8_identical": bool(np.array_equal(int8_run["outputs"][0], int8_run["outputs"][1])),
    }

    # Validate compatibility manifests (temporarily before final promotion decision)
    temp_promo = decide_promotion(
        True, float_cmp["passed"], True, int8_cmp["passed"], export_cfg["real_drive_status"]
    )
    float_manifest = _build_manifest(
        export_cfg,
        "litert_cpu_float32",
        checkpoint_sha256,
        norm_stats,
        float_bytes,
        float_run,
        toolchain,
        None,
        float_cmp,
        temp_promo,
    )
    int8_manifest = _build_manifest(
        export_cfg,
        "litert_cpu_int8",
        checkpoint_sha256,
        norm_stats,
        int8_bytes,
        int8_run,
        toolchain,
        calibration_meta,
        int8_cmp,
        temp_promo,
    )

    allowed_ops = set(export_cfg["allowed_builtin_operators"])
    float_ok, float_errors = validate_compatibility_manifest(float_manifest, float_bytes, allowed_ops)
    int8_ok, int8_errors = validate_compatibility_manifest(int8_manifest, int8_bytes, allowed_ops)

    promotion = decide_promotion(
        float_ok,
        float_cmp["passed"],
        int8_ok,
        int8_cmp["passed"],
        export_cfg["real_drive_status"],
    )
    float_manifest["promotion_status"] = promotion["decision"]
    int8_manifest["promotion_status"] = promotion["decision"]

    # Golden window comparison detail
    g_idx = len(eval_regimes) - 1
    golden_comparison = {
        "source_float64": [float(src_out[g_idx, 0]), float(src_out[g_idx, 1])],
        "litert_float32": [float(float_run["outputs"][g_idx, 0]), float(float_run["outputs"][g_idx, 1])],
        "litert_int8_dequant": [float(int8_run["outputs"][g_idx, 0]), float(int8_run["outputs"][g_idx, 1])],
        "litert_int8_raw": [
            int(int8_run["output_quantized_int8"][g_idx, 0]),
            int(int8_run["output_quantized_int8"][g_idx, 1]),
        ],
    }

    report = {
        "model_id": export_cfg["model_id"],
        "model_version": export_cfg["model_version"],
        "source_checkpoint_sha256": checkpoint_sha256,
        "parameter_count": model.parameter_count(),
        "receptive_field_samples": model.receptive_field(),
        "toolchain": toolchain,
        "artifacts": {
            "float32": {
                "size_bytes": len(float_bytes),
                "sha256": bytes_sha256(float_bytes),
                "compatibility_ok": float_ok,
                "compatibility_errors": float_errors,
                "operators": float_run["required_operators"],
                "input_tensor": float_run["input_tensor"],
                "output_tensor": float_run["output_tensor"],
                "host_latency_ms": float_run["host_latency_ms"],
            },
            "int8": {
                "size_bytes": len(int8_bytes),
                "sha256": bytes_sha256(int8_bytes),
                "size_reduction_ratio": round(len(int8_bytes) / len(float_bytes), 4),
                "compatibility_ok": int8_ok,
                "compatibility_errors": int8_errors,
                "operators": int8_run["required_operators"],
                "input_tensor": int8_run["input_tensor"],
                "output_tensor": int8_run["output_tensor"],
                "host_latency_ms": int8_run["host_latency_ms"],
            },
        },
        "comparisons": {
            "float32_vs_source": float_cmp,
            "int8_vs_source": int8_cmp,
        },
        "constant_speed_ambiguity": ambiguity,
        "contract_golden_window": golden_comparison,
        "promotion": promotion,
        "norm_stats_sha256": norm_stats["norm_stats_sha256"],
    }

    (output_dir / f"{export_cfg['model_id']}_float32.manifest.json").write_text(
        json.dumps(float_manifest, indent=2) + "\n", encoding="utf-8"
    )
    (output_dir / f"{export_cfg['model_id']}_int8.manifest.json").write_text(
        json.dumps(int8_manifest, indent=2) + "\n", encoding="utf-8"
    )
    (output_dir / "comparison_report.json").write_text(
        json.dumps(report, indent=2) + "\n", encoding="utf-8"
    )
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description="Export and compare float32 and INT8 LiteRT models (#40)")
    parser.add_argument(
        "--config",
        type=Path,
        default=REPO_ROOT / "ml" / "configs" / "export_litert_v1.json",
        help="Path to export config JSON",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=REPO_ROOT / "ml" / "outputs" / "export",
        help="Output directory for .tflite artifacts and manifests (gitignored by default)",
    )
    args = parser.parse_args()
    report = run_export(args.output_dir, args.config)
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
