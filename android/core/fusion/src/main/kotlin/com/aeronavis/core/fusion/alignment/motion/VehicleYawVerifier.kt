package com.aeronavis.core.fusion.alignment.motion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Verifies phone-to-vehicle yaw during straight, forward-excited driving and
 * invalidates Car NHC constraints on mount slip or phone handling.
 */
class VehicleYawVerifier(
    private val minSpeedMps: Double = 3.0,
    private val minExcitationMps2: Double = 0.8,
    private val maxStraightYawRateRadPerSec: Double = 0.05,
    private val maxTiltSlipRad: Double = 0.15, // ~8.6 deg
    private val maxLateralResidualMps2: Double = 1.5
) {
    private var state = MotionAlignmentState.UNRESOLVED
    private var yawOffsetRad: Double? = null

    fun process(sample: MotionSample): MotionAlignmentResult {
        require(sample.accelHorizPhoneMps2.size >= 2) {
            "accelHorizPhoneMps2 must contain at least 2 elements [ax, ay]"
        }
        // 1. Detect mid-trip mount slip or phone handling
        if (sample.gravityTiltDeltaRad > maxTiltSlipRad) {
            state = MotionAlignmentState.INVALIDATED_SLIP
            yawOffsetRad = null
            return MotionAlignmentResult(
                state = state,
                yawOffsetRad = null,
                constraintsEnabled = false,
                invalidationReason = InvalidationReason.MOUNT_SLIP,
                measurementTimeNs = sample.measurementTimeNs
            )
        }

        val speed = sample.gnssSpeedMps
        val speedDelta = sample.gnssSpeedDeltaMps
        if (speed == null || speedDelta == null) {
            return MotionAlignmentResult(
                state = state,
                yawOffsetRad = yawOffsetRad,
                constraintsEnabled = state == MotionAlignmentState.ALIGNED,
                invalidationReason = if (state == MotionAlignmentState.UNRESOLVED) InvalidationReason.UNAVAILABLE_GNSS else InvalidationReason.NONE,
                measurementTimeNs = sample.measurementTimeNs
            )
        }

        // 2. Gate reversing, near-rest, and turning
        if (sample.isReversing || speed < minSpeedMps || abs(sample.gyroYawRateRadPerSec) > maxStraightYawRateRadPerSec) {
            return MotionAlignmentResult(
                state = state,
                yawOffsetRad = yawOffsetRad,
                constraintsEnabled = state == MotionAlignmentState.ALIGNED,
                measurementTimeNs = sample.measurementTimeNs
            )
        }

        val ax = sample.accelHorizPhoneMps2[0]
        val ay = sample.accelHorizPhoneMps2[1]
        val horizMag = hypot(ax, ay)

        // 3. Require sufficient forward excitation
        if (state == MotionAlignmentState.UNRESOLVED && horizMag >= minExcitationMps2 && speedDelta > 0.2) {
            // Forward acceleration vector in phone horizontal plane aligns with +Xv
            yawOffsetRad = atan2(-ay, ax)
            state = MotionAlignmentState.ALIGNED
        }

        // 4. Residual check when aligned
        val yaw = yawOffsetRad
        if (state == MotionAlignmentState.ALIGNED && yaw != null) {
            val lateralResidual = abs(-ax * sin(yaw) + ay * cos(yaw))
            if (lateralResidual > maxLateralResidualMps2) {
                state = MotionAlignmentState.INVALIDATED_HANDLING
                yawOffsetRad = null
                return MotionAlignmentResult(
                    state = state,
                    yawOffsetRad = null,
                    residualMps2 = lateralResidual,
                    constraintsEnabled = false,
                    invalidationReason = InvalidationReason.HIGH_RESIDUAL,
                    measurementTimeNs = sample.measurementTimeNs
                )
            }
            return MotionAlignmentResult(
                state = state,
                yawOffsetRad = yaw,
                residualMps2 = lateralResidual,
                constraintsEnabled = true,
                measurementTimeNs = sample.measurementTimeNs
            )
        }

        return MotionAlignmentResult(
            state = state,
            yawOffsetRad = yawOffsetRad,
            constraintsEnabled = false,
            measurementTimeNs = sample.measurementTimeNs
        )
    }
}
