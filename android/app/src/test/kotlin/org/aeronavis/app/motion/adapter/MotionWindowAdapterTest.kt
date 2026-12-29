package org.aeronavis.app.motion.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionWindowAdapterTest {

    private fun sampleAt(tsNs: Long, epoch: String = "epoch-1") = VehicleImuSample(
        measurementTimeNs = tsNs,
        bootEpoch = epoch,
        accelMps2 = floatArrayOf(1.2f, 0.0f, 9.80665f),
        gyroRads = floatArrayOf(0.0f, 0.0f, 0.02f)
    )

    @Test
    fun `matches python golden input and decoded int8 output`() {
        val adapter = MotionWindowAdapter()
        for (i in 0 until 200) {
            adapter.ingestSample(sampleAt(1_000_000_000L + i * 10_000_000L), yawResolved = true, mountStable = true)
        }
        val inQuant = QuantizationSpec(scale = 0.1, zeroPoint = 0)
        val built = adapter.buildWindow(inQuant)
        assertTrue(built is WindowBuildResult.ReadyInt8)
        val int8Win = built as WindowBuildResult.ReadyInt8
        assertEquals(1200, int8Win.flatValues.size)
        // Matches golden_vectors.json: [12, 0, 98, 0, 0, 0]
        assertEquals(listOf<Byte>(12, 0, 98, 0, 0, 0), int8Win.flatValues.take(6))

        val outQuant = QuantizationSpec(scale = 0.05, zeroPoint = 0)
        val routed = adapter.decodeAndRouteInt8Output(
            schemaVersion = "1.0.0",
            preprocessingVersion = "1.0.0",
            windowEndTimeNs = int8Win.windowEndTimeNs,
            currentTimeNs = int8Win.windowEndTimeNs + 15_000_000L,
            rawOutput = byteArrayOf(48, 7),
            quantization = outQuant
        )
        assertTrue(routed is AdapterOutputResult.Accepted)
        val obs = (routed as AdapterOutputResult.Accepted).observation
        assertEquals(2.4, obs.deltaVForwardMps, 1e-6)
        assertEquals(0.35, obs.sigmaMps, 1e-6)
    }

    @Test
    fun `gap at sample 199 invalidates and clears window`() {
        val adapter = MotionWindowAdapter()
        for (i in 0 until 199) {
            adapter.ingestSample(sampleAt(1_000_000_000L + i * 10_000_000L), yawResolved = true, mountStable = true)
        }
        // Sample 199 arrives 40 ms late (> 25 ms maxRawGapNs)
        val err = adapter.ingestSample(
            sampleAt(1_000_000_000L + 198 * 10_000_000L + 40_000_000L),
            yawResolved = true,
            mountStable = true
        )
        assertEquals("TIMESTAMP_GAP", err)
        assertEquals(0, adapter.pendingSize())
        assertTrue(adapter.buildWindow() is WindowBuildResult.Invalid)
    }

    @Test
    fun `late output beyond 150ms is dropped`() {
        val adapter = MotionWindowAdapter()
        val res = adapter.decodeAndRouteFloatOutput(
            schemaVersion = "1.0.0",
            preprocessingVersion = "1.0.0",
            windowEndTimeNs = 3_000_000_000L,
            currentTimeNs = 3_200_000_000L, // 200 ms > 150 ms
            deltaVForwardMps = 2.4,
            sigmaMps = 0.35
        )
        assertTrue(res is AdapterOutputResult.Dropped)
        assertEquals("STALE_OUTPUT", (res as AdapterOutputResult.Dropped).reason)
    }

    @Test fun rejectsSlowGridAndFuturePrediction() {
        val adapter = MotionWindowAdapter()
        repeat(200) { adapter.ingestSample(sampleAt(it*20_000_000L),true,true) }
        assertTrue(adapter.buildWindow() is WindowBuildResult.Invalid)
        assertTrue(adapter.decodeAndRouteFloatOutput("1.0.0","1.0.0",2,1,0.0,1.0) is AdapterOutputResult.Dropped)
    }
}
