package com.aeronavis.core.navigation.quality

enum class FixQualityState {
    WAITING,
    GOOD,
    DEGRADED,
    OUTAGE,
    RECOVERY
}

enum class QualityReasonCode {
    INITIALIZING,
    HEALTHY,
    ACCURACY_DEGRADED,
    FRESHNESS_TIMEOUT,
    SPIKE_REJECTED,
    RECOVERING,
    RENEWED_LOSS,
    RESEED_REQUIRED
}

data class QualityConfig(
    val outageTimeoutNs: Long = 3_000_000_000L, // 3.0 s provisional
    val recoveryRequiredFixes: Int = 3,
    val maxGoodAccuracyM: Double = 10.0
)

data class QualityStatus(
    val state: FixQualityState,
    val reasonCode: QualityReasonCode,
    val lastAcceptedObsTimeNs: Long?,
    val consecutiveRecoveryFixes: Int
)
