package com.aeronavis.core.navigation.quality

/**
 * Timed GNSS quality state machine (WAITING, GOOD, DEGRADED, OUTAGE, RECOVERY).
 * Tracks monotonic age of [lastAcceptedObsTimeNs] independently of callback arrival.
 */
class GnssQualityStateMachine(
    private val config: QualityConfig = QualityConfig()
) {
    private var state = FixQualityState.WAITING
    private var reason = QualityReasonCode.INITIALIZING
    private var lastAcceptedObsTimeNs: Long? = null
    private var recoveryCount = 0
    private var lastSeenNs = -1L
    private var clockNs = -1L

    fun currentStatus(): QualityStatus = QualityStatus(
        state = state,
        reasonCode = reason,
        lastAcceptedObsTimeNs = lastAcceptedObsTimeNs,
        consecutiveRecoveryFixes = recoveryCount
    )

    /**
     * Advances the freshness timer even when no callbacks arrive.
     */
    fun tick(nowNs: Long): QualityStatus {
        if (nowNs < clockNs) return currentStatus()
        clockNs = nowNs
        val last = lastAcceptedObsTimeNs ?: return currentStatus()
        if (nowNs - last >= config.outageTimeoutNs && state != FixQualityState.OUTAGE) {
            state = FixQualityState.OUTAGE
            reason = QualityReasonCode.FRESHNESS_TIMEOUT
            recoveryCount = 0
        }
        return currentStatus()
    }

    fun onObservation(
        nowNs: Long,
        obsTimeNs: Long,
        acceptedByGate: Boolean,
        horizAccuracyM: Double
    ): QualityStatus {
        if (nowNs < clockNs) return currentStatus()
        tick(nowNs)
        if (obsTimeNs <= lastSeenNs || obsTimeNs > nowNs || nowNs - obsTimeNs >= config.outageTimeoutNs) {
            return currentStatus()
        }
        lastSeenNs = obsTimeNs
        if (!acceptedByGate || !horizAccuracyM.isFinite() || horizAccuracyM <= 0) {
            if (state == FixQualityState.RECOVERY) {
                state = FixQualityState.OUTAGE
                reason = QualityReasonCode.RENEWED_LOSS
                recoveryCount = 0
            } else if (state == FixQualityState.GOOD || state == FixQualityState.DEGRADED) {
                // A rejected fix may lower confidence, but never refresh the position clock.
                state = FixQualityState.DEGRADED
                reason = if (horizAccuracyM > config.maxGoodAccuracyM)
                    QualityReasonCode.ACCURACY_DEGRADED else QualityReasonCode.SPIKE_REJECTED
            }
            return tick(nowNs)
        }

        lastAcceptedObsTimeNs = obsTimeNs
        val isHighAccuracy = horizAccuracyM <= config.maxGoodAccuracyM

        when (state) {
            FixQualityState.WAITING, FixQualityState.GOOD -> {
                state = if (isHighAccuracy) FixQualityState.GOOD else FixQualityState.DEGRADED
                reason = if (isHighAccuracy) QualityReasonCode.HEALTHY else QualityReasonCode.ACCURACY_DEGRADED
            }
            FixQualityState.DEGRADED -> {
                state = if (isHighAccuracy) FixQualityState.GOOD else FixQualityState.DEGRADED
                reason = if (isHighAccuracy) QualityReasonCode.HEALTHY else QualityReasonCode.ACCURACY_DEGRADED
            }
            FixQualityState.OUTAGE, FixQualityState.RECOVERY -> {
                if (isHighAccuracy) {
                    recoveryCount++
                    if (recoveryCount >= config.recoveryRequiredFixes) {
                        state = FixQualityState.GOOD
                        reason = QualityReasonCode.HEALTHY
                        recoveryCount = 0
                    } else {
                        state = FixQualityState.RECOVERY
                        reason = QualityReasonCode.RECOVERING
                    }
                } else {
                    state = FixQualityState.OUTAGE
                    reason = QualityReasonCode.RENEWED_LOSS
                    recoveryCount = 0
                }
            }
        }
        return currentStatus()
    }
}
