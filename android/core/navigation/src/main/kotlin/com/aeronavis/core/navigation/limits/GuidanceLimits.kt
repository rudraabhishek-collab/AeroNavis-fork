package com.aeronavis.core.navigation.limits

data class GuidanceLimitKey(
    val deviceTier: String,
    val condition: String
)

enum class LimitDecision {
    ESTIMATED_ALLOWED,
    PAUSED
}

/**
 * Versioned local guidance limit table. Defaults to 0 ns for any unsupported
 * or invalid configuration and never overrides live ambiguity, mount, or sensor checks.
 */
class GuidanceLimitTable(
    val configVersion: String,
    private val limitsNs: Map<GuidanceLimitKey, Long>
) {
    fun limitFor(key: GuidanceLimitKey): Long = limitsNs[key]?.coerceAtLeast(0L) ?: 0L

    fun evaluate(
        key: GuidanceLimitKey,
        elapsedFromLastFixNs: Long,
        roadsDisagree: Boolean,
        mountValid: Boolean,
        sensorsValid: Boolean
    ): LimitDecision {
        if (elapsedFromLastFixNs < 0 || configVersion.isBlank() || roadsDisagree || !mountValid || !sensorsValid) {
            return LimitDecision.PAUSED
        }
        val limitNs = limitFor(key)
        if (limitNs <= 0L || elapsedFromLastFixNs >= limitNs) {
            return LimitDecision.PAUSED
        }
        return LimitDecision.ESTIMATED_ALLOWED
    }
}
