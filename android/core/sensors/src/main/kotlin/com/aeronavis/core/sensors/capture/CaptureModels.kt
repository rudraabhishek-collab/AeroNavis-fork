package com.aeronavis.core.sensors.capture

import java.util.ArrayDeque

enum class ImuSource { ACCEL, GYRO }

data class CapturedImuSample(
    val source: ImuSource,
    val measurementTimeNs: Long,
    val arrivalTimeNs: Long,
    val values: FloatArray,
    val accuracy: Int
)

data class CapturedGnssFix(
    val measurementTimeNs: Long,
    val arrivalTimeNs: Long,
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val altitudeM: Double?,
    val accuracyM: Float?,
    val speedMps: Float?,
    val bearingDeg: Float?
)

data class CapturedSatelliteHealth(
    val measurementTimeNs: Long,
    val arrivalTimeNs: Long,
    val totalCount: Int,
    val usedInFixCount: Int,
    val irnssObservedCount: Int,
    val irnssUsedInFixCount: Int,
    val meanCn0DbHz: Float?
)

data class CaptureMetrics(
    val enqueuedCount: Long,
    val droppedOverflowCount: Long,
    val maxObservedJitterNs: Long,
    val observedRateHz: Double
)

/**
 * Bounded producer queue that never blocks sensor callbacks.
 * Increments [droppedOverflowCount] when capacity is exceeded.
 */
class BoundedCaptureQueue<T>(private val capacity: Int) {
    init {
        require(capacity > 0) { "Capacity must be positive" }
    }

    private val queue = ArrayDeque<T>(capacity)
    var enqueuedCount: Long = 0L
        private set
    var droppedOverflowCount: Long = 0L
        private set

    @Synchronized
    fun offer(item: T): Boolean {
        if (queue.size >= capacity) {
            droppedOverflowCount++
            return false
        }
        queue.addLast(item)
        enqueuedCount++
        return true
    }

    @Synchronized
    fun drainAll(): List<T> {
        val out = ArrayList<T>(queue.size)
        while (queue.isNotEmpty()) {
            out.add(queue.removeFirst())
        }
        return out
    }

    @Synchronized
    fun size(): Int = queue.size
}
