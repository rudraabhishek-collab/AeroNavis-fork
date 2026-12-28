package com.aeronavis.app.trip.assistance

enum class AssistanceMode {
    BASELINE_ONLY,
    MODEL_ASSISTED
}

enum class AssistanceReasonCode {
    APPROVED_ELIGIBLE,
    UNSUPPORTED_DEVICE,
    MISSING_ARTIFACT,
    CORRUPT_MODEL,
    MOUNT_INVALID,
    TIMING_INVALID,
    THERMAL_THROTTLED,
    LATE_OUTPUT_DISCARDED,
    NO_PROMOTED_CANDIDATE
}

data class DeviceEligibilityInput(
    val deviceSupported: Boolean,
    val manifestValid: Boolean,
    val modelFilePresent: Boolean,
    val modelIntegrityValid: Boolean,
    val mountValid: Boolean,
    val timingValid: Boolean,
    val thermalHealthy: Boolean,
    val promotedCandidateExists: Boolean
)

data class AssistanceDecision(
    val mode: AssistanceMode,
    val reasonCode: AssistanceReasonCode
)
