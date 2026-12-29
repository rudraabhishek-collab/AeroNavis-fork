package com.aeronavis.core.navigation.guidance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidancePolicyEngineTest {

    private val engine = GuidancePolicyEngine()

    @Test
    fun `conflicting exits pause guidance with no instruction`() {
        val d = engine.evaluate(
            GuidancePolicyInput(
                fixReliable = true,
                sensorTimingValid = true,
                mountValid = true,
                remainingApprovedHorizonS = 30.0,
                candidateManeuvers = listOf("Turn Left", "Keep Right"),
                networkAvailable = true
            )
        )
        assertEquals(GuidanceMode.PAUSED, d.mode)
        assertEquals(GuidanceReasonCode.AMBIGUOUS_FORK, d.reasonCode)
        assertNull(d.instructionToShow)
    }

    @Test
    fun `network loss alone does not pause a healthy trip`() {
        val d = engine.evaluate(
            GuidancePolicyInput(
                fixReliable = true,
                sensorTimingValid = true,
                mountValid = true,
                remainingApprovedHorizonS = 0.0,
                candidateManeuvers = listOf("Continue Straight"),
                networkAvailable = false,
                offRouteReliableFixCount = 3
            )
        )
        assertEquals(GuidanceMode.ACTIVE, d.mode)
        assertFalse(d.suppressRerouting)
    }

    @Test
    fun `mount slip pauses guidance and suppresses rerouting`() {
        val d = engine.evaluate(
            GuidancePolicyInput(
                fixReliable = true,
                sensorTimingValid = true,
                mountValid = false,
                remainingApprovedHorizonS = 30.0,
                candidateManeuvers = listOf("Continue Straight"),
                networkAvailable = true
            )
        )
        assertEquals(GuidanceMode.PAUSED, d.mode)
        assertEquals(GuidanceReasonCode.MOUNT_INVALIDATED, d.reasonCode)
        assertTrue(d.suppressRerouting)
    }

    @Test fun invalidHorizonAndEmptyCuesCannotAuthorizeGuidance() {
        val input = GuidancePolicyInput(
            fixReliable = false, sensorTimingValid = true, mountValid = true,
            remainingApprovedHorizonS = Double.POSITIVE_INFINITY,
            candidateManeuvers = listOf("Turn right"), networkAvailable = false
        )
        for (invalid in listOf(input, input.copy(fixReliable = true, candidateManeuvers = listOf("  ")))) {
            val decision = engine.evaluate(invalid)
            assertEquals(GuidanceMode.PAUSED, decision.mode)
            assertTrue(decision.suppressRerouting)
            assertNull(decision.instructionToShow)
        }
    }
}
