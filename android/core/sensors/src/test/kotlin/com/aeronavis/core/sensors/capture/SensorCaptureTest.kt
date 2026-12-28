package com.aeronavis.core.sensors.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorCaptureTest {

    @Test
    fun `batched delivery preserves distinct measurement times with single arrival time`() {
        val queue = BoundedCaptureQueue<CapturedImuSample>(capacity = 10)
        val singleArrivalNs = 2_000_000_000L

        assertTrue(queue.offer(CapturedImuSample(ImuSource.ACCEL, 1_000_000_000L, singleArrivalNs, floatArrayOf(0f, 0f, 9.81f), 3)))
        assertTrue(queue.offer(CapturedImuSample(ImuSource.ACCEL, 1_010_000_000L, singleArrivalNs, floatArrayOf(0.1f, 0f, 9.81f), 3)))

        val drained = queue.drainAll()
        assertEquals(2, drained.size)
        assertEquals(1_000_000_000L, drained[0].measurementTimeNs)
        assertEquals(1_010_000_000L, drained[1].measurementTimeNs)
        assertEquals(singleArrivalNs, drained[0].arrivalTimeNs)
        assertEquals(singleArrivalNs, drained[1].arrivalTimeNs)
    }

    @Test
    fun `queue overflow increments droppedOverflowCount`() {
        val queue = BoundedCaptureQueue<CapturedImuSample>(capacity = 2)
        val sample = CapturedImuSample(ImuSource.GYRO, 100L, 200L, floatArrayOf(0f, 0f, 0f), 3)

        assertTrue(queue.offer(sample))
        assertTrue(queue.offer(sample))
        assertFalse(queue.offer(sample))

        assertEquals(2L, queue.enqueuedCount)
        assertEquals(1L, queue.droppedOverflowCount)
    }
}
