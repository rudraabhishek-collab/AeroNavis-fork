package com.aeronavis.core.navigation.limits

import org.junit.Assert.assertEquals
import org.junit.Test

class GuidanceLimitsTest {

    private val key = GuidanceLimitKey("tier-1", "urban-tunnel")
    private val table = GuidanceLimitTable(
        configVersion = "v1.0.0",
        limitsNs = mapOf(key to 10_000_000_000L) // 10 s
    )

    @Test
    fun `checks 9_99s, 10_00s, and 10_01s boundaries`() {
        assertEquals(LimitDecision.PAUSED, table.evaluate(key, -1, false, true, true))
        assertEquals(LimitDecision.ESTIMATED_ALLOWED, table.evaluate(key, 9_990_000_000L, false, true, true))
        assertEquals(LimitDecision.PAUSED, table.evaluate(key, 10_000_000_000L, false, true, true))
        assertEquals(LimitDecision.PAUSED, table.evaluate(key, 10_010_000_000L, false, true, true))
    }

    @Test
    fun `road disagreement at 4s pauses immediately and unknown config defaults to zero`() {
        assertEquals(LimitDecision.PAUSED, table.evaluate(key, 4_000_000_000L, roadsDisagree = true, true, true))
        val unknown = GuidanceLimitKey("unknown-tier", "unknown-cond")
        assertEquals(0L, table.limitFor(unknown))
        assertEquals(LimitDecision.PAUSED, table.evaluate(unknown, 1_000_000_000L, false, true, true))
    }
}
