# 15-State Error-State Covariance Design & Fixture (`android/core/fusion/covariance/`)

## Correction and frame conventions in this working tree

Use 15 errors ordered as ENU position (m), velocity (m/s), right body attitude (rad), accelerometer bias (m/s²) and gyro bias (rad/s), each three-dimensional. Validate every finite variance and absolute symmetry within 1e-10 before averaging roundoff. Normalize by standard deviations for dimensionless LDLᵀ pivots. Zero variance requires zero covariance with every component. Reject negative pivots below −1e-12 and inconsistent residuals on null pivots. Singular PSD priors are legal. Innovation solves require positive pivots.

GnssMeasurementFuser.correct requires a prediction at the observation epoch. The short owner bridge transports P by FPFᵀ with Fpv = Δt I for at most 100 ms, constant velocity and no modeled extra process noise. Reject older observations without an exact buffered prediction. No rewind or replay is claimed. Let H select east and north positions. Approximate independent measurement variance as R = max(1 m, reported accuracy)² I. Android accuracy is a radial statistic. This conservative proxy needs device calibration. For residual v and S = HPHᵀ + R, solve with a two-pivot LDLᵀ factorization. Reject nonfinite results or vᵀS⁻¹v > 9.21. This nominal two-axis threshold assumes Gaussian errors and cannot certify multipath rejection.

Use K = PHᵀS⁻¹ and δ = Kv, including correlated states. The stabilized posterior is (I−KH)P(I−KH)ᵀ + KRKᵀ. Apply the existing first-order right-error reset with δθ and revalidate. Inject via right Hamilton quaternion multiplication and normalization. An isotropic position variance of 4 m² and measurement variance 4 m² give gain 0.5 and posterior 2 m². A 2 m east innovation with east/velocity covariance 2 gives 0.5 m/s velocity correction and reduces velocity variance from 4 to 3.5. The regression checks those numbers.

Rebasing uses the new ENU basis transpose times the old basis in ECEF. Rotate navigation velocity and attitude and transform P using diag(R,R,I,I,I). Body errors and biases retain their frame. Use the coupled rebase overload whenever covariance exists. The equatorial 90° longitude test rotates old east into new up. The unaligned satellite-only gate limits displacement to 60 m/s times elapsed seconds plus three combined standard deviations. It retains full fix variance. It cannot reject every plausible displaced road or correlated fix.


**Issue:** `#28` (`[27/70 P1] Propagate and reset the 15-state covariance`)  
**Requirements:** `FR-007`, `AN-027`, `M3`  
**Implementation:** [CovarianceModels.kt](../src/main/kotlin/com/aeronavis/core/fusion/covariance/CovarianceModels.kt) · [ErrorStateCovariance.kt](../src/main/kotlin/com/aeronavis/core/fusion/covariance/ErrorStateCovariance.kt)  
**Tests:** [ErrorStateCovarianceTest.kt](../src/test/kotlin/com/aeronavis/core/fusion/covariance/ErrorStateCovarianceTest.kt)

## 1. Error-State Coordinates ($\delta\mathbf{x} \in \mathbb{R}^{15}$)

| Indices | Symbol | Units | Frame / Convention |
|---|---|---|---|
| `0..2` | $\delta\mathbf{p}$ | `m` | Position error in `LOCAL_ENU` |
| `3..5` | $\delta\mathbf{v}$ | `m/s` | Velocity error in `LOCAL_ENU` |
| `6..8` | $\delta\boldsymbol{\theta}$ | `rad` | Attitude error (right-perturbation in `VEHICLE_FLU`) |
| `9..11` | $\delta\mathbf{b}_a$ | `m/s^2` | Accelerometer bias error |
| `12..14` | $\delta\mathbf{b}_g$ | `rad/s` | Gyroscope bias error |

## 2. Parameter Provenance & Numerical Tolerances

- **Reference Formulation:** Solà, *Quaternion kinematics for the error-state Kalman filter* ([arXiv:1711.02508](https://arxiv.org/abs/1711.02508)) & [docs/TRD.md](../../../../docs/TRD.md) §2.
- **Default Noise Parameters (`ImuNoiseParameters.DEFAULT_CONSUMER_MEMS`)**:
  - `accelNoiseDensity`: `0.02 m/s^2 / sqrt(Hz)`
  - `gyroNoiseDensity`: `0.0015 rad/s / sqrt(Hz)`
  - `accelBiasWalk`: `0.001 m/s^3 / sqrt(Hz)`
  - `gyroBiasWalk`: `0.0001 rad/s^2 / sqrt(Hz)`
- **Numerical Tolerances**:
  - `SYMMETRY_TOLERANCE = 1e-10`: Flags asymmetric drift beyond floating-point rounding before symmetrizing $\frac{1}{2}(\mathbf{P} + \mathbf{P}^T)$.
  - `PSD_TOLERANCE = -1e-12`: LDL^T diagonal pivots must satisfy $d_i \ge -10^{-12}$ (fails closed on negative-definite or `NaN`/`Inf` matrices).

## 3. Shared Handoff Fixture (`#29`, `#34`)

- Initial diagonal $\mathbf{P}_0 = \text{diag}(1.0\text{ m}^2 \times 3,\ 0.25\text{ m}^2/\text{s}^2 \times 3,\ 0.01\text{ rad}^2 \times 3,\ 0.01\text{ m}^2/\text{s}^4 \times 3,\ 10^{-4}\text{ rad}^2/\text{s}^2 \times 3)$.
- Propagating `100` steps at `dt = 0.01 s` (`1.0 s`) with zero GNSS updates strictly increases `P[0,0]` (`E` variance) and `P[3,3]` (`vE` variance) while keeping $\mathbf{P}$ finite, symmetric, and positive semidefinite.

## 4. Aligned car correction

The phone velocity is expressed in ENU. R maps forward, left and up (FLU) to ENU. For a level vehicle moving forward, GNSS course clockwise from north gives ENU yaw π/2 − course. The owner requires stable mounting, resolved alignment, healthy tracking and a moving course at ≥1.5 m/s to initialize yaw. This assumes forward motion. Course alone cannot distinguish reversing from a change of vehicle heading. Live satellite tracking keeps the alignment gate closed.

Let l be the vector from the vehicle reference point to the phone in FLU. The predicted reference velocity is
`Rᵀ v − (ω_measured − b_g) × l`. Constrain only its lateral and vertical components, with residual equal to their negative. For a right attitude perturbation, use the corresponding rows of

`H = [0, Rᵀ, [Rᵀ v]×, 0, −[l]×]`.

The lever arm is treated as known. The observation noise is diagonal and treated as independent of the prior. Repeated constraints on rough roads and shared gyro noise can violate this approximation. The gate skips uncertain reverse travel, slip and severe turns. The filter solves the two-dimensional innovation system by LDLᵀ, updates covariance in Joseph form, injects all 15 error components and transforms covariance to the reset attitude coordinates. Applying just the velocity correction would leave the nominal state inconsistent with its covariance.

For the identity rotation fixture in CarMotionConstraintTest, the lateral innovation variance is 0.5 + 100 × 0.01 + 4 × 0.0001 + 0.25² = 1.5629 m²/s². A lateral residual of −1 m/s changes north velocity from 1 to approximately 0.68008 m/s. This analytical check covers a single linearization. It does not establish field accuracy.
