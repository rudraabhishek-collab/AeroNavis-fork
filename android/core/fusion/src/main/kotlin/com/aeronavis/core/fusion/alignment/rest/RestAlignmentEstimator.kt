package com.aeronavis.core.fusion.alignment.rest

import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Estimates initial gravity direction (pitch/roll) and gyroscope bias from a
 * 5-second stationary window. Requires explicit [driverConfirmedParked] = true
 * and always leaves [RestCalibrationResult.yawResolved] = false.
 */
class RestAlignmentEstimator(
    private val minWindowDurationNs: Long = 5_000_000_000L,
    private val minSampleCount: Int = 400,
    private val maxAccelVarianceMps2Sq: Double = 0.05,
    private val maxGyroVarianceRadPerSecSq: Double = 0.0005
) {
    fun estimate(
        samples: List<RestImuSample>,
        driverConfirmedParked: Boolean
    ): RestCalibrationResult {
        if (!driverConfirmedParked) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_NOT_PARKED,
                sampleCount = samples.size,
                rejectionReason = "Driver has not confirmed vehicle is parked"
            )
        }

        if (samples.size < minSampleCount) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_INCOMPLETE_WINDOW,
                sampleCount = samples.size,
                rejectionReason = "Insufficient samples (${samples.size} < $minSampleCount)"
            )
        }

        val durationNs = samples.last().measurementTimeNs - samples.first().measurementTimeNs
        if (durationNs < minWindowDurationNs) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_INCOMPLETE_WINDOW,
                sampleCount = samples.size,
                rejectionReason = "Window duration ${durationNs}ns < ${minWindowDurationNs}ns"
            )
        }

        val accelMean = DoubleArray(3)
        val gyroMean = DoubleArray(3)
        for (s in samples) {
            for (i in 0..2) {
                accelMean[i] += s.accelMps2[i]
                gyroMean[i] += s.gyroRadPerSec[i]
            }
        }
        val n = samples.size.toDouble()
        for (i in 0..2) {
            accelMean[i] /= n
            gyroMean[i] /= n
        }

        val accelVar = DoubleArray(3)
        val gyroVar = DoubleArray(3)
        for (s in samples) {
            for (i in 0..2) {
                val da = s.accelMps2[i] - accelMean[i]
                val dg = s.gyroRadPerSec[i] - gyroMean[i]
                accelVar[i] += da * da
                gyroVar[i] += dg * dg
            }
        }
        val maxAccelVar = accelVar.maxOf { it / n }
        val maxGyroVar = gyroVar.maxOf { it / n }

        if (maxAccelVar > maxAccelVarianceMps2Sq || maxGyroVar > maxGyroVarianceRadPerSecSq) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_MOTION_VARIANCE,
                sampleCount = samples.size,
                rejectionReason = "Motion variance exceeded threshold (accelVar=$maxAccelVar, gyroVar=$maxGyroVar)"
            )
        }

        val gNorm = sqrt(accelMean[0] * accelMean[0] + accelMean[1] * accelMean[1] + accelMean[2] * accelMean[2])
        if (gNorm < 1e-3) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_MOTION_VARIANCE,
                sampleCount = samples.size,
                rejectionReason = "Invalid gravity magnitude: $gNorm"
            )
        }

        val gUnit = doubleArrayOf(accelMean[0] / gNorm, accelMean[1] / gNorm, accelMean[2] / gNorm)
        val rollRad = atan2(gUnit[1], gUnit[2])
        val pitchRad = atan2(-gUnit[0], sqrt(gUnit[1] * gUnit[1] + gUnit[2] * gUnit[2]))

        val accelStd = sqrt(maxAccelVar)
        val angleUncertainty = accelStd / gNorm

        return RestCalibrationResult(
            status = RestCalibrationStatus.SUCCESS,
            gravityUnitVector = gUnit,
            gyroBiasRadPerSec = gyroMean,
            pitchRad = pitchRad,
            rollRad = rollRad,
            pitchUncertaintyRad = angleUncertainty,
            rollUncertaintyRad = angleUncertainty,
            yawResolved = false,
            sampleCount = samples.size,
            rejectionReason = null
        )
    }
}
