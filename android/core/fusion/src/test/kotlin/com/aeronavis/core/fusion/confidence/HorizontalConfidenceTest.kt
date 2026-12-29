package com.aeronavis.core.fusion.confidence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class HorizontalConfidenceTest {

    private fun rotateCov2x2(pEE: Double, pNN: Double, angleRad: Double): HorizontalCovariance2x2 {
        val c = cos(angleRad)
        val s = sin(angleRad)
        val r00 = c * c * pEE + s * s * pNN
        val r01 = c * s * (pEE - pNN)
        val r11 = s * s * pEE + c * c * pNN
        return HorizontalCovariance2x2(r00, r01, r01, r11)
    }

    @Test
    fun `diagonal 4 and 9 m2 yields ~7_34 m radius and rotation preserves radius`() {
        val diag = HorizontalCovariance2x2(4.0, 0.0, 0.0, 9.0)
        val res = HorizontalConfidenceCalculator.computeEnclosingRadius(diag)
        assertTrue(res is HorizontalBoundResult.Valid)
        val valid = res as HorizontalBoundResult.Valid
        assertEquals(7.3429558, valid.rawRadiusM, 1e-4)

        // Rotate ellipse by 37 degrees -> enclosing radius must remain identical
        val rotated = rotateCov2x2(4.0, 9.0, Math.toRadians(37.0))
        val rotRes = HorizontalConfidenceCalculator.computeEnclosingRadius(rotated) as HorizontalBoundResult.Valid
        assertEquals(valid.rawRadiusM, rotRes.rawRadiusM, 1e-6)
    }

    @Test
    fun `isotropic covariance yields exact sqrt of 5_991 times sigma2`() {
        val iso = HorizontalCovariance2x2(4.0, 0.0, 0.0, 4.0)
        val res = HorizontalConfidenceCalculator.computeEnclosingRadius(iso) as HorizontalBoundResult.Valid
        assertEquals(kotlin.math.sqrt(5.991 * 4.0), res.rawRadiusM, 1e-6)
    }

    @Test
    fun `invalid or unqualified covariance returns Unavailable, never zero`() {
        val nanCov = HorizontalCovariance2x2(Double.NaN, 0.0, 0.0, 4.0)
        assertTrue(HorizontalConfidenceCalculator.computeEnclosingRadius(nanCov) is HorizontalBoundResult.Unavailable)

        val negDef = HorizontalCovariance2x2(1.0, 3.0, 3.0, 1.0) // det = -8 < 0
        assertTrue(HorizontalConfidenceCalculator.computeEnclosingRadius(negDef) is HorizontalBoundResult.Unavailable)

        val asym = HorizontalCovariance2x2(4.0, 0.5, 0.0, 4.0)
        assertTrue(HorizontalConfidenceCalculator.computeEnclosingRadius(asym) is HorizontalBoundResult.Unavailable)

        val unqualified = CalibrationProfile("entry", "tunnel", inflationFactor = 1.0, qualified = false)
        assertTrue(
            HorizontalConfidenceCalculator.computeEnclosingRadius(
                HorizontalCovariance2x2(4.0, 0.0, 0.0, 4.0),
                unqualified
            ) is HorizontalBoundResult.Unavailable
        )
    }

    @Test
    fun `empirical containment grouped by device and condition flags underpowered groups`() {
        val samples = (1..20).map { i ->
            CalibrationSample("mid", "urban", horizontalErrorM = i * 0.3, rawRadiusM = 5.0)
        } + listOf(
            CalibrationSample("entry", "tunnel", horizontalErrorM = 8.0, rawRadiusM = 5.0)
        )

        val reports = HorizontalConfidenceCalculator.evaluateCalibrationByGroup(samples, minSamplesPerGroup = 20)
        assertEquals(2, reports.size)
        val entryTunnel = reports.first { it.deviceTier == "entry" }
        val midUrban = reports.first { it.deviceTier == "mid" }

        assertFalse(entryTunnel.qualified)
        assertTrue(midUrban.qualified)
        assertTrue(midUrban.recommendedInflation >= 1.0)
    }
}
