package com.aeronavis.core.fusion.measurements

import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.fusion.nominal.NominalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.aeronavis.core.fusion.covariance.*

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

    @Test fun posteriorAndRejections() {
        val p = CovarianceMatrix15.diagonal(DoubleArray(15) { 4.0 })
        p[0,3] = 2.0
        p[3,0] = 2.0
        val f = GnssMeasurementFuser()
        val c = GnssCandidate(5, doubleArrayOf(12.0,20.0),2.0)
        val state = baseState(5)
        val result = f.correct(state,5,p,c)
        assertEquals(2.0,result.covariance[0,0],1e-10)
        assertEquals(3.5,result.covariance[3,3],1e-10)
        assertEquals(0.5,result.state.velocityEnu[0],1e-10)
        assertFalse(f.correct(result.state,5,result.covariance,c).decision.accepted)
        assertFalse(f.correct(state,4,p,c).decision.accepted)
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0)) {
            assertTrue(f.correct(state,5,p,c.copy(horizAccuracyM=bad)).state === state)
            p[0,0] = bad
            assertTrue(p.validate() is CovarianceValidationResult.Invalid)
        }
        p[0,0] = 1.0 // rank one block
        assertTrue(p.validate() is CovarianceValidationResult.Valid)
        p[0,3] = 0.0
        assertTrue(p.validate() is CovarianceValidationResult.Invalid)
        assertTrue(CovarianceMatrix15.diagonal(DoubleArray(15) { Double.MAX_VALUE }).validate() is CovarianceValidationResult.Valid)
    }
}
