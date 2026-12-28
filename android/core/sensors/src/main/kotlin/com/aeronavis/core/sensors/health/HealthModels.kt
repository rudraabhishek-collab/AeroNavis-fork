package com.aeronavis.core.sensors.health

/** Mirrors Android PowerManager thermal status with an explicit UNAVAILABLE state. */
enum class ThermalLevel(val severity: Int) {
    UNAVAILABLE(-1),
    NONE(0),
    LIGHT(1),
    MODERATE(2),
    SEVERE(3),
    CRITICAL(4),
    EMERGENCY(5),
    SHUTDOWN(6)
}

enum class TrackingValidity {
    VALID,
    INVALID_STALLED,
    INVALID_OVERFLOW,
    INVALID_THERMAL,
    RECOVERING
}

enum class HealthReason {
    THERMAL_UNAVAILABLE,
    THERMAL_MODERATE,
    THERMAL_SEVERE_OR_HIGHER,
    THERMAL_CRITICAL_OR_SHUTDOWN,
    ACCEL_STALLED,
    GYRO_STALLED,
    ACCEL_CADENCE_DEGRADED,
    GYRO_CADENCE_DEGRADED,
    QUEUE_OVERFLOW,
    TIMELINE_OVERFLOW,
    TIMELINE_GAP,
    COOLING_HYSTERESIS,
    AWAITING_FRESH_HEALTH_CHECKS,
    AWAITING_ALIGNMENT
}

data class SensorHealthPolicy(
    val normalRenderFps: Int = 60,
    val moderateThermalRenderFps: Int = 30,
    val severeThermalRenderFps: Int = 15,
    val stallThresholdNs: Long = 100_000_000L,      // 100 ms
    val minHealthyRateHz: Double = 50.0,
    val maxRateHz: Double = 250.0,
    val coolingSustainNs: Long = 5_000_000_000L,    // 5 s anti-oscillation hysteresis
    val recoverySustainNs: Long = 2_000_000_000L,   // 2 s sustained healthy timing
    val requiredFreshSamples: Int = 10,
    val maxLogEntries: Int = 200
) {
    init {
        require(normalRenderFps > 0)
        require(moderateThermalRenderFps in 1..normalRenderFps)
        require(severeThermalRenderFps in 1..moderateThermalRenderFps)
        require(stallThresholdNs > 0L)
        require(minHealthyRateHz > 0.0 && maxRateHz > minHealthyRateHz)
        require(coolingSustainNs >= 0L && recoverySustainNs >= 0L)
        require(requiredFreshSamples >= 0)
        require(maxLogEntries > 0)
    }
}

/**
 * Snapshot passed to [SensorHealthMonitor.evaluate]. Contains only timing, cadence,
 * thermal level, and cumulative loss counters — never raw IMU samples or coordinates.
 */
data class HealthInputSnapshot(
    val nowMeasurementNs: Long,
    val thermalLevel: ThermalLevel,
    val lastAccelTimeNs: Long?,
    val lastGyroTimeNs: Long?,
    val accelRateHz: Double?,
    val gyroRateHz: Double?,
    val captureDroppedOverflowCount: Long = 0L,
    val timelineOverflowCount: Long = 0L,
    val timelineGapCount: Long = 0L,
    val alignmentValid: Boolean = true,
    val freshSamplesObserved: Int = 0
)

/**
 * Typed event coordinating renderer throttling, optional inference suspension,
 * and estimator tracking validity without leaking raw sensor data.
 */
data class HealthEvent(
    val timestampNs: Long,
    val thermalLevel: ThermalLevel,
    val targetRenderFps: Int,
    val renderingDegraded: Boolean,
    val optionalInferenceSuspended: Boolean,
    val trackingValidity: TrackingValidity,
    val trackingInvalid: Boolean,
    val accelAgeNs: Long?,
    val gyroAgeNs: Long?,
    val accelRateHz: Double?,
    val gyroRateHz: Double?,
    val captureOverflowDelta: Long,
    val timelineOverflowDelta: Long,
    val timelineGapDelta: Long,
    val reasons: Set<HealthReason>
) {
    /** Redacted diagnostic line containing status flags, counters, and reasons only. */
    fun toRedactedLogLine(): String {
        val reasonList = if (reasons.isEmpty()) "NONE" else reasons.sortedBy { it.name }.joinToString(",")
        return "t_ns=$timestampNs thermal=$thermalLevel fps=$targetRenderFps " +
            "render_degraded=$renderingDegraded ml_suspended=$optionalInferenceSuspended " +
            "tracking=$trackingValidity invalid=$trackingInvalid " +
            "cap_drop_d=$captureOverflowDelta tl_drop_d=$timelineOverflowDelta tl_gap_d=$timelineGapDelta " +
            "reasons=[$reasonList]"
    }
}
