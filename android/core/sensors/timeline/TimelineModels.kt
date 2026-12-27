package com.aeronavis.core.sensors.timeline

enum class TimelineSource {
    ACCEL,
    GYRO,
    GNSS,
    BARO
}

sealed class TimelineOutput {
    data class Sample(
        val source: TimelineSource,
        val bootEpoch: String,
        val measurementTimeNs: Long,
        val payload: Any? = null
    ) : TimelineOutput()

    data class GapMarker(
        val fromTimeNs: Long,
        val toTimeNs: Long,
        val gapNs: Long
    ) : TimelineOutput()

    data class EpochResetMarker(
        val previousEpoch: String,
        val newEpoch: String
    ) : TimelineOutput()
}

data class TimelineCounters(
    val emittedCount: Long = 0L,
    val duplicateCount: Long = 0L,
    val lateRejectedCount: Long = 0L,
    val overflowCount: Long = 0L,
    val gapCount: Long = 0L,
    val epochResetCount: Long = 0L
)
