package com.aeronavis.core.fusion.alignment.rest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RestAlignmentEstimatorTest {

    private fun generateStationarySamples(count: Int, accel: DoubleArray, gyro: DoubleArray): List<RestImuSample> {
        return List(count) { idx ->
            RestImuSample(
                measurementTimeNs = idx * 10_000_000L, // 100 Hz
                accelMps2 = accel.copyOf(),
                gyroRadPerSec = gyro.copyOf()
            )
        }
    }

    @Test
    fun `tilted stationary phone recovers gravity direction and leaves yaw unresolved`() {
        val estimator = RestAlignmentEstimator()
        val samples = generateStationarySamples(
            count = 501, // 5.0 s
            accel = doubleArrayOf(0.0, 4.903325, 8.492808), // 30 deg roll
            gyro = doubleArrayOf(0.01, -0.02, 0.005)
        )

        val result = estimator.estimate(samples, driverConfirmedParked = true)
        assertEquals(RestCalibrationStatus.SUCCESS, result.status)
        assertFalse(result.yawResolved)
        assertNotNull(result.gravityUnitVector)
        assertEquals(0.5, result.gravityUnitVector!![1], 1e-3)
        assertEquals(0.01, result.gyroBiasRadPerSec!![0], 1e-6)
    }

    @Test
    fun `mid-window bump invalidates attempt`() {
        val estimator = RestAlignmentEstimator()
        val samples = generateStationarySamples(501, doubleArrayOf(0.0, 0.0, 9.80665), doubleArrayOf(0.0, 0.0, 0.0)).toMutableList()
        samples[250] = RestImuSample(250 * 10_000_000L, doubleArrayOf(8.0, 0.0, 9.80665), doubleArrayOf(0.0, 0.0, 0.0))

        val result = estimator.estimate(samples, driverConfirmedParked = true)
        assertEquals(RestCalibrationStatus.REJECTED_MOTION_VARIANCE, result.status)
        assertTrue(abs(result.sampleCount - 501) == 0)
    }

    @Test
    fun `quiet moving vehicle without parked confirmation never passes`() {
        val estimator = RestAlignmentEstimator()
        val samples = generateStationarySamples(501, doubleArrayOf(0.0, 0.0, 9.80665), doubleArrayOf(0.0, 0.0, 0.0))

        val result = estimator.estimate(samples, driverConfirmedParked = false)
        assertEquals(RestCalibrationStatus.REJECTED_NOT_PARKED, result.status)
    }

    @Test fun corruptOrInterruptedRestWindowCannotCalibrate() {
        val samples = generateStationarySamples(501, doubleArrayOf(0.0, 0.0, 9.81), DoubleArray(3))
        val middle = samples[250]
        for (bad in listOf(middle.copy(measurementTimeNs = samples[249].measurementTimeNs),
            middle.copy(gyroRadPerSec = doubleArrayOf(Double.NaN, 0.0, 0.0)),
            middle.copy(accelMps2 = DoubleArray(2)))) {
            val window = samples.toMutableList().apply { set(250, bad) }
            assertFalse(RestAlignmentEstimator().estimate(window, true).status == RestCalibrationStatus.SUCCESS)
        }
        val wrongUnits = generateStationarySamples(501, doubleArrayOf(0.0, 0.0, 1.0), DoubleArray(3))
        assertEquals(RestCalibrationStatus.REJECTED_MOTION_VARIANCE,
            RestAlignmentEstimator().estimate(wrongUnits, true).status)
        val gap = samples.take(200) + samples.drop(220)
        assertFalse(RestAlignmentEstimator().estimate(gap, true).status == RestCalibrationStatus.SUCCESS)
    }

    @Test
    fun sustainedRotationCannotBecomeParkedGyroBias() {
        val spinning = generateStationarySamples(
            501, doubleArrayOf(0.0, 0.0, 9.80665), doubleArrayOf(0.0, 0.0, 1.0)
        )
        val result = RestAlignmentEstimator().estimate(spinning, driverConfirmedParked = true)
        assertFalse(result.status == RestCalibrationStatus.SUCCESS)
        assertTrue(result.gyroBiasRadPerSec == null)
    }
}
