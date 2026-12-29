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

    private var lastTimeNs = -1L

    fun process(sample: MotionSample): MotionAlignmentResult {
        val t = sample.measurementTimeNs
        val horizontal = sample.accelHorizPhoneMps2
        if (t <= lastTimeNs || horizontal.size < 2 || !horizontal[0].isFinite() ||
            !horizontal[1].isFinite() || !sample.gyroYawRateRadPerSec.isFinite() ||
            !sample.gravityTiltDeltaRad.isFinite() || sample.gnssSpeedDeltaMps?.isFinite() == false ||
            sample.gnssSpeedMps?.let { !it.isFinite() || it < 0.0 } == true
        ) {
            // A bad observation cannot change the estimate or authorize constraints.
            return MotionAlignmentResult(
                state = state,
                constraintsEnabled = false,
                invalidationReason = InvalidationReason.INVALID_SAMPLE,
                measurementTimeNs = t
            )
        }
        lastTimeNs = t
        // 1. Detect mid-trip mount slip or phone handling
        if (abs(sample.gravityTiltDeltaRad) > maxTiltSlipRad) {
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
            // R(yaw) maps phone to vehicle. Row two is [sin(yaw), cos(yaw)].
            val lateralResidual = abs(ax * sin(yaw) + ay * cos(yaw))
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
