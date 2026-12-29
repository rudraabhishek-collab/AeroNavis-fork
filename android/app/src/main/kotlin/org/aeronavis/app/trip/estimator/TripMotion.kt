package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.nominal.*
import com.aeronavis.core.sensors.capture.*
import com.aeronavis.core.sensors.health.*
import com.aeronavis.core.sensors.timeline.*
import kotlin.math.*

internal data class MotionHealth(val pairHz: Int = 0, val gaps: Long = 0, val drops: Long = 0,
    val lastNs: Long = -1, val predictions: Long = 0)

/** Single capture looper. Only qualified alignment can influence guidance. */
internal class TripMotion(private val owner: TripEstimatorOwner, private val origin: EnuOrigin) {
    private val timeline = SensorTimeline()
    private val cadence = ImuSource.entries.associateWith { CadenceTracker() }
    private val monitor = SensorHealthMonitor()
    @Volatile var status: HealthEvent? = null
        private set

    fun checkHealth(now: Long, level: ThermalLevel) {
        val a = cadence.getValue(ImuSource.ACCEL)
        val g = cadence.getValue(ImuSource.GYRO)
        val event = monitor.evaluate(HealthInputSnapshot(now,level,a.lastTimestampNs(),g.lastTimestampNs(),
            a.rateHz(now),g.rateHz(now),timelineOverflowCount = health.drops,
            timelineGapCount = health.gaps,alignmentValid = false,
            freshSamplesObserved = timeline.counters.emittedCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
        status = event
        if (event.trackingInvalid) prediction = null
        owner.processEvent(EstimatorEvent.HealthUpdate(owner.sessionId,owner.sessionId,now,event))
    }
    private var accel: CapturedImuSample? = null
    private var gyro: CapturedImuSample? = null
    private val rotations = ArrayDeque<Pair<Long, DoubleArray>>()
    private var first = -1L
    private var count = 0
    private val propagator = NominalPosePropagator()
    private var prediction: NominalState? = null
    @Volatile var health = MotionHealth()
        private set
    private data class Anchor(val pose: PublishedPose, val declination: Double)
    @Volatile private var anchor: Anchor? = null

    fun anchor(pose: PublishedPose, declinationRad: Double?) {
        anchor = if (pose.authorizesExactManeuver && declinationRad != null && declinationRad.isFinite())
            Anchor(pose, declinationRad) else null
    }

    fun orientation(t: Long, q: DoubleArray) {
        if (q.size != 4 || abs(q.sumOf { it*it } - 1.0).let { !it.isFinite() || it > 0.001 }) {
            rotations.clear()
            prediction = null
        } else if (t > (rotations.lastOrNull()?.first ?: -1)) {
            if (rotations.size == 32) rotations.removeFirst()
            rotations.addLast(t to q)
        }
    }

    private fun interrupt() {
        accel = null
        gyro = null
        count = 0
        first = -1
        prediction = null
        health = health.copy(pairHz = 0, gaps = health.gaps + 1)
    }

    fun accept(s: CapturedImuSample) {
        val t = s.measurementTimeNs
        if (t < 0 || t > s.arrivalTimeNs || s.arrivalTimeNs - t > 200_000_000 ||
            s.accuracy <= 0 || s.values.size < 3 || s.values.any { !it.isFinite() }) {
            interrupt()
            return
        }
        val source = if (s.source == ImuSource.ACCEL) TimelineSource.ACCEL else TimelineSource.GYRO
        val batch = timeline.ingest(TimelineOutput.Sample(source, owner.sessionId, t, s))
        val stats = timeline.counters
        val drops = stats.overflowCount + stats.lateRejectedCount
        if (drops > health.drops) {
            interrupt()
            health = health.copy(drops = drops)
        }
        for (item in batch) {
            if (item !is TimelineOutput.Sample) {
                interrupt()
                continue
            }
            val sample = item.payload as CapturedImuSample
            cadence.getValue(sample.source).record(sample.measurementTimeNs)
            if (sample.source == ImuSource.ACCEL) accel = sample else gyro = sample
            val a = accel ?: continue
            val g = gyro ?: continue
            if (abs(a.measurementTimeNs - g.measurementTimeNs) > 10_000_000L) continue
            val time = item.measurementTimeNs
            if (time <= health.lastNs) continue
            if (health.lastNs >= 0 && time - health.lastNs > 100_000_000) interrupt()
            accel = null
            gyro = null
            if (first < 0) first = time
            count++
            val hz = if (time == first) 0 else ((count-1)*1e9/(time-first)).roundToInt()
            health = health.copy(pairHz = hz, lastNs = time)
            if (time-first >= 1_000_000_000L) {
                count = 1
                first = time
            }
            val force = DoubleArray(3) { a.values[it].toDouble() }
            val rate = DoubleArray(3) { g.values[it].toDouble() }
            val id = owner.sessionId
            owner.processEvent(EstimatorEvent.ImuPair(id,id,time,force,rate,
                yawResolved = false, mountStable = false))
            predict(time, force, rate)
        }
    }

    // Device-frame mechanization only. Magnetic north is clockwise from true north.
    // No car constraints, maneuver authorization or display of this uncalibrated estimate.
    private fun predict(t: Long, a: DoubleArray, g: DoubleArray) {
        if (status?.trackingInvalid == true) return
        val fix = anchor ?: return
        val p = fix.pose
        if (t - p.timestampNs !in 1..2_000_000_000L) return
        var prior = prediction
        if (prior == null || prior.lastGnssNs != p.timestampNs) {
            val (at, q) = rotations.lastOrNull { it.first <= t } ?: return
            if (t - at !in 0..100_000_000L) return
            val c = cos(-fix.declination/2)
            val s = sin(-fix.declination/2)
            val enu = doubleArrayOf(c*q[0]-s*q[3], c*q[1]-s*q[2], c*q[2]+s*q[1], c*q[3]+s*q[0])
            prediction = NominalState(t, origin, p.positionEnu ?: return, p.velocityEnu ?: return,
                enu, lastGnssNs = p.timestampNs)
            return
        }
        if (t - prior.timestampNs !in 1..100_000_000L) return interrupt()
        prediction = propagator.propagate(prior,t,a,g)
        health = health.copy(predictions = health.predictions + 1)
    }
}
