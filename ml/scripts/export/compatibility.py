"""Compatibility manifest validation, quantization checks, and drift evaluation (Issue #40).

Pure Python + NumPy module (no TensorFlow or LiteRT runtime required) so contract,
schema, operator, saturation, and regression gates run portably in CI and unit tests.
"""

from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path
from typing import Any

import numpy as np

SCHEMA_VERSION = "1.0.0"
PREPROCESSING_VERSION = "1.0.0"
UNCERTAINTY_TYPE = "std_mps"
EXPECTED_CHANNELS = [
    "accel_x_mps2",
    "accel_y_mps2",
    "accel_z_mps2",
    "gyro_x_rads",
    "gyro_y_rads",
    "gyro_z_rads",
]
EXPECTED_INPUT_SHAPE = [1, 200, 6]
EXPECTED_OUTPUT_SHAPE = [1, 2]
EXPECTED_OUTPUT_NAMES = ["delta_v_forward_mps", "sigma_mps"]
ALLOWED_DTYPES = {"float32", "int8"}
ALLOWED_RUNTIMES = {"litert_cpu_float32", "litert_cpu_int8"}

DELTA_V_MIN_MPS = -30.0
DELTA_V_MAX_MPS = 30.0
SIGMA_MIN_MPS = 0.01
SIGMA_MAX_MPS = 20.0


class CompatibilityError(ValueError):
    """Raised when a model artifact or manifest violates contract #5 / #40 gates."""


def canonical_sha256(payload: Any) -> str:
    """Return lowercase hex SHA-256 of canonical JSON encoding."""
    encoded = json.dumps(payload, sort_keys=True, separators=(",", ":"), allow_nan=False)
    return hashlib.sha256(encoded.encode("utf-8")).hexdigest()


def file_sha256(path: Path) -> str:
    """Return lowercase hex SHA-256 of a file's raw bytes."""
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def bytes_sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def quantize_int8(x: np.ndarray | float, scale: float, zero_point: int) -> np.ndarray:
    """Affine INT8 quantization matching contract #5 §3.1 (round-half-to-even, clip [-128, 127])."""
    if not isinstance(scale, (int, float)) or not math.isfinite(scale) or scale <= 0.0:
        raise CompatibilityError(f"Invalid quantization scale: {scale!r}")
    if isinstance(zero_point, bool) or not isinstance(zero_point, (int, np.integer)):
        raise CompatibilityError(f"zero_point must be an integer, got {zero_point!r}")
    if not (-128 <= int(zero_point) <= 127):
        raise CompatibilityError(f"zero_point out of int8 range [-128, 127]: {zero_point}")
    arr = np.asarray(x, dtype=np.float64)
    if not np.all(np.isfinite(arr)):
        raise CompatibilityError("Cannot quantize non-finite values")
    q = np.rint(arr / float(scale)) + float(int(zero_point))
    return np.clip(q, -128.0, 127.0).astype(np.int8)


def dequantize_int8(q: np.ndarray | int, scale: float, zero_point: int) -> np.ndarray:
    """Affine INT8 dequantization matching contract #5 §3.1."""
    if not isinstance(scale, (int, float)) or not math.isfinite(scale) or scale <= 0.0:
        raise CompatibilityError(f"Invalid quantization scale: {scale!r}")
    if isinstance(zero_point, bool) or not isinstance(zero_point, (int, np.integer)):
        raise CompatibilityError(f"zero_point must be an integer, got {zero_point!r}")
    if not (-128 <= int(zero_point) <= 127):
        raise CompatibilityError(f"zero_point out of int8 range [-128, 127]: {zero_point}")
    arr = np.asarray(q, dtype=np.float64)
    return (arr - float(int(zero_point))) * float(scale)


def compute_norm_stats(windows: np.ndarray, splits: list[str]) -> dict[str, Any]:
    """Compute per-channel mean/std strictly on training-split windows."""
    if windows.ndim != 3 or windows.shape[2] != len(EXPECTED_CHANNELS):
        raise ValueError(f"Expected windows [N, T, 6], got {tuple(windows.shape)}")
    if len(splits) != windows.shape[0]:
        raise ValueError("splits length must match windows batch size")
    forbidden = sorted({s for s in splits if s != "train"})
    if forbidden:
        raise CompatibilityError(
            f"Normalization stats must use train split only; found forbidden splits: {forbidden}"
        )
    if windows.shape[0] == 0:
        raise ValueError("Cannot compute norm stats from zero training windows")
    if not np.all(np.isfinite(windows)):
        raise ValueError("Training windows contain non-finite values")

    flat = windows.reshape(-1, len(EXPECTED_CHANNELS)).astype(np.float64)
    mean = np.mean(flat, axis=0)
    std = np.std(flat, axis=0)
    # Guard constant channels with a deterministic floor so std[c] > 0 always holds
    std = np.where(std > 1e-6, std, 1.0)
    stats_body = {
        "channels": list(EXPECTED_CHANNELS),
        "mean": [float(v) for v in mean],
        "std": [float(v) for v in std],
        "sample_window_count": int(windows.shape[0]),
        "source_splits": ["train"],
    }
    stats_body["norm_stats_sha256"] = canonical_sha256(stats_body)
    return stats_body


def normalize_windows(windows: np.ndarray, norm_stats: dict[str, Any]) -> np.ndarray:
    """Apply frozen per-channel normalization to [N, 200, 6] windows."""
    if norm_stats.get("channels") != EXPECTED_CHANNELS:
        raise CompatibilityError("norm_stats channel order does not match contract")
    mean = np.asarray(norm_stats["mean"], dtype=np.float64)
    std = np.asarray(norm_stats["std"], dtype=np.float64)
    if mean.shape != (6,) or std.shape != (6,):
        raise CompatibilityError("norm_stats mean/std must have length 6")
    if not np.all(np.isfinite(mean)) or not np.all(np.isfinite(std)) or np.any(std <= 0.0):
        raise CompatibilityError("norm_stats contains non-finite mean/std or non-positive std")
    arr = np.asarray(windows, dtype=np.float64)
    if not np.all(np.isfinite(arr)):
        raise CompatibilityError("Input windows contain non-finite values")
    return (arr - mean[None, None, :]) / std[None, None, :]


def validate_tensor_spec(spec: dict[str, Any], role: str, expected_shape: list[int]) -> list[str]:
    """Validate input or output tensor descriptor including signedness and quantization params."""
    errors: list[str] = []
    if not isinstance(spec, dict):
        return [f"{role}: tensor descriptor must be an object"]

    if not spec.get("name"):
        errors.append(f"{role}: missing tensor name")

    shape = spec.get("shape")
    if shape != expected_shape:
        errors.append(f"{role}: incompatible shape {shape!r}, expected {expected_shape!r}")

    dtype = spec.get("dtype")
    if dtype not in ALLOWED_DTYPES:
        errors.append(f"{role}: unsupported dtype {dtype!r} (allowed: {sorted(ALLOWED_DTYPES)})")

    if dtype == "int8":
        if spec.get("signed") is not True:
            errors.append(f"{role}: int8 tensor must declare signed=true")
        quant = spec.get("quantization")
        if not isinstance(quant, dict):
            errors.append(f"{role}: int8 tensor missing quantization block")
        else:
            scale = quant.get("scale")
            zp = quant.get("zero_point")
            if (
                isinstance(scale, bool)
                or not isinstance(scale, (int, float))
                or not math.isfinite(scale)
                or scale <= 0.0
            ):
                errors.append(f"{role}: invalid quantization scale {scale!r} (must be finite > 0)")
            if (
                isinstance(zp, bool)
                or not isinstance(zp, int)
                or not (-128 <= zp <= 127)
            ):
                errors.append(
                    f"{role}: invalid quantization zero_point {zp!r} (must be int in [-128, 127])"
                )
    elif dtype == "float32":
        if spec.get("signed") is not True:
            errors.append(f"{role}: float32 tensor must declare signed=true")
    return errors


def validate_operators(op_names: list[str], allowlist: set[str] | list[str]) -> list[str]:
    """Reject Flex/SELECT_TF_OPS, custom ops, and any operator outside the CPU builtin allowlist."""
    allowed = set(allowlist)
    errors: list[str] = []
    if not op_names:
        return ["operators: operator list is empty"]
    for op in op_names:
        upper = op.upper()
        if upper.startswith("FLEX") or "SELECT_TF_OPS" in upper or upper.startswith("CUSTOM"):
            errors.append(f"operators: unsupported delegate/custom operator {op!r}")
        elif op not in allowed:
            errors.append(f"operators: operator {op!r} is not in CPU builtin allowlist")
    return errors


def validate_model_outputs(outputs: np.ndarray) -> list[str]:
    """Check physical range and finiteness of decoded [N, 2] outputs."""
    errors: list[str] = []
    arr = np.asarray(outputs, dtype=np.float64)
    if arr.ndim != 2 or arr.shape[1] != 2:
        return [f"outputs: expected shape [N, 2], got {tuple(arr.shape)}"]
    if not np.all(np.isfinite(arr)):
        return ["outputs: non-finite values detected"]
    dv = arr[:, 0]
    sigma = arr[:, 1]
    if np.any(np.abs(dv) > DELTA_V_MAX_MPS):
        errors.append(
            f"outputs: delta_v_forward_mps out of range [{DELTA_V_MIN_MPS}, {DELTA_V_MAX_MPS}] "
            f"(max abs={float(np.max(np.abs(dv))):.6f})"
        )
    if np.any(sigma < SIGMA_MIN_MPS) or np.any(sigma > SIGMA_MAX_MPS):
        errors.append(
            f"outputs: sigma_mps out of range [{SIGMA_MIN_MPS}, {SIGMA_MAX_MPS}] "
            f"(min={float(np.min(sigma)):.6f}, max={float(np.max(sigma)):.6f})"
        )
    return errors


def validate_compatibility_manifest(
    manifest: dict[str, Any],
    artifact_bytes: bytes | None = None,
    allowed_operators: set[str] | list[str] | None = None,
) -> tuple[bool, list[str]]:
    """Fail-closed compatibility check for an exported LiteRT manifest and optional bytes."""
    errors: list[str] = []

    if manifest.get("schema_version") != SCHEMA_VERSION:
        errors.append(
            f"incompatible schema_version {manifest.get('schema_version')!r} (expected {SCHEMA_VERSION!r})"
        )
    if manifest.get("preprocessing_version") != PREPROCESSING_VERSION:
        errors.append(
            f"incompatible preprocessing_version {manifest.get('preprocessing_version')!r} "
            f"(expected {PREPROCESSING_VERSION!r})"
        )
    if manifest.get("uncertainty_type") != UNCERTAINTY_TYPE:
        errors.append(
            f"incompatible uncertainty_type {manifest.get('uncertainty_type')!r} "
            f"(expected {UNCERTAINTY_TYPE!r}, standard deviation NOT variance)"
        )
    if manifest.get("channels") != EXPECTED_CHANNELS:
        errors.append(f"invalid or reversed channel order: {manifest.get('channels')!r}")

    runtime = manifest.get("runtime")
    if runtime not in ALLOWED_RUNTIMES:
        errors.append(f"unsupported runtime {runtime!r} (allowed: {sorted(ALLOWED_RUNTIMES)})")

    if manifest.get("output_names") != EXPECTED_OUTPUT_NAMES:
        errors.append(
            f"invalid output_names {manifest.get('output_names')!r} (expected {EXPECTED_OUTPUT_NAMES!r})"
        )

    if not manifest.get("model_version"):
        errors.append("missing model_version")
    if not manifest.get("source_checkpoint_sha256"):
        errors.append("missing source_checkpoint_sha256")

    # Norm stats integrity
    norm_stats = manifest.get("norm_stats")
    if not isinstance(norm_stats, dict):
        errors.append("missing norm_stats block")
    else:
        if norm_stats.get("channels") != EXPECTED_CHANNELS:
            errors.append("norm_stats channel order mismatch")
        if norm_stats.get("source_splits") != ["train"]:
            errors.append(f"norm_stats must be derived from train split only, got {norm_stats.get('source_splits')!r}")
        stored_hash = norm_stats.get("norm_stats_sha256")
        check_body = {k: v for k, v in norm_stats.items() if k != "norm_stats_sha256"}
        if not stored_hash or stored_hash != canonical_sha256(check_body):
            errors.append("norm_stats_sha256 mismatch")
        mean = norm_stats.get("mean", [])
        std = norm_stats.get("std", [])
        if len(mean) != 6 or len(std) != 6:
            errors.append("norm_stats mean/std must have 6 elements")
        elif any(not isinstance(v, (int, float)) or not math.isfinite(v) for v in mean):
            errors.append("norm_stats mean contains non-finite value")
        elif any(not isinstance(v, (int, float)) or not math.isfinite(v) or v <= 0.0 for v in std):
            errors.append("norm_stats std contains non-finite or non-positive value")

    # Calibration split isolation
    cal = manifest.get("calibration")
    if runtime == "litert_cpu_int8":
        if not isinstance(cal, dict):
            errors.append("litert_cpu_int8 manifest missing calibration metadata")
        else:
            cal_splits = cal.get("source_splits", [])
            if cal_splits != ["train"]:
                errors.append(
                    f"INT8 calibration must use representative train windows only; got {cal_splits!r}"
                )
            if int(cal.get("window_count", 0)) <= 0:
                errors.append("INT8 calibration window_count must be > 0")

    # Tensor descriptors
    errors.extend(validate_tensor_spec(manifest.get("input_tensor"), "input_tensor", EXPECTED_INPUT_SHAPE))
    errors.extend(validate_tensor_spec(manifest.get("output_tensor"), "output_tensor", EXPECTED_OUTPUT_SHAPE))

    if runtime == "litert_cpu_int8":
        if isinstance(manifest.get("input_tensor"), dict) and manifest["input_tensor"].get("dtype") != "int8":
            errors.append("litert_cpu_int8 runtime requires int8 input_tensor")
        if isinstance(manifest.get("output_tensor"), dict) and manifest["output_tensor"].get("dtype") != "int8":
            errors.append("litert_cpu_int8 runtime requires int8 output_tensor")
    elif runtime == "litert_cpu_float32":
        if isinstance(manifest.get("input_tensor"), dict) and manifest["input_tensor"].get("dtype") != "float32":
            errors.append("litert_cpu_float32 runtime requires float32 input_tensor")
        if isinstance(manifest.get("output_tensor"), dict) and manifest["output_tensor"].get("dtype") != "float32":
            errors.append("litert_cpu_float32 runtime requires float32 output_tensor")

    # Operators check
    op_names = manifest.get("required_operators", [])
    if allowed_operators is not None:
        errors.extend(validate_operators(op_names, allowed_operators))
    elif not op_names:
        errors.append("required_operators is empty")
    else:
        for op in op_names:
            upper = op.upper()
            if upper.startswith("FLEX") or "SELECT_TF_OPS" in upper or upper.startswith("CUSTOM"):
                errors.append(f"operators: unsupported delegate/custom operator {op!r}")

    # Artifact digest & size check
    stored_sha = manifest.get("artifact_sha256")
    stored_size = manifest.get("artifact_size_bytes")
    if not stored_sha or len(stored_sha) != 64:
        errors.append("missing or malformed artifact_sha256")
    if not isinstance(stored_size, int) or stored_size <= 0:
        errors.append("missing or invalid artifact_size_bytes")
    if artifact_bytes is not None:
        actual_sha = bytes_sha256(artifact_bytes)
        if actual_sha != stored_sha:
            errors.append(f"artifact_sha256 mismatch: expected {stored_sha}, got {actual_sha}")
        if len(artifact_bytes) != stored_size:
            errors.append(f"artifact_size_bytes mismatch: expected {stored_size}, got {len(artifact_bytes)}")

    return len(errors) == 0, errors


def _residual_metrics(reference: np.ndarray, candidate: np.ndarray) -> dict[str, float]:
    diff = candidate - reference
    abs_diff = np.abs(diff)
    return {
        "max_abs": float(np.max(abs_diff)),
        "mae": float(np.mean(abs_diff)),
        "rmse": float(np.sqrt(np.mean(np.square(diff)))),
        "p95_abs": float(np.percentile(abs_diff, 95)),
        "signed_bias": float(np.mean(diff)),
    }


def _trajectory_endpoint_m(delta_v: np.ndarray, anchor_speed_mps: float, dt_s: float) -> np.ndarray:
    """Integrate sequential non-overlapping window speed changes from an external anchor speed.

    Constant speed v_x(t_start) is carried explicitly outside the IMU model.
    """
    speeds = anchor_speed_mps + np.cumsum(delta_v)
    return np.cumsum(speeds * dt_s)


def evaluate_numerical_comparison(
    source_outputs: np.ndarray,
    candidate_outputs: np.ndarray,
    tolerances: dict[str, float],
    input_quantized_int8: np.ndarray | None = None,
    output_quantized_int8: np.ndarray | None = None,
    anchor_speed_mps: float = 12.0,
    window_duration_s: float = 2.0,
) -> dict[str, Any]:
    """Compare [N, 2] candidate outputs against [N, 2] source outputs under pre-declared tolerances."""
    src = np.asarray(source_outputs, dtype=np.float64)
    cand = np.asarray(candidate_outputs, dtype=np.float64)
    if src.shape != cand.shape or src.ndim != 2 or src.shape[1] != 2:
        raise ValueError(f"Mismatched output shapes: source={src.shape}, candidate={cand.shape}")

    failures: list[str] = []
    failures.extend(validate_model_outputs(cand))

    dv_metrics = _residual_metrics(src[:, 0], cand[:, 0])
    sig_metrics = _residual_metrics(src[:, 1], cand[:, 1])

    src_pos = _trajectory_endpoint_m(src[:, 0], anchor_speed_mps, window_duration_s)
    cand_pos = _trajectory_endpoint_m(cand[:, 0], anchor_speed_mps, window_duration_s)
    drift_m = float(np.max(np.abs(cand_pos - src_pos)))
    final_drift_m = float(cand_pos[-1] - src_pos[-1])

    if input_quantized_int8 is not None:
        iq = np.asarray(input_quantized_int8, dtype=np.int8)
        in_sat_rate = float(np.mean((iq == -128) | (iq == 127)))
        in_sat_count = int(np.sum((iq == -128) | (iq == 127)))
    else:
        in_sat_rate = 0.0
        in_sat_count = 0

    if output_quantized_int8 is not None:
        oq = np.asarray(output_quantized_int8, dtype=np.int8)
        out_sat_rate = float(np.mean((oq == -128) | (oq == 127)))
        out_sat_count = int(np.sum((oq == -128) | (oq == 127)))
    else:
        out_sat_rate = 0.0
        out_sat_count = 0

    # Pre-declared tolerance checks (fail closed on any regression or saturation)
    if dv_metrics["max_abs"] > tolerances["delta_v_max_abs_mps"]:
        failures.append(
            f"delta_v max_abs {dv_metrics['max_abs']:.6f} > {tolerances['delta_v_max_abs_mps']}"
        )
    if dv_metrics["rmse"] > tolerances["delta_v_rmse_mps"]:
        failures.append(
            f"delta_v rmse {dv_metrics['rmse']:.6f} > {tolerances['delta_v_rmse_mps']}"
        )
    if sig_metrics["max_abs"] > tolerances["sigma_max_abs_mps"]:
        failures.append(
            f"sigma max_abs {sig_metrics['max_abs']:.6f} > {tolerances['sigma_max_abs_mps']}"
        )
    if sig_metrics["rmse"] > tolerances["sigma_rmse_mps"]:
        failures.append(
            f"sigma rmse {sig_metrics['rmse']:.6f} > {tolerances['sigma_rmse_mps']}"
        )
    if drift_m > tolerances["trajectory_drift_max_m"]:
        failures.append(
            f"trajectory drift max {drift_m:.6f} m > {tolerances['trajectory_drift_max_m']} m"
        )
    if in_sat_rate > tolerances["max_input_saturation_rate"]:
        failures.append(
            f"input saturation rate {in_sat_rate:.6f} > {tolerances['max_input_saturation_rate']}"
        )
    if out_sat_rate > tolerances["max_output_saturation_rate"]:
        failures.append(
            f"output saturation rate {out_sat_rate:.6f} > {tolerances['max_output_saturation_rate']}"
        )

    return {
        "passed": len(failures) == 0,
        "window_count": int(src.shape[0]),
        "delta_v_forward_mps": dv_metrics,
        "sigma_mps": sig_metrics,
        "sigma_min_observed_mps": float(np.min(cand[:, 1])),
        "trajectory_drift": {
            "anchor_speed_mps": float(anchor_speed_mps),
            "window_duration_s": float(window_duration_s),
            "max_abs_drift_m": drift_m,
            "final_signed_drift_m": final_drift_m,
            "source_final_distance_m": float(src_pos[-1]),
            "candidate_final_distance_m": float(cand_pos[-1]),
        },
        "saturation": {
            "input_saturated_count": in_sat_count,
            "input_saturation_rate": in_sat_rate,
            "output_saturated_count": out_sat_count,
            "output_saturation_rate": out_sat_rate,
        },
        "predeclared_tolerances": dict(tolerances),
        "failures": failures,
    }


def decide_promotion(
    float_compat_ok: bool,
    float_cmp_ok: bool,
    int8_compat_ok: bool,
    int8_cmp_ok: bool,
    real_drive_status: str,
) -> dict[str, Any]:
    """Fail-closed promotion policy: never promote failing artifacts or synthetic-only runs."""
    reasons: list[str] = []
    if not float_compat_ok or not float_cmp_ok:
        reasons.append("float32_reference_failed_gate")
    if not int8_compat_ok or not int8_cmp_ok:
        reasons.append("int8_artifact_failed_gate")
    if real_drive_status != "VALIDATED_REAL_DRIVES":
        reasons.append(f"real_drive_status={real_drive_status}")

    if not float_compat_ok or not float_cmp_ok:
        decision = "REJECT_ALL"
    elif not int8_compat_ok or not int8_cmp_ok:
        decision = "REJECT_INT8_HOLD_BASELINE"
    elif real_drive_status != "VALIDATED_REAL_DRIVES":
        decision = "HOLD_NOT_PROMOTED_SYNTHETIC_ONLY"
    else:
        decision = "ELIGIBLE_FOR_ANDROID_GATE_41"

    return {
        "decision": decision,
        "promoted_to_default": False,
        "reasons": reasons,
    }
