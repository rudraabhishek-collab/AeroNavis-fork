package com.aeronavis.core.fusion.alignment.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class VehicleYawVerifierTest {

    @Test
    fun `rotated mount recovers forward axis and enables constraints`() {
        val verifier = VehicleYawVerifier()
        // Phone rotated +90 deg: forward accel (+1.5 m/s^2) appears on +Yp (ax=0, ay=1.5)
        val res = verifier.process(
            MotionSample(
                measurementTimeNs = 1_000_000_000L,
                accelHorizPhoneMps2 = doubleArrayOf(0.0, 1.5),
                gyroYawRateRadPerSec = 0.0,
                gnssSpeedMps = 10.0,
                gnssSpeedDeltaMps = 1.5
            )
        )
        assertEquals(MotionAlignmentState.ALIGNED, res.state)
        assertTrue(res.constraintsEnabled)
        assertEquals(-PI / 2.0, res.yawOffsetRad!!, 1e-3)
    }

    @Test
    fun `stationary, reverse-only, and unexcited traces do not enable constraints`() {
        val verifier = VehicleYawVerifier()
        val stationary = verifier.process(MotionSample(100L, doubleArrayOf(0.0, 0.0), 0.0, 0.0, 0.0))
        val reversing = verifier.process(MotionSample(200L, doubleArrayOf(1.5, 0.0), 0.0, 5.0, 1.0, isReversing = true))
        val unexcited = verifier.process(MotionSample(300L, doubleArrayOf(0.1, 0.0), 0.0, 10.0, 0.05))

        assertFalse(stationary.constraintsEnabled)
        assertFalse(reversing.constraintsEnabled)
        assertFalse(unexcited.constraintsEnabled)
    }

    @Test
    fun `mid-trip mount slip clears eligibility`() {
        val verifier = VehicleYawVerifier()
        verifier.process(MotionSample(100L, doubleArrayOf(1.5, 0.0), 0.0, 10.0, 1.5))
        val slipped = verifier.process(
            MotionSample(200L, doubleArrayOf(1.5, 0.0), 0.0, 10.0, 0.0, gravityTiltDeltaRad = 0.3)
        )
        assertEquals(MotionAlignmentState.INVALIDATED_SLIP, slipped.state)
        assertFalse(slipped.constraintsEnabled)
        assertEquals(InvalidationReason.MOUNT_SLIP, slipped.invalidationReason)
    }
}
