package com.aeronavis.core.navigation.guidance

/**
 * Decides whether to show ACTIVE, ESTIMATED, or PAUSED guidance and when to
 * suppress automatic rerouting. Network loss alone never pauses a healthy trip.
 */
class GuidancePolicyEngine(
    private val minRerouteReliableFixes: Int = 3
) {
    fun permitsReroute(fixReliable: Boolean, offRouteReliableFixCount: Int) =
        fixReliable && offRouteReliableFixCount >= minRerouteReliableFixes

    fun evaluate(input: GuidancePolicyInput): GuidanceDecision {
        val suppressReroute = !permitsReroute(input.fixReliable, input.offRouteReliableFixCount)

        if (!input.satelliteOnly && !input.sensorTimingValid) {
            return GuidanceDecision(GuidanceMode.PAUSED, GuidanceReasonCode.SENSOR_TIMING_INVALID, true, null)
        }
        if (!input.satelliteOnly && !input.mountValid) {
            return GuidanceDecision(GuidanceMode.PAUSED, GuidanceReasonCode.MOUNT_INVALIDATED, true, null)
        }

        val distinctManeuvers = input.candidateManeuvers.distinct()
        if (distinctManeuvers.size > 1) {
            return GuidanceDecision(GuidanceMode.PAUSED, GuidanceReasonCode.AMBIGUOUS_FORK, true, null)
        }

        val commonInstruction = distinctManeuvers.firstOrNull()?.takeIf { it.isNotBlank() }
        if (input.fixReliable && commonInstruction != null) {
            return GuidanceDecision(GuidanceMode.ACTIVE, GuidanceReasonCode.HEALTHY, suppressReroute, commonInstruction)
        }

        if (!input.satelliteOnly && input.remainingApprovedHorizonS.isFinite() &&
            input.remainingApprovedHorizonS > 0.0 && commonInstruction != null
        ) {
            return GuidanceDecision(GuidanceMode.ESTIMATED, GuidanceReasonCode.COMMON_ESTIMATED_MANEUVER, true, commonInstruction)
        }

        val reason = if (commonInstruction == null) GuidanceReasonCode.UNAVAILABLE_POSITION else GuidanceReasonCode.HORIZON_EXPIRED
        return GuidanceDecision(GuidanceMode.PAUSED, reason, true, null)
    }
}
