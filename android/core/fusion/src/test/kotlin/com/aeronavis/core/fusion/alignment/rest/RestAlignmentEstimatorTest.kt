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
}
