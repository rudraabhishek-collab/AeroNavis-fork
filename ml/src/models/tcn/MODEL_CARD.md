# Model Card Draft — Causal Speed-Change TCN (`ml/src/models/tcn/`)

**Issue:** `#38` (`[P2 · 42/47] Implement the causal speed-change experiment`)  
**Status:** Experimental Research Prototype (not enabled by default; promotion gated by `#53`).  
**Configuration:** [ml/configs/tcn_speed_change_v1.json](../../../configs/tcn_speed_change_v1.json)

## 1. Architecture & Receptive Field

- **Input:** `[batch, 200, 6]` `VEHICLE_FLU` 100 Hz causal window (`accel_x/y/z` in `m/s^2`, `gyro_x/y/z` in `rad/s`) per [PREPROCESSING_AND_MODEL_CONTRACT.md](../../../../docs/contracts/motion/PREPROCESSING_AND_MODEL_CONTRACT.md).
- **Padding:** Strict left-only zero padding `left_pad = (kernel_size - 1) * dilation` (zero future leakage).
- **Default Config (`tcn_speed_change_v1.json`):** `channels = [16, 16, 16, 16]`, `kernel_size = 3`, `dilations = [1, 2, 4, 8]`.
- **Receptive Field:** $R = 1 + 2(3 - 1)(1 + 2 + 4 + 8) = 61$ samples (`0.61 s` at 100 Hz).
- **Parameter Count:** `5,922` parameters (~23.7 KB in float32).
- **Outputs:**
  - `delta_v_forward_mps`: Predicted forward speed change $\Delta v_x$ over the `2.00 s` window (`m/s`).
  - `sigma_mps`: Standard deviation $\sigma_{\Delta v}$ (`m/s`, floored at `0.01 m/s`).

## 2. Assumptions & Limitations

1. **Constant-Speed Unobservability:** Identical stationary (`v = 0`) and constant-velocity (`v = 20 m/s`) IMU windows produce identical outputs; anchor speed uncertainty must be carried externally in `#42` / ES-EKF.
2. **Correlated Noise:** Overlapping 200-sample windows share IMU noise and must never be injected as independent velocity fixes.
3. **Holdout Isolation:** `sealed_test` drives are strictly excluded from model construction and tuning.
