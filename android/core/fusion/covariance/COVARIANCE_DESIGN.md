# 15-State Error-State Covariance Design & Fixture (`android/core/fusion/covariance/`)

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
