package com.aeronavis.core.navigation.limits

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseLimitsTest {
    // This review covers only the zero-horizon decision. Requalify any new table.
    @Test fun heldScenariosPauseEvenWithHealthySensors() {
        val config = File(System.getProperty("eligibility")).reader().use {
            JsonParser.parseReader(it).asJsonObject
        }
        val version = config["schema_version"].asString
        assertEquals("1.0.0", version)
        assertEquals("HOLD", config["overall_decision"].asString)
        val limits = mutableMapOf<GuidanceLimitKey, Long>()
        for (entry in config["tiers"].asJsonArray) {
            val tier = entry.asJsonObject
            assertEquals("HOLD_INSUFFICIENT_EVIDENCE", tier["status"].asString)
            val seconds = tier["max_qualified_horizon_s"].asBigDecimal.longValueExact()
            assertEquals(0L, seconds)
            for (condition in tier["conditions"].asJsonArray) {
                val key = GuidanceLimitKey(tier["device_tier"].asString, condition.asString)
                assertNull(limits.put(key, seconds * 1_000_000_000L))
            }
        }
        val tiers = listOf("api29_entry_tier", "mid_tier_android", "flagship_android")
        val scenarios = listOf("open_sky", "urban_tunnel", "urban_fork")
        assertEquals(tiers.flatMap { tier -> scenarios.map { GuidanceLimitKey(tier, it) } }.toSet(), limits.keys)
        val table = GuidanceLimitTable(version, limits)
        for (key in limits.keys + GuidanceLimitKey("unsupported", "urban_fork")) {
            assertEquals(key.toString(), LimitDecision.PAUSED, table.evaluate(key, 0L, false, true, true))
            assertEquals(key.toString(), LimitDecision.PAUSED, table.evaluate(key, 4_000_000_000L, true, true, true))
        }
    }
}
