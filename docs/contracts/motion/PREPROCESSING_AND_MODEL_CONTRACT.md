# Motion Preprocessing & Model Compatibility Contract

**Schema Version:** `1.0.0`  
**Preprocessing Version:** `1.0.0`  
**Issue:** `#5` (`[05/70 P0] Freeze preprocessing and model compatibility contracts`)  
**Requirements:** `FR-008`, `NFR-002`, `AN-005`, `M0`  
**Scope:** Car MVP optional motion-assistance contract only. No live adaptation, cloud inference, or default enablement.

---

## 1. Input Tensor Specification

Python training/export and Android LiteRT inference **MUST** construct identical causal windows from mounted vehicle-frame (`VEHICLE_FLU`) IMU streams ([SENSOR_TIMESTAMPS_AND_COORDINATES.md](../sensors/SENSOR_TIMESTAMPS_AND_COORDINATES.md)).

| Property | Contract Value | Notes |
|---|---|---|
| **Tensor Shape** | `[batch, 200, 6]` | Single-sample mobile inference uses `batch = 1` (`[1, 200, 6]` = `1,200` channel values). |
| **Sample Grid** | `100 Hz` (`dt = 0.01 s`, `10_000_000 ns`) | Causal window `[t_end - 1.99 s, t_end]` ending at `window_end_time_ns` (`elapsedRealtimeNanos`). |
| **Window Duration** | `2.00 s` (`200` samples) | Anchor speed $v_x(t_{\text{start}})$ is carried externally; constant speed is unobservable from acceleration alone ([TRD.md](../../TRD.md) §4). |
| **Coordinate Frame** | `VEHICLE_FLU` | Forward (`+Xv`), Left (`+Yv`), Up (`+Zv`), right-handed. |

### 1.1 Exact Channel Ordering (`axis = -1`, size `6`)

| Index | Channel Name | Vehicle Axis | Units | Description |
|---|---|---|---|---|
| `0` | `accel_x_mps2` | `+Xv` (Forward) | `m/s^2` | Specific force along vehicle forward axis |
| `1` | `accel_y_mps2` | `+Yv` (Left) | `m/s^2` | Specific force along vehicle left axis |
| `2` | `accel_z_mps2` | `+Zv` (Up) | `m/s^2` | Specific force along vehicle up axis (stationary $\approx +9.80665$) |
| `3` | `gyro_x_rads` | About `+Xv` (Roll) | `rad/s` | Angular rate about forward axis |
| `4` | `gyro_y_rads` | About `+Yv` (Pitch) | `rad/s` | Angular rate about left axis |
| `5` | `gyro_z_rads` | About `+Zv` (Yaw) | `rad/s` | Angular rate about up axis |

### 1.2 Normalization & Invalid-Window Rejection Rules

- **Normalization Source**: Per-channel `mean[6]` and `std[6]` (`std[c] > 0`) computed strictly on the **training split** and frozen in model metadata (`norm_stats_sha256`):
  $$x_{\text{norm}}[t, c] = \frac{x_{\text{raw}}[t, c] - \text{mean}[c]}{\text{std}[c]}$$
- **Invalid-Window Rejection Rules** (must fail closed and leave the validated ES-EKF baseline active):
  1. `schema_version != "1.0.0"` or `preprocessing_version != "1.0.0"`.
  2. Channel list does not match the exact 6-element order in §1.1 (e.g., reversed channels).
  3. Sample count $\ne 200$ (`len != 1200` flattened values) or non-finite values (`NaN`, `Inf`).
  4. Raw sample timestamp gap $> 25\text{ ms}$ (`25_000_000 ns`), non-monotonic `measurement_time_ns`, or `boot_epoch` mismatch.
  5. `yaw_resolved == false` (phone-to-vehicle alignment unverified).

---

## 2. Output Tensor & Uncertainty Interpretation

| Output Index / Name | Type | Units | Valid Range | Meaning |
|---|---|---|---|---|
| `0`: `delta_v_forward_mps` | `float32` / `int8` | `m/s` | `[-30.0, +30.0]` | Predicted forward speed change $\Delta v_x = v_x(t_{\text{end}}) - v_x(t_{\text{start}})$ over the `2.00 s` window. |
| `1`: `sigma_mps` | `float32` / `int8` | `m/s` | `[0.01, 20.0]` | **Standard deviation** ($\sigma_{\Delta v}$), **NOT variance**. Variance is $\sigma^2_{\Delta v}$ (`m^2/s^2`). |

- **Variance vs. Standard Deviation**: The model outputs **standard deviation** (`sigma_mps`, `m/s`). Any downstream filter weighting requiring variance **MUST** square it ($\sigma^2 = \text{sigma\_mps}^2$).
- **Correlated Noise Rule**: Overlapping windows share IMU noise; outputs **MUST NOT** be injected as independent velocity fixes ([TRD.md](../../TRD.md) §4).

---

## 3. Model Versioning & Quantization Contract

Every exported LiteRT artifact (`.tflite`) **MUST** ship with a sidecar metadata block containing:
- `model_version` (SemVer, e.g. `"0.1.0-contract"`)
- `preprocessing_version` (`"1.0.0"` — must match runtime)
- `artifact_sha256` (lowercase hex SHA-256 of `.tflite` bytes)
- `runtime` (`"litert_cpu_float32"` or `"litert_cpu_int8"`)
- `input_quantization` & `output_quantization` (`dtype`, `scale`, `zero_point`)

### 3.1 INT8 Affine Quantization, Rounding & Saturation

For `int8` tensors ($q \in [-128, 127]$) with `scale > 0` and `zero_point` $\in [-128, 127]$:

- **Quantize (`float32` → `int8`)**:
  $$q = \text{clip}\!\left(\text{round\_half\_to\_even}\!\left(\frac{x}{\text{scale}}\right) + \text{zero\_point},\ -128,\ 127\right)$$
- **Dequantize (`int8` → `float32`)**:
  $$\hat{x} = (q - \text{zero\_point}) \times \text{scale}$$

### 3.2 Compatibility Rejection Rules

1. Reject any model whose `preprocessing_version != "1.0.0"` or `artifact_sha256` fails verification.
2. Reject unsupported `dtype` (only `float32` and `int8` are permitted) or `scale <= 0`.
3. Reject outputs outside valid physical ranges (`|delta_v_forward_mps| > 30.0` or `sigma_mps < 0.01`).

---

## 4. Golden Vectors & Automated Verification

Paired float32 and INT8 golden input/output fixtures and negative rejection cases are stored in [golden_vectors.json](golden_vectors.json) and verified by [check_motion_contract.py](check_motion_contract.py):

```bash
python3 docs/contracts/motion/check_motion_contract.py
```
