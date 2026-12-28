package com.aeronavis.core.fusion.measurements

import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.fusion.nominal.NominalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GnssMeasurementFuserTest {

    private val origin = EnuOrigin(28.6139, 77.2090, 216.0)

    private fun baseState(tNs: Long = 1_000_000_000L) = NominalState(
        timestampNs = tNs,
        origin = origin,
        positionEnu = doubleArrayOf(10.0, 20.0, 0.0),
        velocityEnu = doubleArrayOf(0.0, 0.0, 0.0),
        quaternionWxyz = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
    )

    @Test
    fun `position-only fix updates position without fabricating velocity`() {
        val fuser = GnssMeasurementFuser()
        val (updated, decision) = fuser.fuse(
            predictedAtObs = baseState(),
            currentFilterTimeNs = 1_000_000_000L,
            horizVarEn = doubleArrayOf(4.0, 4.0),
            candidate = GnssCandidate(1_000_000_000L, doubleArrayOf(12.0, 20.0), horizAccuracyM = 2.0, speedMps = null)
        )
        assertTrue(decision.accepted)
        assertTrue(decision.courseSuppressed)
        assertEquals(11.0, updated.positionEnu[0], 1e-6)
        assertEquals(0.0, updated.velocityEnu[0], 1e-6)
    }

    @Test
    fun `multipath spike is rejected and cannot snap state`() {
        val fuser = GnssMeasurementFuser()
        val (updated, decision) = fuser.fuse(
            predictedAtObs = baseState(),
            currentFilterTimeNs = 1_000_000_000L,
            horizVarEn = doubleArrayOf(4.0, 4.0),
            candidate = GnssCandidate(1_000_000_000L, doubleArrayOf(150.0, 20.0), horizAccuracyM = 3.0)
        )
        assertFalse(decision.accepted)
        assertEquals("MAHALANOBIS_SPIKE_REJECTED", decision.rejectionReason)
        assertEquals(10.0, updated.positionEnu[0], 1e-6)
    }

    @Test
    fun `stale measurement beyond buffer is rejected`() {
        val fuser = GnssMeasurementFuser(maxBufferLatenessNs = 2_000_000_000L)
        val (_, decision) = fuser.fuse(
            predictedAtObs = baseState(1_000_000_000L),
            currentFilterTimeNs = 5_000_000_000L,
            horizVarEn = doubleArrayOf(4.0, 4.0),
            candidate = GnssCandidate(1_000_000_000L, doubleArrayOf(11.0, 20.0), horizAccuracyM = 2.0)
        )
        assertFalse(decision.accepted)
        assertEquals("STALE_OUTSIDE_BUFFER", decision.rejectionReason)
    }
}
