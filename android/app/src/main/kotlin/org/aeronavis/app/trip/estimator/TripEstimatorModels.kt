package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.measurements.GnssCandidate
import com.aeronavis.core.navigation.quality.FixQualityState
import com.aeronavis.core.sensors.health.HealthEvent

enum class EstimatorMode {
    UNINITIALIZED,
    FUSED_CAR,
    SATELLITE_ONLY,
    PAUSED_UNSAFE,
    RESET_REQUIRED
}

enum class EstimatorReason {
    HEALTHY_FUSED,
    HEALTHY_SATELLITE_ONLY,
    IMU_UNAVAILABLE_OR_UNRELIABLE,
    MOUNT_OR_ALIGNMENT_LOST,
    SENSOR_GAP,
    BOOT_EPOCH_RESET,
    THERMAL_OR_HEALTH_INVALID,
    STALE_SESSION_REJECTED,
    NON_FINITE_GUARD,
    NO_GNSS_FIX,
    MAHALANOBIS_REJECTED,
    NHC_APPLIED,
    NHC_SKIPPED,
    ASSISTANCE_DISABLED
}

sealed class EstimatorEvent {
    abstract val sessionId: String
    abstract val bootEpoch: String
    abstract val measurementTimeNs: Long

    data class ImuPair(
        override val sessionId: String,
        override val bootEpoch: String,
        override val measurementTimeNs: Long,
        val accelMps2: DoubleArray,
        val gyroRadPerSec: DoubleArray,
        val yawResolved: Boolean = true,
        val mountStable: Boolean = true,
        val slipDetected: Boolean = false,
        val reverseUncertain: Boolean = false,
        val roughRoadScore: Double = 0.0,
        val phoneOffsetBodyM: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0)
    ) : EstimatorEvent()

    data class GnssFix(
        override val sessionId: String,
        override val bootEpoch: String,
        override val measurementTimeNs: Long,
        val candidate: GnssCandidate
    ) : EstimatorEvent()

    data class HealthUpdate(
        override val sessionId: String,
        override val bootEpoch: String,
        override val measurementTimeNs: Long,
        val event: HealthEvent
    ) : EstimatorEvent()

    data class MountStatus(
        override val sessionId: String,
        override val bootEpoch: String,
        override val measurementTimeNs: Long,
        val yawResolved: Boolean,
        val mountStable: Boolean
    ) : EstimatorEvent()

    data class Gap(
        override val sessionId: String,
        override val bootEpoch: String,
        override val measurementTimeNs: Long,
        val gapNs: Long
    ) : EstimatorEvent()

    data class EpochReset(
        override val sessionId: String,
        override val bootEpoch: String,
        override val measurementTimeNs: Long,
        val previousEpoch: String
    ) : EstimatorEvent()
}

data class EstimatorCounters(
    val totalSubmitted: Long = 0L,
    val consumedImu: Long = 0L,
    val consumedGnss: Long = 0L,
    val consumedHealth: Long = 0L,
    val consumedMount: Long = 0L,
    val acceptedGnss: Long = 0L,
    val rejectedGnss: Long = 0L,
    val rejectedStaleSession: Long = 0L,
    val epochResets: Long = 0L,
    val gapResets: Long = 0L,
    val mountLossEvents: Long = 0L,
    val nonFiniteResets: Long = 0L,
    val nhcApplied: Long = 0L,
    val nhcSkipped: Long = 0L
) {
    /** Every submitted event must map to exactly one primary outcome bucket. */
    val accountedTotal: Long
        get() = consumedImu + consumedGnss + consumedHealth + consumedMount +
            rejectedStaleSession + epochResets + gapResets + nonFiniteResets

    val allEventsAccounted: Boolean
        get() = accountedTotal == totalSubmitted
}

data class PublishedPose(
    val version: Long,
    val sessionId: String,
    val bootEpoch: String,
    val timestampNs: Long,
    val mode: EstimatorMode,
    val poseValid: Boolean,
    val authorizesExactManeuver: Boolean,
    val positionEnu: DoubleArray? = null,
    val velocityEnu: DoubleArray? = null,
    val quaternionWxyz: DoubleArray? = null,
    val horizontalBoundM: Double? = null,
    val fixQuality: FixQualityState = FixQualityState.WAITING,
    val reasonCodes: Set<EstimatorReason> = emptySet(),
    val optionalAssistanceEnabled: Boolean = false
)
