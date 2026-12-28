package com.aeronavis.core.sensors.health

import java.util.ArrayDeque

/**
 * Lightweight rolling cadence estimator operating strictly on measurement timestamps.
 * Never retains raw accelerometer or gyroscope values.
 */
class CadenceTracker(
    private val windowNs: Long = 1_000_000_000L,
    private val maxTimestamps: Int = 512
) {
    private val timestamps = ArrayDeque<Long>(maxTimestamps)

    @Synchronized
    fun record(measurementTimeNs: Long) {
        if (timestamps.isNotEmpty() && measurementTimeNs < timestamps.peekLast()!!) {
            // Clock reset / non-monotonic jump: clear stale window rather than inventing rate.
            timestamps.clear()
        }
        if (timestamps.size >= maxTimestamps) {
            timestamps.removeFirst()
        }
        timestamps.addLast(measurementTimeNs)
        prune(measurementTimeNs)
    }

    @Synchronized
    fun lastTimestampNs(): Long? = timestamps.peekLast()

    @Synchronized
    fun rateHz(nowMeasurementNs: Long): Double? {
        prune(nowMeasurementNs)
        if (timestamps.size < 2) return null
        val spanNs = timestamps.peekLast()!! - timestamps.peekFirst()!!
        if (spanNs <= 0L) return null
        return ((timestamps.size - 1).toDouble() * 1_000_000_000.0) / spanNs.toDouble()
    }

    @Synchronized
    fun clear() {
        timestamps.clear()
    }

    private fun prune(nowMeasurementNs: Long) {
        val cutoff = nowMeasurementNs - windowNs
        while (timestamps.isNotEmpty() && timestamps.peekFirst()!! < cutoff) {
            timestamps.removeFirst()
        }
    }
}

/**
 * Observes thermal state, sensor delivery age/cadence, and queue losses.
 * Publishes separate flags for degraded rendering and invalid tracking,
 * enforces sustained cooling hysteresis, and requires fresh health & alignment
 * checks before restoring normal tracking.
 */
class SensorHealthMonitor(
    private val policy: SensorHealthPolicy = SensorHealthPolicy()
) {
    private var prevCaptureDropped = 0L
    private var prevTimelineOverflow = 0L
    private var prevTimelineGaps = 0L

    // Effective thermal level held up during cooling hysteresis to prevent oscillation.
    private var effectiveThermal: ThermalLevel = ThermalLevel.NONE
    private var coolingSinceNs: Long? = null

    private var trackingValidity: TrackingValidity = TrackingValidity.VALID
    private var healthySinceNs: Long? = null
    private var freshSamplesBaseline: Int = 0
    private var lastEmittedSignature: String? = null

    private val listeners = ArrayList<(HealthEvent) -> Unit>()
    private val logBuffer = ArrayDeque<String>(policy.maxLogEntries)

    var lastEvent: HealthEvent? = null
        private set

    @Synchronized
    fun addListener(listener: (HealthEvent) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (HealthEvent) -> Unit) {
        listeners.remove(listener)
    }

    @Synchronized
    fun transitionLog(): List<String> = logBuffer.toList()

    @Synchronized
    fun evaluate(snapshot: HealthInputSnapshot): HealthEvent {
        val nowNs = snapshot.nowMeasurementNs
        val reasons = LinkedHashSet<HealthReason>()

        // 1. Compute counter deltas (handle counter reset gracefully without negative deltas)
        val capDropDelta = (snapshot.captureDroppedOverflowCount - prevCaptureDropped).coerceAtLeast(0L)
        val tlDropDelta = (snapshot.timelineOverflowCount - prevTimelineOverflow).coerceAtLeast(0L)
        val tlGapDelta = (snapshot.timelineGapCount - prevTimelineGaps).coerceAtLeast(0L)
        prevCaptureDropped = snapshot.captureDroppedOverflowCount
        prevTimelineOverflow = snapshot.timelineOverflowCount
        prevTimelineGaps = snapshot.timelineGapCount

        // 2. Thermal state with sustained cooling hysteresis
        if (snapshot.thermalLevel == ThermalLevel.UNAVAILABLE) {
            reasons.add(HealthReason.THERMAL_UNAVAILABLE)
        }
        val activeThermal = updateThermalWithHysteresis(snapshot.thermalLevel, nowNs, reasons)
        val targetRenderFps = when {
            activeThermal.severity >= ThermalLevel.SEVERE.severity -> policy.severeThermalRenderFps
            activeThermal == ThermalLevel.MODERATE -> policy.moderateThermalRenderFps
            else -> policy.normalRenderFps
        }
        val renderingDegraded = activeThermal.severity >= ThermalLevel.MODERATE.severity
        if (activeThermal == ThermalLevel.MODERATE) reasons.add(HealthReason.THERMAL_MODERATE)
        if (activeThermal.severity >= ThermalLevel.SEVERE.severity) reasons.add(HealthReason.THERMAL_SEVERE_OR_HIGHER)
        if (activeThermal.severity >= ThermalLevel.CRITICAL.severity) reasons.add(HealthReason.THERMAL_CRITICAL_OR_SHUTDOWN)

        // 3. Sensor delivery age & cadence checks (using measurement time)
        val accelAgeNs = snapshot.lastAccelTimeNs?.let { nowNs - it }
        val gyroAgeNs = snapshot.lastGyroTimeNs?.let { nowNs - it }

        val accelStalled = accelAgeNs == null || accelAgeNs < 0L || accelAgeNs > policy.stallThresholdNs
        val gyroStalled = gyroAgeNs == null || gyroAgeNs < 0L || gyroAgeNs > policy.stallThresholdNs
        if (accelStalled) reasons.add(HealthReason.ACCEL_STALLED)
        if (gyroStalled) reasons.add(HealthReason.GYRO_STALLED)

        val accelRateBad = snapshot.accelRateHz != null &&
            (!snapshot.accelRateHz.isFinite() || snapshot.accelRateHz < policy.minHealthyRateHz || snapshot.accelRateHz > policy.maxRateHz)
        val gyroRateBad = snapshot.gyroRateHz != null &&
            (!snapshot.gyroRateHz.isFinite() || snapshot.gyroRateHz < policy.minHealthyRateHz || snapshot.gyroRateHz > policy.maxRateHz)
        if (accelRateBad) reasons.add(HealthReason.ACCEL_CADENCE_DEGRADED)
        if (gyroRateBad) reasons.add(HealthReason.GYRO_CADENCE_DEGRADED)

        val hasOverflow = capDropDelta > 0L || tlDropDelta > 0L
        if (capDropDelta > 0L) reasons.add(HealthReason.QUEUE_OVERFLOW)
        if (tlDropDelta > 0L) reasons.add(HealthReason.TIMELINE_OVERFLOW)
        if (tlGapDelta > 0L) reasons.add(HealthReason.TIMELINE_GAP)

        // 4. Tracking validity state machine (independent from rendering throttle at SEVERE)
        val immediateFailure = when {
            activeThermal.severity >= ThermalLevel.CRITICAL.severity -> TrackingValidity.INVALID_THERMAL
            hasOverflow -> TrackingValidity.INVALID_OVERFLOW
            accelStalled || gyroStalled || accelRateBad || gyroRateBad || tlGapDelta > 0L -> TrackingValidity.INVALID_STALLED
            else -> null
        }

        if (immediateFailure != null) {
            trackingValidity = immediateFailure
            healthySinceNs = null
            freshSamplesBaseline = snapshot.freshSamplesObserved
        } else if (trackingValidity != TrackingValidity.VALID) {
            val start = healthySinceNs ?: nowNs.also { healthySinceNs = it }
            val sustainedOk = (nowNs - start) >= policy.recoverySustainNs
            val freshCount = snapshot.freshSamplesObserved - freshSamplesBaseline
            val freshOk = freshCount >= policy.requiredFreshSamples || policy.requiredFreshSamples == 0
            val alignedOk = snapshot.alignmentValid

            if (sustainedOk && freshOk && alignedOk) {
                trackingValidity = TrackingValidity.VALID
                healthySinceNs = null
            } else {
                trackingValidity = TrackingValidity.RECOVERING
                if (!sustainedOk || !freshOk) reasons.add(HealthReason.AWAITING_FRESH_HEALTH_CHECKS)
                if (!alignedOk) reasons.add(HealthReason.AWAITING_ALIGNMENT)
            }
        }

        val trackingInvalid = trackingValidity != TrackingValidity.VALID
        val optionalInferenceSuspended =
            activeThermal.severity >= ThermalLevel.SEVERE.severity || trackingInvalid

        val event = HealthEvent(
            timestampNs = nowNs,
            thermalLevel = snapshot.thermalLevel,
            targetRenderFps = targetRenderFps,
            renderingDegraded = renderingDegraded,
            optionalInferenceSuspended = optionalInferenceSuspended,
            trackingValidity = trackingValidity,
            trackingInvalid = trackingInvalid,
            accelAgeNs = accelAgeNs,
            gyroAgeNs = gyroAgeNs,
            accelRateHz = snapshot.accelRateHz,
            gyroRateHz = snapshot.gyroRateHz,
            captureOverflowDelta = capDropDelta,
            timelineOverflowDelta = tlDropDelta,
            timelineGapDelta = tlGapDelta,
            reasons = reasons
        )

        lastEvent = event
        val signature = "${event.thermalLevel}|${event.targetRenderFps}|${event.renderingDegraded}|" +
            "${event.optionalInferenceSuspended}|${event.trackingValidity}|${event.reasons.sortedBy { it.name }}"
        if (signature != lastEmittedSignature) {
            lastEmittedSignature = signature
            if (logBuffer.size >= policy.maxLogEntries) {
                logBuffer.removeFirst()
            }
            logBuffer.addLast(event.toRedactedLogLine())
            listeners.toList().forEach { it(event) }
        }
        return event
    }

    private fun updateThermalWithHysteresis(
        reported: ThermalLevel,
        nowNs: Long,
        reasons: MutableSet<HealthReason>
    ): ThermalLevel {
        if (reported == ThermalLevel.UNAVAILABLE) {
            // Do not silently claim cool when thermal service is unavailable; keep last elevated level if any.
            coolingSinceNs = null
            return if (effectiveThermal.severity > ThermalLevel.NONE.severity) effectiveThermal else ThermalLevel.NONE
        }
        if (reported.severity >= effectiveThermal.severity) {
            effectiveThermal = reported
            coolingSinceNs = null
            return effectiveThermal
        }
        // Cooling transition requires sustained time below effectiveThermal to avoid oscillation.
        val started = coolingSinceNs ?: nowNs.also { coolingSinceNs = it }
        if (nowNs - started >= policy.coolingSustainNs) {
            effectiveThermal = reported
            coolingSinceNs = null
        } else {
            reasons.add(HealthReason.COOLING_HYSTERESIS)
        }
        return effectiveThermal
    }
}
