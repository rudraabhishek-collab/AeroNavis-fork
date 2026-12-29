"""Train causal TCN on 100 Hz KITTI OXTS drives and export INT8 LiteRT model."""

from __future__ import annotations

import hashlib
import json
import shutil
from pathlib import Path

import numpy as np
import tensorflow as tf

from ml.src.data.kitti.adapter import (
    KittiValidationError,
    build_causal_windows,
    load_kitti_oxts_sequence,
)


def main() -> None:
    tf.keras.utils.set_random_seed(42)
    kitti_root = Path("/Users/tiwarisumitmanoj/aeronavis-data/kitti")
    train_names = {"2011_09_28_drive_0002_extract", "2011_09_26_drive_0013_extract"}
    eval_names = {"2011_09_28_drive_0001_extract"}

    x_train_list, y_train_list = [], []
    x_eval_list, y_eval_list = [], []

    for oxts_dir in sorted(kitti_root.rglob("oxts")):
        seq_name = oxts_dir.parent.name
        try:
            report = load_kitti_oxts_sequence(oxts_dir)
        except KittiValidationError as exc:
            print(f"Skipping {seq_name}: {exc}")
            continue
        x, y = build_causal_windows(report.samples, window_size=200, stride=20)
        if seq_name in train_names:
            x_train_list.append(x)
            y_train_list.append(y)
        elif seq_name in eval_names:
            x_eval_list.append(x)
            y_eval_list.append(y)

    x_train = np.concatenate(x_train_list, axis=0)
    y_train = np.concatenate(y_train_list, axis=0)
    x_eval = np.concatenate(x_eval_list, axis=0)
    y_eval = np.concatenate(y_eval_list, axis=0)

    # Fit normalization on training split only
    mean = x_train.mean(axis=(0, 1), keepdims=True)
    std = np.maximum(x_train.std(axis=(0, 1), keepdims=True), 1e-6)
    x_train_n = ((x_train - mean) / std).astype(np.float32)
    x_eval_n = ((x_eval - mean) / std).astype(np.float32)

    # Causal 1D-TCN matching [1, 200, 6] -> [1, 2] (delta_v_forward_mps, sigma_mps)
    inputs = tf.keras.Input(shape=(200, 6), batch_size=1, name="imu_window")
    h = tf.keras.layers.Conv1D(16, kernel_size=5, padding="causal", activation="relu")(inputs)
    h = tf.keras.layers.Conv1D(16, kernel_size=5, dilation_rate=2, padding="causal", activation="relu")(h)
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
    mae_tcn = float(np.mean(np.abs(preds[:, 0:1] - y_eval)))
    mae_zero = float(np.mean(np.abs(y_eval)))
    print(f"Held-out MAE: TCN={mae_tcn:.4f} m/s vs Zero-Baseline={mae_zero:.4f} m/s (n={len(y_eval)})")

    # INT8 LiteRT export using training split representative dataset only
    def representative_dataset():
        for i in range(min(64, len(x_train_n))):
            yield [x_train_n[i : i + 1]]

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = representative_dataset
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    converter.inference_input_type = tf.int8
    converter.inference_output_type = tf.int8
    tflite_bytes = converter.convert()

    out_dir = Path("artifacts/models")
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / "tcn_speed_change_v1_int8.tflite"
    out_path.write_bytes(tflite_bytes)

    android_assets = Path("android/app/src/main/assets/models")
    android_assets.mkdir(parents=True, exist_ok=True)
    shutil.copy2(out_path, android_assets / "tcn_speed_change_v1_int8.tflite")

    sha256 = hashlib.sha256(tflite_bytes).hexdigest()
    meta = {
        "model_id": "tcn_speed_change_v1",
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
    (out_dir / "tcn_speed_change_v1_int8.meta.json").write_text(
        json.dumps(meta, indent=2) + "\n", encoding="utf-8"
    )
    print(f"Exported {out_path} ({len(tflite_bytes)} bytes, sha256={sha256[:16]}...)")


if __name__ == "__main__":
    main()
