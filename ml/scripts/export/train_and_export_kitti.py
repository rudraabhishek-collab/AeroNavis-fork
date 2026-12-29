"""Train causal TCN on 100 Hz KITTI OXTS drives and export INT8 LiteRT model."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import tempfile
from pathlib import Path

import numpy as np

from ml.scripts.export.compatibility import (
    compute_norm_stats,
    evaluate_numerical_comparison,
    normalize_windows,
    validate_model_outputs,
    validate_operators,
    validate_tensor_spec,
)
from ml.src.data.kitti.adapter import (
    KittiValidationError,
    build_causal_windows,
    load_kitti_oxts_sequence,
)

ROOT = Path(__file__).resolve().parents[3]
TRAIN = ("2011_09_28_drive_0002_extract", "2011_09_26_drive_0013_extract")
EVAL = ("2011_09_28_drive_0001_extract",)


def load_splits(root: Path) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Require the entire experiment roster, with no duplicated sessions."""
    if not root.is_dir() or root.resolve().is_relative_to(ROOT):
        raise KittiValidationError("Specify an external KITTI directory with --kitti-root")
    drives = {}
    fingerprints = set()
    for path in sorted(root.rglob("oxts")):
        name = path.parent.name
        if name not in TRAIN + EVAL:
            continue
        if name in drives:
            raise KittiValidationError(f"Ambiguous recording: {name}")
        report = load_kitti_oxts_sequence(path)
        x, y = build_causal_windows(report.samples)
        if not len(x):
            raise KittiValidationError(f"Drive too short: {name}")
        fingerprint = hashlib.sha256(memoryview(x)).hexdigest()
        if fingerprint in fingerprints:
            raise KittiValidationError(f"Repeated drive: {name}")
        fingerprints.add(fingerprint)
        # Evaluate non-overlapping 2 s windows. Integrating the 0.2 s training
        # stride would count a velocity change up to ten times.
        drives[name] = (x[::10], y[::10]) if name in EVAL else (x, y)
    missing = set(TRAIN + EVAL) - drives.keys()
    if missing:
        raise KittiValidationError(f"Missing required drives: {sorted(missing)}")
    x_train = np.concatenate([drives[n][0] for n in TRAIN])
    y_train = np.concatenate([drives[n][1] for n in TRAIN])
    return x_train, y_train, *drives[EVAL[0]]


def require_improvement(predictions: np.ndarray, truth: np.ndarray) -> tuple[float, float]:
    errors = validate_model_outputs(predictions)
    if errors or not len(truth) or truth.shape != (len(predictions), 1) or not np.isfinite(truth).all():
        raise KittiValidationError(f"Invalid evaluation inputs: {errors}")
    mae = float(np.mean(np.abs(predictions[:, :1] - truth), dtype=np.float64))
    baseline = float(np.mean(np.abs(truth), dtype=np.float64))
    if not 0 <= mae < baseline < float("inf"):
        raise KittiValidationError(f"Rejected MAE {mae:.6f} vs zero baseline {baseline:.6f}")
    return mae, baseline


def check_conversion(run, source, truth, config):
    errors = validate_operators(run["required_operators"], config["allowed_builtin_operators"])
    for role in ("input", "output"):
        tensor = run[role + "_tensor"]
        errors.extend(validate_tensor_spec(tensor, role, config[role + "_shape"]))
        if tensor["dtype"] != "int8" or tensor.get("quantization", {}).get("per_channel"):
            errors.append(f"{role} must be per-tensor int8")
    if errors:
        raise KittiValidationError(str(errors))
    mae, _ = require_improvement(run["outputs"], truth)
    policy = config["validation_policy"]
    comparison = evaluate_numerical_comparison(
        source,
        run["outputs"],
        config["predeclared_tolerances"]["int8_vs_source"],
        input_quantized_int8=run["input_quantized_int8"],
        output_quantized_int8=run["output_quantized_int8"],
        anchor_speed_mps=policy["anchor_speed_mps"],
        window_duration_s=policy["window_duration_s"],
    )
    if not comparison["passed"]:
        raise KittiValidationError(str(comparison["failures"]))
    return mae, comparison


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--kitti-root", type=Path, help="External directory containing unsynchronized drives"
    )
    args = parser.parse_args()
    data_root = os.environ.get("AERONAVIS_DATA_ROOT", "").strip()
    if args.kitti_root is None and not data_root:
        parser.error("Provide --kitti-root or AERONAVIS_DATA_ROOT")
    root = args.kitti_root or Path(data_root).expanduser() / "kitti"
    x_train, y_train, x_eval, y_eval = load_splits(root)
    config = json.loads((ROOT / "ml/configs/export_litert_v1.json").read_text())
    stats = compute_norm_stats(x_train, ["train"] * len(x_train))
    x_train_n = normalize_windows(x_train, stats).astype(np.float32)
    x_eval_n = normalize_windows(x_eval, stats).astype(np.float32)
    import tensorflow as tf

    from ml.scripts.export.export_litert import _run_litert_inference

    tf.keras.utils.set_random_seed(42)
    tf.config.experimental.enable_op_determinism()
    # Causal 1D-TCN matching [1, 200, 6] -> [1, 2] (delta_v_forward_mps, sigma_mps)
    inputs = tf.keras.Input(shape=(200, 6), batch_size=1, name="imu_window")
    h = tf.keras.layers.Conv1D(16, kernel_size=5, padding="causal", activation="relu")(inputs)
    h = tf.keras.layers.Conv1D(16, kernel_size=5, dilation_rate=2, padding="causal", activation="relu")(
        h
    )
    h = tf.keras.layers.GlobalAveragePooling1D()(h)
    delta_v = tf.keras.layers.Dense(1, name="delta_v")(h)
    sigma_raw = tf.keras.layers.Dense(1, name="sigma_raw")(h)
    sigma = tf.keras.layers.Activation("softplus")(sigma_raw) + 0.05
    outputs = tf.keras.layers.Concatenate(axis=-1)([delta_v, sigma])
    model = tf.keras.Model(inputs=inputs, outputs=outputs)

    def loss_fn(y_true: tf.Tensor, y_pred: tf.Tensor) -> tf.Tensor:
        pred_dv = y_pred[:, 0:1]
        pred_sig = tf.maximum(y_pred[:, 1:2], 0.05)
        return tf.reduce_mean(0.5 * tf.square((y_true - pred_dv) / pred_sig) + tf.math.log(pred_sig))

    model.compile(optimizer=tf.keras.optimizers.Adam(1e-3), loss=loss_fn)
    callbacks = [
        tf.keras.callbacks.EarlyStopping(
            monitor="loss", patience=8, restore_best_weights=True
        ),
        tf.keras.callbacks.ReduceLROnPlateau(
            monitor="loss", factor=0.5, patience=4, min_lr=1e-5
        ),
    ]
    model.fit(x_train_n, y_train, epochs=60, batch_size=8, callbacks=callbacks, verbose=0)

    # Held-out evaluation vs zero-change baseline
    preds = np.vstack([model.predict(x_eval_n[i : i + 1], verbose=0) for i in range(len(x_eval_n))])
    mae_tcn, mae_zero = require_improvement(preds, y_eval)
    print(f"Held-out MAE: TCN={mae_tcn:.4f} m/s vs Zero-Baseline={mae_zero:.4f} m/s (n={len(y_eval)})")

    # INT8 LiteRT export using training split representative dataset only
    def representative_dataset():
        policy = config["calibration_policy"]
        count = min(policy["representative_window_count"], len(x_train_n))
        rng = np.random.default_rng(policy["seed"])
        for i in rng.choice(len(x_train_n), count, replace=False):
            yield [x_train_n[i : i + 1]]

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = representative_dataset
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    converter.inference_input_type = tf.int8
    converter.inference_output_type = tf.int8
    tflite_bytes = converter.convert()

    run = _run_litert_inference(tflite_bytes, x_eval_n, is_int8=True)
    int8_mae, comparison = check_conversion(run, preds, y_eval, config)

    # Research output only. KITTI cannot certify consented unseen phone drives.
    # No path from this experiment to packaged assets, even on parity success.
    sha256 = hashlib.sha256(tflite_bytes).hexdigest()
    meta = {
        "model_id": "kitti_research_tcn",
        "promotion": "OMIT_BASELINE_ONLY",
        "license": "CC BY-NC-SA 3.0",
        "train_drives": TRAIN,
        "eval_drives": EVAL,
        "normalization": stats,
        "source_vs_int8": comparison,
        "int8_mae_mps": int8_mae,
        "input_tensor": run["input_tensor"],
        "output_tensor": run["output_tensor"],
        "quantization": "int8",
        "input_shape": [1, 200, 6],
        "output_shape": [1, 2],
        "train_windows": int(len(x_train_n)),
        "eval_windows": int(len(x_eval_n)),
        "held_out_mae_mps": round(mae_tcn, 4),
        "zero_baseline_mae_mps": round(mae_zero, 4),
        "sha256": sha256,
        "size_bytes": len(tflite_bytes),
    }
    payload = json.dumps(meta, indent=2, allow_nan=False)
    runs = ROOT / "ml/outputs/kitti"
    runs.mkdir(parents=True, exist_ok=True)
    out_dir = Path(tempfile.mkdtemp(dir=runs, prefix="experiment-"))
    out_path = out_dir / "candidate.tflite"
    out_path.write_bytes(tflite_bytes)
    (out_dir / "candidate.meta.json").write_text(payload + "\n", encoding="utf-8")
    print(f"Exported {out_path} ({len(tflite_bytes)} bytes, sha256={sha256[:16]}...)")


if __name__ == "__main__":
    main()
