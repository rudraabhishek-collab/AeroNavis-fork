package com.aeronavis.core.sensors.timeline

import java.util.PriorityQueue

/**
 * Bounded-lateness, deterministic timeline that orders multi-sensor events by
 * (measurementTimeNs, source.ordinal), detects per-stream duplicates, splits
 * reboot epochs, and emits explicit GapMarkers without fabricating samples.
 */
class SensorTimeline(
    private val maxLatenessNs: Long = 50_000_000L, // 50 ms default
    private val maxGapNs: Long = 100_000_000L,     // 100 ms gap threshold
    private val maxBufferSize: Int = 1024
) {
    private val comparator = compareBy<TimelineOutput.Sample>(
        { it.measurementTimeNs },
        { it.source.ordinal }
    )
    private val buffer = PriorityQueue(comparator)
    private val seenKeys = HashSet<Pair<TimelineSource, Long>>()

    private var currentEpoch: String? = null
    private var maxObservedTimeNs: Long = Long.MIN_VALUE
    private var lastEmittedTimeNs: Long? = null

    var counters = TimelineCounters()
        private set

    fun ingest(sample: TimelineOutput.Sample): List<TimelineOutput> {
        val outputs = mutableListOf<TimelineOutput>()

        // 1. Detect boot epoch change
        val prevEpoch = currentEpoch
        if (prevEpoch != null && prevEpoch != sample.bootEpoch) {
            outputs.addAll(flushAll())
            buffer.clear()
            seenKeys.clear()
            maxObservedTimeNs = Long.MIN_VALUE
            lastEmittedTimeNs = null
            counters = counters.copy(epochResetCount = counters.epochResetCount + 1)
            outputs.add(TimelineOutput.EpochResetMarker(prevEpoch, sample.bootEpoch))
        }
        currentEpoch = sample.bootEpoch

        // 2. Reject events older than accepted lateness window
        val watermarkNs = if (maxObservedTimeNs == Long.MIN_VALUE) {
            Long.MIN_VALUE
        } else {
            maxObservedTimeNs - maxLatenessNs
        }
        if (sample.measurementTimeNs < watermarkNs) {
            counters = counters.copy(lateRejectedCount = counters.lateRejectedCount + 1)
            return outputs
        }

        // Advance with the incoming time even when the heap is full.
        // Keep keys only while an event is queued or exactly on the watermark.
        if (sample.measurementTimeNs < (lastEmittedTimeNs ?: Long.MIN_VALUE)) {
            counters = counters.copy(lateRejectedCount = counters.lateRejectedCount + 1)
            return outputs
        }
        maxObservedTimeNs = maxOf(maxObservedTimeNs, sample.measurementTimeNs)
        val cutoff = maxObservedTimeNs - maxLatenessNs
        while (buffer.isNotEmpty() && buffer.peek()!!.measurementTimeNs <= cutoff) emitNext(outputs)
        val key = sample.source to sample.measurementTimeNs
        if (key in seenKeys) {
            counters = counters.copy(duplicateCount = counters.duplicateCount + 1)
            return outputs
        }
        if (buffer.size >= maxBufferSize) {
            counters = counters.copy(overflowCount = counters.overflowCount + 1)
            return outputs
        }
        seenKeys.add(key)
        buffer.add(sample)
        while (buffer.isNotEmpty() && buffer.peek()!!.measurementTimeNs <= cutoff) emitNext(outputs)
        return outputs
    }

    fun flushAll(): List<TimelineOutput> {
        val outputs = mutableListOf<TimelineOutput>()
        while (buffer.isNotEmpty()) {
            emitNext(outputs)
        }
        return outputs
    }

    private fun emitNext(outputs: MutableList<TimelineOutput>) {
        val next = buffer.poll() ?: return
        val prevTime = lastEmittedTimeNs
        if (prevTime != null && next.measurementTimeNs > prevTime) {
            for (source in TimelineSource.entries) seenKeys.remove(source to prevTime)
        }
        if (prevTime != null && next.measurementTimeNs - prevTime > maxGapNs) {
            counters = counters.copy(gapCount = counters.gapCount + 1)
            outputs.add(
                TimelineOutput.GapMarker(
                    fromTimeNs = prevTime,
                    toTimeNs = next.measurementTimeNs,
                    gapNs = next.measurementTimeNs - prevTime
                )
            )
        }
        lastEmittedTimeNs = next.measurementTimeNs
        counters = counters.copy(emittedCount = counters.emittedCount + 1)
        outputs.add(next)
    }
}
