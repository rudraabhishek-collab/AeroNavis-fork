package com.aeronavis.app.trip.assistance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerDeviceAssistancePolicyTest {

    private val policy = PerDeviceAssistancePolicy()

    private fun healthyInput() = DeviceEligibilityInput(
        deviceSupported = true,
        manifestValid = true,
        modelFilePresent = true,
        modelIntegrityValid = true,
        mountValid = true,
        timingValid = true,
        thermalHealthy = true,
        promotedCandidateExists = true
    )

    @Test
    fun `unsupported tier without a model stays on baseline`() {
        val input = healthyInput().copy(deviceSupported = false, modelFilePresent = false)
        for (promoted in listOf(false, true)) {
            val result = policy.evaluate(input.copy(promotedCandidateExists = promoted))
            assertEquals(AssistanceMode.BASELINE_ONLY, result.mode)
            assertEquals(if (promoted) AssistanceReasonCode.UNSUPPORTED_DEVICE
                else AssistanceReasonCode.NO_PROMOTED_CANDIDATE, result.reasonCode)
        }
    }

    @Test
    fun `unsupported device, missing file, and corrupt model fall back to baseline`() {
        assertEquals(AssistanceReasonCode.UNSUPPORTED_DEVICE, policy.evaluate(healthyInput().copy(deviceSupported = false)).reasonCode)
        assertEquals(AssistanceReasonCode.MISSING_ARTIFACT, policy.evaluate(healthyInput().copy(modelFilePresent = false)).reasonCode)
        assertEquals(AssistanceReasonCode.CORRUPT_MODEL, policy.evaluate(healthyInput().copy(modelIntegrityValid = false)).reasonCode)
    }

    @Test
    fun `qualifying device enables model assisted mode and rejects stale trip or epoch`() {
        val decision = policy.evaluate(healthyInput())
        assertEquals(AssistanceMode.MODEL_ASSISTED, decision.mode)
        assertTrue(policy.acceptOutput("trip-1", "epoch-1", "trip-1", "epoch-1"))
        assertFalse(policy.acceptOutput("trip-1", "epoch-1", "trip-0", "epoch-1"))
        assertFalse(policy.acceptOutput("trip-1", "epoch-1", "trip-1", "epoch-0"))
    }
}
