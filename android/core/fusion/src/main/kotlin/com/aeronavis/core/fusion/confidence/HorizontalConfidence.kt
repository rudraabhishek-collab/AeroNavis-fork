package com.aeronavis.core.fusion.confidence

import com.aeronavis.core.fusion.covariance.CovarianceMatrix15
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class HorizontalCovariance2x2(
    val pEE: Double,
    val pEN: Double,
    val pNE: Double,
    val pNN: Double
) {
    companion object {
        fun fromCovariance15(cov: CovarianceMatrix15): HorizontalCovariance2x2 =
            HorizontalCovariance2x2(
                pEE = cov[0, 0],
                pEN = cov[0, 1],
                pNE = cov[1, 0],
                pNN = cov[1, 1]
            )
    }
}

data class CalibrationProfile(
    val deviceTier: String,
    val condition: String,
    val inflationFactor: Double = 1.0,
    val qualified: Boolean = true
) {
    init {
        require(inflationFactor.isFinite() && inflationFactor >= 1.0) {
            "Inflation factor must be finite and >= 1.0"
        }
    }
}

sealed class HorizontalBoundResult {
    data class Valid(
        val rawRadiusM: Double,
        val calibratedRadiusM: Double,
        val lambdaMaxM2: Double,
        val inflationFactor: Double
    ) : HorizontalBoundResult()

    data class Unavailable(val reason: String) : HorizontalBoundResult()
}

data class CalibrationSample(
    val deviceTier: String,
    val condition: String,
    val horizontalErrorM: Double,
    val rawRadiusM: Double
)

data class GroupContainmentReport(
    val deviceTier: String,
    val condition: String,
    val sampleCount: Int,
    val empiricalContainment: Double,
    val medianRadiusM: Double,
    val p95RadiusM: Double,
    val recommendedInflation: Double,
    val qualified: Boolean
)

/**
 * Computes conservative enclosing horizontal uncertainty bounds using
 * r = sqrt(5.991 * lambda_max(P_EN)) and calibrates inflation from calibration drives only.
 * Road ambiguity is kept strictly separate from this statistical calculation.
 */
object HorizontalConfidenceCalculator {

    const val CHI_SQUARE_95_2DOF = 5.991
    private const val SYMMETRY_TOL = 1e-10
    private const val PSD_TOL = -1e-12

    fun computeEnclosingRadius(
        cov: HorizontalCovariance2x2,
        profile: CalibrationProfile = CalibrationProfile("default", "calibrated", 1.0, true)
    ): HorizontalBoundResult {
        if (!profile.qualified) {
            return HorizontalBoundResult.Unavailable("Unqualified device or condition group")
        }
        val entries = doubleArrayOf(cov.pEE, cov.pEN, cov.pNE, cov.pNN)
        if (entries.any { !it.isFinite() }) {
            return HorizontalBoundResult.Unavailable("Non-finite horizontal covariance")
        }
        if (abs(cov.pEN - cov.pNE) > SYMMETRY_TOL) {
            return HorizontalBoundResult.Unavailable("Asymmetric horizontal covariance")
        }

        val offDiag = 0.5 * (cov.pEN + cov.pNE)
        val halfTrace = 0.5 * (cov.pEE + cov.pNN)
        val halfDiff = 0.5 * (cov.pEE - cov.pNN)
        val disc = sqrt(halfDiff * halfDiff + offDiag * offDiag)

        val lambdaMax = halfTrace + disc
        val lambdaMin = halfTrace - disc
        if (lambdaMin < PSD_TOL || lambdaMax < 0.0) {
            return HorizontalBoundResult.Unavailable("Negative-definite horizontal covariance")
        }

        val rawRadius = sqrt(CHI_SQUARE_95_2DOF * max(0.0, lambdaMax))
        val calibratedRadius = rawRadius * profile.inflationFactor
        return HorizontalBoundResult.Valid(
            rawRadiusM = rawRadius,
            calibratedRadiusM = calibratedRadius,
            lambdaMaxM2 = lambdaMax,
            inflationFactor = profile.inflationFactor
        )
    }

    fun evaluateCalibrationByGroup(
        samples: List<CalibrationSample>,
        targetCoverage: Double = 0.95,
        minSamplesPerGroup: Int = 20
    ): List<GroupContainmentReport> {
        require(targetCoverage in 0.5..0.999) { "Invalid targetCoverage" }
        return samples
            .groupBy { it.deviceTier to it.condition }
            .entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }))
            .map { (key, group) ->
                val n = group.size
                val inside = group.count { it.horizontalErrorM <= it.rawRadiusM }
                val coverage = if (n > 0) inside.toDouble() / n else 0.0

                val sortedRadii = group.map { it.rawRadiusM }.sorted()
                val medianR = percentile(sortedRadii, 0.50)
                val p95R = percentile(sortedRadii, 0.95)

                val ratios = group
                    .filter { it.rawRadiusM > 0.0 }
                    .map { it.horizontalErrorM / it.rawRadiusM }
                    .sorted()
                val recInflation = if (ratios.isEmpty()) 1.0 else max(1.0, percentile(ratios, targetCoverage))

                GroupContainmentReport(
                    deviceTier = key.first,
                    condition = key.second,
                    sampleCount = n,
                    empiricalContainment = coverage,
                    medianRadiusM = medianR,
                    p95RadiusM = p95R,
                    recommendedInflation = recInflation,
                    qualified = n >= minSamplesPerGroup
                )
            }
    }

    private fun percentile(sortedValues: List<Double>, q: Double): Double {
        if (sortedValues.isEmpty()) return 0.0
        val idx = kotlin.math.ceil(q * sortedValues.size).toInt().coerceIn(1, sortedValues.size) - 1
        return sortedValues[idx]
    }
}
