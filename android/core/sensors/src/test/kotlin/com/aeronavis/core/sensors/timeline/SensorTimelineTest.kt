package com.aeronavis.core.sensors.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorTimelineTest {

    @Test
    fun `orders 10, 30, 20 ms events and preserves simultaneous second sensor`() {
        val timeline = SensorTimeline(maxLatenessNs = 50_000_000L, maxGapNs = 100_000_000L)
        val epoch = "epoch-1"

        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, epoch, 10_000_000L))
        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, epoch, 30_000_000L))
        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, epoch, 20_000_000L))
        // Simultaneous GYRO at 20 ms must survive
        timeline.ingest(TimelineOutput.Sample(TimelineSource.GYRO, epoch, 20_000_000L))
        // Duplicate ACCEL at 20 ms must be counted & dropped
        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, epoch, 20_000_000L))

        val emitted = timeline.flushAll().filterIsInstance<TimelineOutput.Sample>()
        assertEquals(4, emitted.size)
        assertEquals(listOf(10_000_000L, 20_000_000L, 20_000_000L, 30_000_000L), emitted.map { it.measurementTimeNs })
        assertEquals(TimelineSource.ACCEL, emitted[1].source)
        assertEquals(TimelineSource.GYRO, emitted[2].source)
        assertEquals(1L, timeline.counters.duplicateCount)
    }

    @Test
    fun `epoch change clears history and emits EpochResetMarker`() {
        val timeline = SensorTimeline()
        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, "epoch-1", 10_000_000L))
        val out = timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, "epoch-2", 5_000_000L))

        assertTrue(out.any { it is TimelineOutput.EpochResetMarker && it.previousEpoch == "epoch-1" && it.newEpoch == "epoch-2" })
        assertEquals(1L, timeline.counters.epochResetCount)
    }

    @Test
    fun `gap larger than maxGapNs emits GapMarker without fabricating samples`() {
        val timeline = SensorTimeline(maxLatenessNs = 20_000_000L, maxGapNs = 50_000_000L)
        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, "epoch-1", 10_000_000L))
        timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL, "epoch-1", 100_000_000L))

        val out = timeline.flushAll()
        assertTrue(out.any { it is TimelineOutput.GapMarker && it.gapNs == 90_000_000L })
        assertEquals(1L, timeline.counters.gapCount)
    }

    @Test fun fullQueueDrainsOnNewWatermark() {
        val timeline = SensorTimeline(maxLatenessNs = 2, maxBufferSize = 2)
        for (t in 0L..100L) timeline.ingest(TimelineOutput.Sample(TimelineSource.ACCEL,"boot",t))
        timeline.flushAll()
        assertEquals(101L, timeline.counters.emittedCount)
    }
}
