package com.aeronavis.core.sensors.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorHealthMonitorTest {
    private val s = 1_000_000_000L
    private val ms = 1_000_000L

    private fun healthy(
        tNs: Long,
        thermal: ThermalLevel = ThermalLevel.NONE,
        lastAccelNs: Long = tNs - 10 * ms,
        lastGyroNs: Long = tNs - 10 * ms,
        accelRateHz: Double? = 100.0,
        gyroRateHz: Double? = 100.0,
        capDropped: Long = 0L,
        tlOverflow: Long = 0L,
        tlGaps: Long = 0L,
        alignmentValid: Boolean = true,
        freshSamples: Int = 0
    ) = HealthInputSnapshot(
        nowMeasurementNs = tNs,
        thermalLevel = thermal,
        lastAccelTimeNs = lastAccelNs,
        lastGyroTimeNs = lastGyroNs,
        accelRateHz = accelRateHz,
        gyroRateHz = gyroRateHz,
        captureDroppedOverflowCount = capDropped,
        timelineOverflowCount = tlOverflow,
        timelineGapCount = tlGaps,
        alignmentValid = alignmentValid,
        freshSamplesObserved = freshSamples
    )

    @Test
    fun severeHeatThrottlesRenderingFirstThenStalledGyroPausesTrackingAndBriefCoolingDoesNotOscillate() {
        val monitor = SensorHealthMonitor()
        val emitted = mutableListOf<HealthEvent>()
        monitor.addListener { emitted.add(it) }

        // 1. Healthy baseline
        val e0 = monitor.evaluate(healthy(10 * s))
        assertEquals(60, e0.targetRenderFps)
        assertFalse(e0.renderingDegraded)
        assertFalse(e0.optionalInferenceSuspended)
        assertFalse(e0.trackingInvalid)
        assertEquals(TrackingValidity.VALID, e0.trackingValidity)

        // 2. Severe heat with healthy IMU timing: rendering drops to 15 FPS, optional ML suspended, tracking still VALID
        val e1 = monitor.evaluate(healthy(11 * s, thermal = ThermalLevel.SEVERE))
        assertEquals(15, e1.targetRenderFps)
        assertTrue(e1.renderingDegraded)
        assertTrue(e1.optionalInferenceSuspended)
        assertFalse(e1.trackingInvalid)
        assertEquals(TrackingValidity.VALID, e1.trackingValidity)
        assertTrue(HealthReason.THERMAL_SEVERE_OR_HIGHER in e1.reasons)

        // 3. Stalled gyro (150 ms old > 100 ms threshold): tracking invalidates independently
        val e2 = monitor.evaluate(healthy(12 * s, thermal = ThermalLevel.SEVERE, lastGyroNs = 12 * s - 150 * ms))
        assertEquals(15, e2.targetRenderFps)
        assertTrue(e2.renderingDegraded)
        assertTrue(e2.optionalInferenceSuspended)
        assertTrue(e2.trackingInvalid)
        assertEquals(TrackingValidity.INVALID_STALLED, e2.trackingValidity)
        assertTrue(HealthReason.GYRO_STALLED in e2.reasons)

        // 4. Brief cooling pulse (1 s < 5 s hysteresis) must NOT oscillate back to 60 FPS
        val e3 = monitor.evaluate(healthy(13 * s, thermal = ThermalLevel.NONE, freshSamples = 20))
        assertEquals(15, e3.targetRenderFps)
        assertTrue(e3.renderingDegraded)
        assertTrue(e3.optionalInferenceSuspended)
        assertTrue(HealthReason.COOLING_HYSTERESIS in e3.reasons)
        assertEquals(TrackingValidity.RECOVERING, e3.trackingValidity)

        // 5. Heat spikes back to SEVERE during cooling window -> hysteresis resets
        val e4 = monitor.evaluate(healthy(14 * s, thermal = ThermalLevel.SEVERE, freshSamples = 40))
        assertEquals(15, e4.targetRenderFps)
        assertTrue(e4.renderingDegraded)
        assertFalse(HealthReason.COOLING_HYSTERESIS in e4.reasons)

        // 6. Sustained cooling (5+ s) AND sustained healthy timing (2+ s) AND fresh samples restore normal mode
        monitor.evaluate(healthy(15 * s, thermal = ThermalLevel.LIGHT, freshSamples = 50))
        val midCool = monitor.evaluate(healthy(18 * s, thermal = ThermalLevel.LIGHT, freshSamples = 100))
        assertEquals(15, midCool.targetRenderFps)
        assertTrue(midCool.renderingDegraded)
        assertTrue(HealthReason.COOLING_HYSTERESIS in midCool.reasons)

        val restored = monitor.evaluate(healthy(20 * s, thermal = ThermalLevel.LIGHT, freshSamples = 150))
        assertEquals(60, restored.targetRenderFps)
        assertFalse(restored.renderingDegraded)
        assertFalse(restored.optionalInferenceSuspended)
        assertFalse(restored.trackingInvalid)
        assertEquals(TrackingValidity.VALID, restored.trackingValidity)

        // Listener received deduplicated transitions and redacted log contains zero raw values
        assertTrue(emitted.size >= 5)
        val log = monitor.transitionLog()
        assertEquals(emitted.size, log.size)
        assertTrue(log.all { it.contains("thermal=") && it.contains("tracking=") && !it.contains("accel_x") })
    }

    @Test
    fun heatEscalationLadderReachesCriticalAndPausesTracking() {
        val monitor = SensorHealthMonitor()

        val mod = monitor.evaluate(healthy(1 * s, thermal = ThermalLevel.MODERATE))
        assertEquals(30, mod.targetRenderFps)
        assertTrue(mod.renderingDegraded)
        assertFalse(mod.optionalInferenceSuspended)
        assertFalse(mod.trackingInvalid)

        val sev = monitor.evaluate(healthy(2 * s, thermal = ThermalLevel.SEVERE))
        assertEquals(15, sev.targetRenderFps)
        assertTrue(sev.optionalInferenceSuspended)
        assertFalse(sev.trackingInvalid)

        val crit = monitor.evaluate(healthy(3 * s, thermal = ThermalLevel.CRITICAL))
        assertEquals(15, crit.targetRenderFps)
        assertTrue(crit.optionalInferenceSuspended)
        assertTrue(crit.trackingInvalid)
        assertEquals(TrackingValidity.INVALID_THERMAL, crit.trackingValidity)
        assertTrue(HealthReason.THERMAL_CRITICAL_OR_SHUTDOWN in crit.reasons)
    }

    @Test
    fun captureAndTimelineOverflowInvalidateTrackingAndRequireFreshChecksAndAlignment() {
        val monitor = SensorHealthMonitor()
        assertEquals(TrackingValidity.VALID, monitor.evaluate(healthy(1 * s)).trackingValidity)

        // Capture queue overflow delta = 3
        val capFail = monitor.evaluate(healthy(2 * s, capDropped = 3L, freshSamples = 10))
        assertEquals(TrackingValidity.INVALID_OVERFLOW, capFail.trackingValidity)
        assertEquals(3L, capFail.captureOverflowDelta)
        assertTrue(HealthReason.QUEUE_OVERFLOW in capFail.reasons)

        // Healthy again, but alignment is NOT valid -> must stay RECOVERING
        monitor.evaluate(healthy(3 * s, capDropped = 3L, alignmentValid = false, freshSamples = 25))
        val unaligned = monitor.evaluate(healthy(6 * s, capDropped = 3L, alignmentValid = false, freshSamples = 100))
        assertEquals(TrackingValidity.RECOVERING, unaligned.trackingValidity)
        assertTrue(HealthReason.AWAITING_ALIGNMENT in unaligned.reasons)

        // Alignment restored with sustained healthy timing and fresh samples -> VALID
        val recovered = monitor.evaluate(healthy(7 * s, capDropped = 3L, alignmentValid = true, freshSamples = 120))
        assertEquals(TrackingValidity.VALID, recovered.trackingValidity)

        // Timeline overflow delta = 1 also invalidates tracking
        val tlFail = monitor.evaluate(healthy(8 * s, capDropped = 3L, tlOverflow = 1L, freshSamples = 130))
        assertEquals(TrackingValidity.INVALID_OVERFLOW, tlFail.trackingValidity)
        assertEquals(1L, tlFail.timelineOverflowDelta)
        assertTrue(HealthReason.TIMELINE_OVERFLOW in tlFail.reasons)
    }

    @Test
    fun degradedCadenceAndUnavailableThermalAreReportedExplicitly() {
        val monitor = SensorHealthMonitor()
        val e = monitor.evaluate(
            healthy(
                tNs = 1 * s,
                thermal = ThermalLevel.UNAVAILABLE,
                accelRateHz = 25.0, // below 50 Hz floor
                gyroRateHz = 100.0
            )
        )
        assertTrue(HealthReason.THERMAL_UNAVAILABLE in e.reasons)
        assertTrue(HealthReason.ACCEL_CADENCE_DEGRADED in e.reasons)
        assertEquals(TrackingValidity.INVALID_STALLED, e.trackingValidity)
        assertTrue(e.trackingInvalid)
    }

    @Test
    fun cadenceTrackerComputesActualMeasurementRateAndClearsOnClockReset() {
        val tracker = CadenceTracker(windowNs = 1 * s)
        assertNull(tracker.rateHz(1 * s))

        // 100 Hz samples (every 10 ms) for 500 ms -> 51 samples
        for (i in 0..50) {
            tracker.record(1 * s + i * 10 * ms)
        }
        val rate = tracker.rateHz(1 * s + 500 * ms)
        assertNotNull(rate)
        assertEquals(100.0, rate!!, 0.5)

        // Non-monotonic jump clears stale window safely
        tracker.record(100 * ms)
        assertEquals(100 * ms, tracker.lastTimestampNs())
        assertNull(tracker.rateHz(100 * ms))
    }

    @Test
    fun duplicateSteadyEventsDoNotSpamListenersOrLog() {
        val monitor = SensorHealthMonitor()
        var callbacks = 0
        monitor.addListener { callbacks++ }

        repeat(5) { i ->
            monitor.evaluate(healthy((i + 1) * s))
        }
        assertEquals(1, callbacks)
        assertEquals(1, monitor.transitionLog().size)
    }
}
