# Horizontal Uncertainty Bounds & Calibration (`android/core/fusion/confidence/`)

**Issue:** `#34` (`[30/70 P0] Compute and calibrate horizontal uncertainty bounds`)  
**Requirements:** `FR-009`, `AN-033`, `M3`  
**Implementation:** [HorizontalConfidence.kt](../src/main/kotlin/com/aeronavis/core/fusion/confidence/HorizontalConfidence.kt)  
**Tests:** [HorizontalConfidenceTest.kt](../src/test/kotlin/com/aeronavis/core/fusion/confidence/HorizontalConfidenceTest.kt)

## 1. Enclosing Circle Formula

Given horizontal covariance $\mathbf{P}_{EN} \in \mathbb{R}^{2\times 2}$ in $\text{m}^2$ ([docs/TRD.md](../../../../docs/TRD.md) §3):

$$r_{\text{raw}} = \sqrt{5.991 \times \lambda_{\max}(\mathbf{P}_{EN})}$$

- **Analytic Fixture:** For diagonal $\mathbf{P}_{EN} = \text{diag}(4.0, 9.0)\text{ m}^2$, $\lambda_{\max} = 9.0$ and $r_{\text{raw}} = \sqrt{5.991 \times 9.0} \approx 7.343\text{ m}$. Any 2D rotation $\mathbf{R}(\theta)\mathbf{P}_{EN}\mathbf{R}(\theta)^T$ preserves $\lambda_{\max}$ and $r_{\text{raw}}$.
- **Fail-Closed Rule:** Non-finite, asymmetric (`|P_EN - P_NE| > 1e-10`), negative-definite (`lambda_min < -1e-12`), or unqualified device/condition inputs return `HorizontalBoundResult.Unavailable` (never `0.0`).

## 2. Calibration Policy & Limitations

- Inflation factors ($\ge 1.0$) are fitted strictly on **calibration drives**, grouped by `(deviceTier, condition)`, and retain `(medianRadiusM, p95RadiusM)` alongside empirical containment.
- Underpowered groups (`sampleCount < minSamplesPerGroup`) are marked `qualified = false` and withhold numeric bounds.
- Road-segment ambiguity is handled separately in `#44`. Final field-coverage claims are reserved for `#60`.
