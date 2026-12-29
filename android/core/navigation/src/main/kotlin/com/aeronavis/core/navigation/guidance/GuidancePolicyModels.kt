package com.aeronavis.core.navigation.guidance

enum class GuidanceMode {
    ACTIVE,
    ESTIMATED,
    PAUSED
}

enum class GuidanceReasonCode {
    HEALTHY,
    COMMON_ESTIMATED_MANEUVER,
    AMBIGUOUS_FORK,
    HORIZON_EXPIRED,
    MOUNT_INVALIDATED,
    SENSOR_TIMING_INVALID,
    UNAVAILABLE_POSITION
}

data class GuidancePolicyInput(
    val fixReliable: Boolean,
    val sensorTimingValid: Boolean,
    val mountValid: Boolean,
    val remainingApprovedHorizonS: Double = 0.0,
    val candidateManeuvers: List<String>,
    val networkAvailable: Boolean,
    val offRouteReliableFixCount: Int = 0,
    val satelliteOnly: Boolean = false
)

data class GuidanceDecision(
    val mode: GuidanceMode,
    val reasonCode: GuidanceReasonCode,
    val suppressRerouting: Boolean,
    val instructionToShow: String?
)
