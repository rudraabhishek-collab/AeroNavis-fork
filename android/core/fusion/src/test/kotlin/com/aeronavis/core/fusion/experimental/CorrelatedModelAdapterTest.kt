package com.aeronavis.core.fusion.experimental

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrelatedModelAdapterTest {

    @Test
    fun `repeated identical windows cannot generate independent velocity corrections`() {
        val adapter = CorrelatedModelAdapter()
        val out = ModelVelocityOutput(1_000_000_000L, windowHash = 42L, deltaSpeedMps = 0.5, uncertaintyMps = 0.2, aligned = true)

        val first = adapter.evaluate(1_050_000_000L, out)
        val second = adapter.evaluate(1_100_000_000L, out)

        assertTrue(first.usedModel)
        assertFalse(second.usedModel)
        assertEquals("DUPLICATE_CORRELATED_WINDOW", second.rejectionReason)
    }

    @Test
    fun `absent model output reproduces baseline`() {
        val adapter = CorrelatedModelAdapter()
        val res = adapter.evaluate(1_000_000_000L, null)
        assertFalse(res.usedModel)
        assertTrue(res.fallbackToBaseline)
        assertEquals("MODEL_ABSENT", res.rejectionReason)
    }
}
