package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.measurements.GnssCandidate
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.navigation.quality.FixQualityState
import com.aeronavis.core.sensors.health.HealthEvent
import com.aeronavis.core.sensors.health.HealthReason
import com.aeronavis.core.sensors.health.ThermalLevel
import com.aeronavis.core.sensors.health.TrackingValidity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEstimatorOwnerTest {
    private val origin = EnuOrigin(28.6139, 77.2090, 216.0)
    private val s = 1_000_000_000L
    private val ms = 1_000_000L

    private fun gnss(session: String, epoch: String, tNs: Long, e: Double, n: Double, accM: Double = 4.0) =
        EstimatorEvent.GnssFix(
            sessionId = session,
            bootEpoch = epoch,
            measurementTimeNs = tNs,
            candidate = GnssCandidate(
                observationTimeNs = tNs,
                posEnu = doubleArrayOf(e, n),
                horizAccuracyM = accM,
                speedMps = 5.0,
                courseRad = 0.0
            )
        )

    private fun imu(
        session: String,
        epoch: String,
        tNs: Long,
        ax: Double = 0.0,
        ay: Double = 0.0,
        az: Double = 9.80665,
        gz: Double = 0.0,
        yawResolved: Boolean = true,
        mountStable: Boolean = true
    ) = EstimatorEvent.ImuPair(
        sessionId = session,
        bootEpoch = epoch,
        measurementTimeNs = tNs,
        accelMps2 = doubleArrayOf(ax, ay, az),
        gyroRadPerSec = doubleArrayOf(0.0, 0.0, gz),
        yawResolved = yawResolved,
        mountStable = mountStable
    )

    @Test
    fun fusedCarTraceAccountsForEveryEventAndProducesFiniteBounds() {
        val owner = TripEstimatorOwner("trip-1", origin, alignedAtStart = true)
        val seed = owner.processEvent(gnss("trip-1", "boot-1", 10 * s, 0.0, 0.0))
        assertTrue(seed.poseValid)
        assertEquals(EstimatorMode.FUSED_CAR, seed.mode)
        assertFalse(seed.optionalAssistanceEnabled)
        assertTrue(EstimatorReason.ASSISTANCE_DISABLED in seed.reasonCodes)

        var t = 10 * s
        repeat(50) {
            t += 10 * ms
            val p = owner.processEvent(imu("trip-1", "boot-1", t))
            assertTrue(p.poseValid)
            assertTrue(p.positionEnu!!.all { it.isFinite() })
            assertTrue(p.velocityEnu!!.all { it.isFinite() })
            assertNotNull(p.horizontalBoundM)
            assertTrue(p.horizontalBoundM!! > 0.0 && p.horizontalBoundM!!.isFinite())
        }
        val finalFix = owner.processEvent(gnss("trip-1", "boot-1", t + 10 * ms, 0.0, 2.5))
        assertTrue(finalFix.authorizesExactManeuver)
        assertEquals(FixQualityState.GOOD, finalFix.fixQuality)

        val c = owner.counters
        assertTrue("Expected all events accounted: $c", c.allEventsAccounted)
        assertEquals(52L, c.totalSubmitted)
        assertEquals(50L, c.consumedImu)
        assertEquals(2L, c.consumedGnss)
        assertEquals(2L, c.acceptedGnss)
        assertEquals(50L, c.nhcApplied)
    }

    @Test
    fun slowUiConsumerNeverDropsEstimatorSamples() = runBlocking {
        val owner = TripEstimatorOwner("trip-ui", origin, alignedAtStart = true)
        val uiObserved = mutableListOf<Long>()
        val collector = launch {
            owner.uiPoseFlow.collect { pose ->
                uiObserved.add(pose.version)
                delay(15) // simulate slow/stalled UI consumer
            }
        }

        owner.processEvent(gnss("trip-ui", "boot-1", 10 * s, 0.0, 0.0))
        repeat(199) { i ->
            owner.processEvent(imu("trip-ui", "boot-1", 10 * s + (i + 1) * 10 * ms))
        }
        delay(40)
        collector.cancel()

        val c = owner.counters
        assertEquals(200L, c.totalSubmitted)
        assertTrue(c.allEventsAccounted)
        assertEquals(199L, c.consumedImu)
        assertEquals(1L, c.consumedGnss)
        // UI stream conflates safely: observed fewer updates than submitted, latest version present.
        assertTrue(uiObserved.size < 200)
        assertEquals(200L, owner.uiPoseFlow.value.version)
    }

    @Test
    fun staleSessionRejectedAndBootEpochChangeResetsSafely() {
        val owner = TripEstimatorOwner("trip-active", origin, alignedAtStart = true)
        owner.processEvent(gnss("trip-active", "boot-1", 10 * s, 0.0, 0.0))
        val afterStale = owner.processEvent(gnss("trip-old", "boot-1", 11 * s, 500.0, 500.0))
        assertEquals(1L, owner.counters.rejectedStaleSession)
        assertEquals(0.0, afterStale.positionEnu!![0], 1e-6)

        val reset = owner.processEvent(imu("trip-active", "boot-2", 1 * s))
        assertEquals(EstimatorMode.RESET_REQUIRED, reset.mode)
        assertFalse(reset.poseValid)
        assertFalse(reset.authorizesExactManeuver)
        assertNull(reset.positionEnu)
        assertEquals(1L, owner.counters.epochResets)
        assertTrue(EstimatorReason.BOOT_EPOCH_RESET in reset.reasonCodes)
        assertTrue(owner.counters.allEventsAccounted)
    }

    @Test
    fun satelliteOnlyModeWhenHealthInvalidAndMountLoss() {
        val owner = TripEstimatorOwner("trip-sat", origin, alignedAtStart = true)
        owner.processEvent(gnss("trip-sat", "boot-1", 10 * s, 10.0, 20.0))
        val badHealth = HealthEvent(
            timestampNs = 10 * s + 50 * ms,
            thermalLevel = ThermalLevel.SEVERE,
            targetRenderFps = 15,
            renderingDegraded = true,
            optionalInferenceSuspended = true,
            trackingValidity = TrackingValidity.INVALID_STALLED,
            trackingInvalid = true,
            accelAgeNs = 150 * ms,
            gyroAgeNs = 150 * ms,
            accelRateHz = null,
            gyroRateHz = null,
            captureOverflowDelta = 0L,
            timelineOverflowDelta = 0L,
            timelineGapDelta = 0L,
            reasons = setOf(HealthReason.GYRO_STALLED, HealthReason.THERMAL_SEVERE_OR_HIGHER)
        )
        val degraded = owner.processEvent(EstimatorEvent.HealthUpdate("trip-sat", "boot-1", 10 * s + 50 * ms, badHealth))
        assertEquals(EstimatorMode.SATELLITE_ONLY, degraded.mode)
        assertTrue(EstimatorReason.THERMAL_OR_HEALTH_INVALID in degraded.reasonCodes)

        // IMU event arrives while health invalid — must NOT propagate inertially.
        val posBefore = degraded.positionEnu!!.copyOf()
        val ignoredImu = owner.processEvent(imu("trip-sat", "boot-1", 10 * s + 60 * ms, ax = 25.0))
        assertEquals(EstimatorMode.SATELLITE_ONLY, ignoredImu.mode)
        assertEquals(posBefore[0], ignoredImu.positionEnu!![0], 1e-9)

        // Fresh GNSS still updates safely in SATELLITE_ONLY mode
        val satFix = owner.processEvent(gnss("trip-sat", "boot-1", 11 * s, 15.0, 25.0))
        assertEquals(EstimatorMode.SATELLITE_ONLY, satFix.mode)
        assertTrue(satFix.poseValid)
        assertEquals(15.0, satFix.positionEnu!![0], 1e-6)

        // Mount loss emits MOUNT_OR_ALIGNMENT_LOST and stays safe
        val mountLost = owner.processEvent(
            EstimatorEvent.MountStatus("trip-sat", "boot-1", 11 * s + 10 * ms, yawResolved = false, mountStable = false)
        )
        assertTrue(EstimatorReason.MOUNT_OR_ALIGNMENT_LOST in mountLost.reasonCodes)
        assertEquals(1L, owner.counters.mountLossEvents)
        assertTrue(owner.counters.allEventsAccounted)
    }

    @Test
    fun sensorGapNonFiniteAndMahalanobisSpikeFailClosed() {
        val owner = TripEstimatorOwner("trip-guard", origin, alignedAtStart = true)
        owner.processEvent(gnss("trip-guard", "boot-1", 10 * s, 0.0, 0.0))

        // Huge GNSS multipath jump -> Mahalanobis rejected, pose stays safe
        val spike = owner.processEvent(gnss("trip-guard", "boot-1", 10 * s + 10 * ms, 200.0, 200.0, accM = 2.0))
        assertEquals(1L, owner.counters.rejectedGnss)
        assertTrue(EstimatorReason.MAHALANOBIS_REJECTED in spike.reasonCodes)
        assertTrue(spike.positionEnu!![0] < 5.0)

        // Sensor gap resets safely and blocks exact maneuvers
        val afterGap = owner.processEvent(EstimatorEvent.Gap("trip-guard", "boot-1", 12 * s, gapNs = 2_000_000_000L))
        assertFalse(afterGap.poseValid)
        assertFalse(afterGap.authorizesExactManeuver)
        assertEquals(1L, owner.counters.gapResets)

        // Re-seed then inject NaN IMU -> fails closed immediately
        owner.processEvent(gnss("trip-guard", "boot-1", 13 * s, 1.0, 1.0))
        val afterNan = owner.processEvent(imu("trip-guard", "boot-1", 13 * s + 10 * ms, ax = Double.NaN))
        assertFalse(afterNan.poseValid)
        assertFalse(afterNan.authorizesExactManeuver)
        assertEquals(1L, owner.counters.nonFiniteResets)
        assertTrue(EstimatorReason.NON_FINITE_GUARD in afterNan.reasonCodes)
        assertTrue(owner.counters.allEventsAccounted)
    }

    @Test fun satelliteRejectsTeleportAndDuplicateWhileRealPairsReachOwner() {
        val owner = TripEstimatorOwner("live",origin)
        val seed = owner.processEvent(gnss("live","live",s,0.0,0.0))
        val motion = TripMotion(owner,origin)
        motion.anchor(seed,0.0)
        motion.orientation(s,doubleArrayOf(1.0,0.0,0.0,0.0))
        for (i in 1..70) {
            val t = s + i*10*ms
            for (source in com.aeronavis.core.sensors.capture.ImuSource.entries) {
                val v = if (source.name == "ACCEL") floatArrayOf(0f,0f,9.80665f) else FloatArray(3)
                motion.accept(com.aeronavis.core.sensors.capture.CapturedImuSample(source,t,t,v,3))
            }
        }
        assertEquals(100,motion.health.pairHz)
        assertTrue(motion.health.predictions > 50)
        val delayed = owner.observe(gnss("live","live",s + 620 * ms,1.0,0.0).candidate) { s + 680 * ms }
        assertEquals(FixQualityState.GOOD,delayed.fixQuality)
        motion.checkHealth(s + 700 * ms, com.aeronavis.core.sensors.health.ThermalLevel.CRITICAL)
        assertTrue(motion.status!!.trackingInvalid)
        assertEquals(100.0,motion.status!!.gyroRateHz!!,0.1)
        assertTrue(owner.counters.consumedImu > 50)
        owner.processEvent(gnss("live","live",s,0.0,0.0))
        val spike = owner.processEvent(gnss("live","live",2*s,300.0,0.0))
        assertFalse(spike.authorizesExactManeuver)
        assertEquals(1.0,spike.positionEnu!![0],0.0)
        assertEquals(2L,owner.counters.rejectedGnss)
    }
}
