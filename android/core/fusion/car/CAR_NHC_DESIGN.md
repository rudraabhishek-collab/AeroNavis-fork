# Gated Soft Car Motion Constraints (`android/core/fusion/car/`)

**Issue:** `#30` (`[P0 · 11/47] Gate soft car motion constraints`)  
**Requirements:** `FR-007`, `AN-029`, `M3`  
**Implementation:** [CarMotionConstraint.kt](../src/main/kotlin/com/aeronavis/core/fusion/car/CarMotionConstraint.kt)  
**Tests:** [CarMotionConstraintTest.kt](../src/test/kotlin/com/aeronavis/core/fusion/car/CarMotionConstraintTest.kt)

## 1. Lever-Arm Kinematics & Forward Speed Rule

$$\mathbf{v}_{\text{ref}, b} = (\mathbf{R}_b^n)^T \mathbf{v}_{\text{ENU}} - \boldsymbol{\omega}_b \times \mathbf{l}_b$$

- **Forward speed ($v_{\text{ref}, x}$) is left unconstrained** ([docs/TRD.md](../../../../docs/TRD.md) §3).
- Soft pseudo-measurements ($v_{\text{ref}, y} \approx 0$, $v_{\text{ref}, z} \approx 0$) are applied via Joseph-form covariance update.
- **Car MVP Only:** Cannot be reused for motorcycles (`FR-012`) without separate lean-angle and vibration validation.

## 2. Skip & Noise-Inflation Conditions

| Condition | Action | `CarConstraintSkipReason` |
|---|---|---|
| `yawResolved == false` | Skip | `ALIGNMENT_UNRESOLVED` |
| `mountStable == false` | Skip | `MOUNT_CHANGE_DETECTED` |
| `reverseUncertain == true` | Skip | `UNCERTAIN_REVERSE_TRAVEL` |
| `slipDetected` or `|ω_z| > 0.85 rad/s` | Skip | `HIGH_SLIP_OR_SHARP_TURN` |
| `roughRoadScore > 0.8` | Skip | `ROUGH_ROAD_EXCEEDED` |
| Moderate turn (`0.35 < |ω_z| <= 0.85`) | Inflate $\sigma$ (`2.0×`) | `NONE` |
| Moderate roughness (`0.4 < score <= 0.8`) | Inflate $\sigma$ (`2.5×`) | `NONE` |
