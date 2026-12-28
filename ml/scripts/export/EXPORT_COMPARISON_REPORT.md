# LiteRT Float32 vs INT8 Export & Comparison Report (`#40`)

**Issue:** `#40` (`[P2 · 44/47] Export and compare float and INT8 LiteRT models`)  
**Decision:** **`REJECT_INT8_HOLD_BASELINE`** (`promoted_to_default: false`)  
**Config & Pre-declared Tolerances:** [ml/configs/export_litert_v1.json](../../configs/export_litert_v1.json)  
**Source Checkpoint (`#38`/`#39`):** `tcn_speed_change_v1` · `seed=42` · `5,922` params · receptive field `61` samples (`0.61 s`)  
**Source Checkpoint SHA-256:** `18a619f1dd57199898db872a4edc480ecd7381a4ca8be7303f6f6b7a7a19ec0b`  
**Norm Stats SHA-256 (train-only):** `4814357e78f2120c1b3aa1e6e6d04377d06c1c62680e90f800f3a96aa32baed7`

> [!IMPORTANT]
> **No model artifact is promoted by this report.**
> Real `ai-edge-litert` evaluation caught critical INT8 quantization regressions (`sigma_mps` collapsing to `0.000 m/s` below the `0.01 m/s` contract floor, `-4.618 m/s` uncertainty underestimation on rough cornering, and `26.54 m` accumulated endpoint drift over 50 s). In addition, real car pilot drives (`#19`) remain pending, so the non-learned 15-DOF ES-EKF + gated Car NHC baseline stays active per `#39`.

---

## 1. Frozen Conversion Toolchain

| Component | Version |
|---|---|
| Python | `3.12.14` |
| Platform | `macOS-27.2.1-arm64-arm-64bit` |
| NumPy | `2.5.5` |
| TensorFlow (converter) | `2.22.1` |
| Runtime (`ai-edge-litert`) | `2.5.0` |

- **Binary Artifacts:** Written to gitignored `ml/outputs/export/` (not committed).
- **Splits:** `64` synthetic `train` windows for per-channel `norm_stats` and INT8 representative calibration; `24` disjoint synthetic `calibration` windows + `1` `#5` contract golden window (`25` total) for numerical comparison; `sealed_test` blocked by `verify_no_holdout_leakage()`.

---

## 2. Exported Artifact Compatibility Manifest Summary

| Property | Float32 Reference | INT8 Full-Integer |
|---|---|---|
| Artifact size | `33,408` bytes | `22,264` bytes (`0.6664×` of float32) |
| Artifact SHA-256 | `5c6fb6215482a344dd4b7222a25314b781eb45181374b5114e8cc631ac45f19e` | `558a5124fb2c93e23319224334da9868f60bda64cc4c929393d7f65174d8aadc` |
| Input tensor | `serving_default_imu_window:0`, `[1, 200, 6]`, `float32` (signed) | `serving_default_imu_window:0`, `[1, 200, 6]`, `int8` (signed, `scale=0.04068190`, `zero_point=-11`, per-tensor) |
| Output tensor | `PartitionedCall:0`, `[1, 2]`, `float32` (signed) | `PartitionedCall:0`, `[1, 2]`, `int8` (signed, `scale=0.05731954`, `zero_point=-118`, per-tensor) |
| Output semantics | `[delta_v_forward_mps, sigma_mps]` (`std_mps`, not variance) | `[delta_v_forward_mps, sigma_mps]` (`std_mps`, not variance) |
| True graph operators | `ADD`, `CONCATENATION`, `CONV_2D`, `EXP`, `FULLY_CONNECTED`, `LOG`, `MAXIMUM`, `PAD`, `RESHAPE`, `STRIDED_SLICE` | Same 10 CPU builtin ops |
| Delegate policy | `CPU_BUILTIN_ONLY_NO_FLEX_NO_CUSTOM` | `CPU_BUILTIN_ONLY_NO_FLEX_NO_CUSTOM` |
| Schema & op gate | **PASS** | **PASS** |
| Host CPU latency (1 thread, macOS ARM64)* | cold `3.3957 ms`, p50 `0.0483 ms`, p95 `0.0505 ms`, max `0.0586 ms` | cold `0.3733 ms`, p50 `0.0362 ms`, p95 `0.0542 ms`, max `0.0659 ms` |

*\*Host macOS ARM64 reference timing only — NOT Android device-tier evidence. Device latency against `NFR-002` (p95 ≤ 15 ms) belongs to `#41`.*

> **Operator inspection note:** LiteRT's default `allocate_tensors()` inserts a runtime `DELEGATE` meta-op when XNNPACK auto-attaches. Extracting true model ops with `OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES` confirms all 10 FlatBuffer operators are standard CPU builtins with zero `Flex*` or custom ops.

---

## 3. Pre-Declared Tolerances vs Measured Numerical Comparison (`N = 25` windows)

Tolerances were frozen in [export_litert_v1.json](../../configs/export_litert_v1.json) before inspecting results.

| Metric | Float32 Limit | Float32 Measured | INT8 Limit | INT8 Measured |
|---|---:|---:|---:|---:|
| `delta_v` max abs (`m/s`) | `0.001` | `9.96e-7` (PASS) | `0.25` | `0.1289` (PASS) |
| `delta_v` RMSE (`m/s`) | `0.0005` | `4.98e-7` (PASS) | `0.10` | `0.0735` (PASS) |
| `delta_v` signed bias (`m/s`) | — | `+4.12e-8` | — | `+0.0406` |
| `sigma` max abs (`m/s`) | `0.001` | `2.43e-6` (PASS) | `0.15` | **`4.6181` (FAIL)** |
| `sigma` RMSE (`m/s`) | `0.0005` | `6.87e-7` (PASS) | `0.05` | **`0.9700` (FAIL)** |
| `sigma` min observed (`m/s`) | `≥ 0.01` | `0.8218` (PASS) | `≥ 0.01` | **`0.0000` (FAIL)** |
| Max trajectory drift (`50 s`, `v₀ = 12 m/s`) | `0.05 m` | `0.000068 m` (PASS) | `2.0 m` | **`26.5442 m` (FAIL)** |
| Input / output saturation rate | `0.0` / `0.0` | `0.0` / `0.0` (PASS) | `0.01` / `0.0` | `0.0` / `0.0` (PASS) |
| Constant-speed ambiguity preserved | `true` | `true` (PASS) | `true` | `true` (PASS) |
| **Overall numerical gate** | — | **PASS** | — | **FAIL** |

### Contract Golden Window (`docs/contracts/motion/golden_vectors.json`)

| Runtime | `delta_v_forward_mps` | `sigma_mps` | Raw INT8 |
|---|---:|---:|---|
| Source (NumPy float64) | `2.6876536` | `1.1535854` | — |
| LiteRT float32 | `2.6876535` | `1.1535854` | — |
| LiteRT INT8 (dequantized) | `2.8086577` | `1.2037104` | `[-69, -97]` |

---

## 4. Root-Cause Diagnosis of INT8 Failures

1. **`EXP` / `softplus` quantization collapse:** Because `tf.math.softplus(x) = log(1 + exp(x))` lowers to `EXP → ADD → LOG`, full-integer INT8 quantization assigns nearly all 256 bins across the exponential dynamic range. Low-variance inputs collapse `sigma_mps` to `0.000 m/s` (violating the `0.01 m/s` floor on stationary and constant-velocity windows), while high-uncertainty rough cornering (`idx=9`, source `11.382 m/s`) drops to `6.764 m/s` (`-4.618 m/s` error — severe overconfidence!).
2. **Accumulated signed bias in trajectory drift:** Although per-window `delta_v` residuals individually stayed inside tolerance (`max_abs = 0.129 m/s`, `rmse = 0.074 m/s`), the positive signed bias (`+0.0406 m/s/window`) integrated across 25 sequential 2-second windows (`3,152.95 m` reference travel) to **`+26.54 m` endpoint drift** — over `13×` the `2.0 m` pre-declared gate.
3. **Recommended follow-up before reconsidering INT8 (for future trained checkpoints after `#19`):**
   - Keep the output head (`softplus` + `sigma` floor) in `float32` (mixed precision) or replace `softplus` with a bounded/piecewise linear approximation or quantization-aware training (QAT), and re-test against the exact same pre-declared tolerances.

---

## 5. Compatibility Rejection Evidence

Verified in [ml/tests/export/test_export_litert.py](../../tests/export/test_export_litert.py):

| Failure Case | Expected & Observed |
|---|---|
| Reversed / wrong `VEHICLE_FLU` channel order | Rejected (`invalid or reversed channel order`) |
| Invalid quantization scale (`0.0`, `-0.05`, `NaN`, `Inf`) or `zero_point` (`-129`, `128`, `0.5`, `True`) | Rejected (`CompatibilityError` / manifest error) |
| Unsupported dtype (`uint8`, `float16`, `int16`) | Rejected (`unsupported dtype`) |
| Unsupported / Flex / custom op (`FlexConv2D`, `SELECT_TF_OPS_MATMUL`, `CUSTOM_MY_OP`, unlisted op) | Rejected (`operators: unsupported...`) |
| Schema / preprocessing / `uncertainty_type` (`variance_mps2`) mismatch | Rejected |
| Tampered `artifact_sha256` or `artifact_size_bytes` | Rejected |
| `calibration` or `sealed_test` split leakage in `norm_stats` or INT8 calibration | Rejected |
| Physical output violation (`|delta_v| > 30`, `sigma < 0.01`, `NaN`) | Rejected |
| Quantization regression + saturation above tolerance | Gate failed, `decide_promotion()` returned `REJECT_INT8_HOLD_BASELINE`, `promoted_to_default=False` |

---

## 6. Test Execution & Limitations

- `python3 -m unittest discover -s ml/tests -v` (Python `3.15.2`, no TF): **55 passed, 1 skipped** (optional real LiteRT test skipped cleanly).
- `litert-venv/bin/python -m unittest discover -s ml/tests/export -v` (Python `3.12.14`, TF `2.22.1`, `ai-edge-litert 2.5.0`): **13/13 passed** including end-to-end real LiteRT conversion & gate test.
- **Limitations:** Synthetic checkpoint and synthetic IMU windows only (real pilot drives `#19` pending). Host macOS ARM64 CPU latency does not establish Android device-tier performance (`#41`). Baseline `baseline_esekf_only` remains preserved.
