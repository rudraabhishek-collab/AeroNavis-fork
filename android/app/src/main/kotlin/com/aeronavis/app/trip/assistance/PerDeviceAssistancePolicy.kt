package com.aeronavis.app.trip.assistance

/**
 * Enforces per-device model enablement policy. Starts in BASELINE_ONLY and
 * drops back to baseline on any missing artifact, corrupt model, thermal, or timing failure.
 */
class PerDeviceAssistancePolicy {

    fun evaluate(input: DeviceEligibilityInput): AssistanceDecision {
        return when {
            !input.promotedCandidateExists -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.NO_PROMOTED_CANDIDATE)
            !input.deviceSupported -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.UNSUPPORTED_DEVICE)
            !input.modelFilePresent -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.MISSING_ARTIFACT)
            !input.manifestValid || !input.modelIntegrityValid -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.CORRUPT_MODEL)
            !input.mountValid -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.MOUNT_INVALID)
            !input.timingValid -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.TIMING_INVALID)
            !input.thermalHealthy -> AssistanceDecision(AssistanceMode.BASELINE_ONLY, AssistanceReasonCode.THERMAL_THROTTLED)
            else -> AssistanceDecision(AssistanceMode.MODEL_ASSISTED, AssistanceReasonCode.APPROVED_ELIGIBLE)
        }
    }

    fun acceptOutput(
        activeTripId: String,
        activeEpoch: String,
        outputTripId: String,
        outputEpoch: String
    ): Boolean = activeTripId == outputTripId && activeEpoch == outputEpoch
}
