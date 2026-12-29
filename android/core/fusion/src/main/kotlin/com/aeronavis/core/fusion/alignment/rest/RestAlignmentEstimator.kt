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
    private val maxGyroVarianceRadPerSecSq: Double = 0.0005,
    // Provisional parked-rate ceiling, matching the straight-motion yaw threshold.
    private val maxMeanGyroRadPerSec: Double = 0.05
) {
    init {
        require(minSampleCount >= 2 && minWindowDurationNs > 0)
        require(maxMeanGyroRadPerSec.isFinite() && maxMeanGyroRadPerSec > 0)
        require(maxAccelVarianceMps2Sq.isFinite() && maxAccelVarianceMps2Sq >= 0)
        require(maxGyroVarianceRadPerSecSq.isFinite() && maxGyroVarianceRadPerSecSq >= 0)
    }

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

        var previous = -1L
        for (sample in samples) {
            val t = sample.measurementTimeNs
            // Match SensorTimeline's 100 ms discontinuity boundary.
            if (t <= previous || (previous >= 0 && t - previous > 100_000_000L) ||
                sample.accelMps2.size != 3 || sample.gyroRadPerSec.size != 3 ||
                !sample.accelMps2.all { it.isFinite() } || !sample.gyroRadPerSec.all { it.isFinite() }
            ) {
                return RestCalibrationResult(
                    status = RestCalibrationStatus.REJECTED_INCOMPLETE_WINDOW,
                    sampleCount = samples.size,
                    rejectionReason = "Invalid or discontinuous IMU window"
                )
            }
            previous = t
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

        if (!maxAccelVar.isFinite() || !maxGyroVar.isFinite() ||
            maxAccelVar > maxAccelVarianceMps2Sq || maxGyroVar > maxGyroVarianceRadPerSecSq) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_MOTION_VARIANCE,
                sampleCount = samples.size,
                rejectionReason = "Motion variance exceeded threshold (accelVar=$maxAccelVar, gyroVar=$maxGyroVar)"
            )
        }

        // Constant rotation can have zero variance even while the phone turns.
        val meanRate = sqrt(gyroMean.sumOf { it * it })
        if (!meanRate.isFinite() || meanRate > maxMeanGyroRadPerSec) {
            return RestCalibrationResult(
                status = RestCalibrationStatus.REJECTED_MOTION_VARIANCE,
                sampleCount = samples.size,
                rejectionReason = "Mean rotation exceeds parked limit"
            )
        }

        val gNorm = sqrt(accelMean[0] * accelMean[0] + accelMean[1] * accelMean[1] + accelMean[2] * accelMean[2])
        // Reject wrong units and sustained non-gravitational input even at zero variance.
        if (gNorm !in (0.9 * 9.80665)..(1.1 * 9.80665)) {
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
