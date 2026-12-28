package com.aeronavis.core.navigation.quality

import org.junit.Assert.assertEquals
import org.junit.Test

class GnssQualityStateMachineTest {

    @Test
    fun `rejected callbacks after last good fix still trigger outage timer`() {
        val sm = GnssQualityStateMachine()
        sm.onObservation(1_000_000_000L, 1_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.GOOD, sm.currentStatus().state)

        // Rejected callbacks arrive at 2s and 4s — outage timer must still fire
        sm.onObservation(2_000_000_000L, 2_000_000_000L, acceptedByGate = false, horizAccuracyM = 3.0)
        val status = sm.onObservation(4_000_000_000L, 4_000_000_000L, acceptedByGate = false, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.OUTAGE, status.state)
        assertEquals(QualityReasonCode.FRESHNESS_TIMEOUT, status.reasonCode)
    }

    @Test
    fun `one isolated fix never restores GOOD and three qualifying fixes recover`() {
        val sm = GnssQualityStateMachine()
        sm.onObservation(1_000_000_000L, 1_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        sm.tick(4_500_000_000L)
        assertEquals(FixQualityState.OUTAGE, sm.currentStatus().state)

        val r1 = sm.onObservation(5_000_000_000L, 5_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.RECOVERY, r1.state)

        val r2 = sm.onObservation(6_000_000_000L, 6_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.RECOVERY, r2.state)

        val r3 = sm.onObservation(7_000_000_000L, 7_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.GOOD, r3.state)
    }

    @Test
    fun `renewed loss during recovery returns to OUTAGE`() {
        val sm = GnssQualityStateMachine()
        sm.onObservation(1_000_000_000L, 1_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        sm.tick(4_500_000_000L)
        sm.onObservation(5_000_000_000L, 5_000_000_000L, acceptedByGate = true, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.RECOVERY, sm.currentStatus().state)

        val lost = sm.onObservation(5_500_000_000L, 5_500_000_000L, acceptedByGate = false, horizAccuracyM = 3.0)
        assertEquals(FixQualityState.OUTAGE, lost.state)
        assertEquals(QualityReasonCode.RENEWED_LOSS, lost.reasonCode)
    }
}
