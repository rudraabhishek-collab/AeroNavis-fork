package com.aeronavis.core.fusion.nominal

import org.junit.Assert.assertEquals
import org.junit.Test

class NominalPosePropagatorTest {

    private val origin = EnuOrigin(28.6139, 77.2090, 216.0)

    @Test
    fun `rest specific force with opposite gravity keeps velocity near zero`() {
        val prop = NominalPosePropagator()
        var state = NominalState(
            timestampNs = 0L,
            origin = origin,
            positionEnu = doubleArrayOf(0.0, 0.0, 0.0),
            velocityEnu = doubleArrayOf(0.0, 0.0, 0.0),
            quaternionWxyz = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        )
        for (i in 1..100) {
            state = prop.propagate(state, i * 10_000_000L, doubleArrayOf(0.0, 0.0, 9.80665), doubleArrayOf(0.0, 0.0, 0.0))
        }
        assertEquals(0.0, state.velocityEnu[0], 1e-6)
        assertEquals(0.0, state.velocityEnu[2], 1e-6)
    }

    @Test
    fun `constant 1 mps2 acceleration for 2 s from rest reaches 2 mps and 2 m`() {
        val prop = NominalPosePropagator()
        var state = NominalState(
            timestampNs = 0L,
            origin = origin,
            positionEnu = doubleArrayOf(0.0, 0.0, 0.0),
            velocityEnu = doubleArrayOf(0.0, 0.0, 0.0),
            quaternionWxyz = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        )
        for (i in 1..200) {
            state = prop.propagate(state, i * 10_000_000L, doubleArrayOf(1.0, 0.0, 9.80665), doubleArrayOf(0.0, 0.0, 0.0))
        }
        assertEquals(2.0, state.velocityEnu[0], 1e-3)
        assertEquals(2.0, state.positionEnu[0], 1e-2)
    }

    @Test
    fun `origin rebase preserves physical position`() {
        val prop = NominalPosePropagator()
        val state = NominalState(
            timestampNs = 0L,
            origin = origin,
            positionEnu = doubleArrayOf(100.0, 50.0, 0.0),
            velocityEnu = doubleArrayOf(0.0, 0.0, 0.0),
            quaternionWxyz = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        )
        val rebased = prop.rebaseOrigin(state, EnuOrigin(28.6140, 77.2091, 216.0))
        val roundTrip = prop.rebaseOrigin(rebased, origin)
        assertEquals(100.0, roundTrip.positionEnu[0], 1e-3)
        assertEquals(50.0, roundTrip.positionEnu[1], 1e-3)
    }

    @Test fun eastBecomesUpAtQuarterTurnOfLongitude() {
        val state = NominalState(1,EnuOrigin(0.0,0.0,0.0),DoubleArray(3),doubleArrayOf(1.0,0.0,0.0),
            doubleArrayOf(1.0,0.0,0.0,0.0))
        val p = com.aeronavis.core.fusion.covariance.CovarianceMatrix15.diagonal(DoubleArray(15) { it+1.0 })
        val (rotated,cov) = NominalPosePropagator().rebase(state,p,EnuOrigin(0.0,90.0,0.0))
        assertEquals(1.0,rotated.velocityEnu[2],1e-10)
        assertEquals(4.0,cov[5,5],1e-10)
        assertEquals(7.0,cov[6,6],1e-10)
    }
}
