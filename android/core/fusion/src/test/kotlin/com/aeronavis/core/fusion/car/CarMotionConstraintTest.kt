package com.aeronavis.core.fusion.car

import com.aeronavis.core.fusion.covariance.CovarianceMatrix15
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMotionConstraintTest {

    // Vehicle aligned with ENU: +Xv=East, +Yv=North, +Zv=Up
    private val identityR = doubleArrayOf(
        1.0, 0.0, 0.0,
        0.0, 1.0, 0.0,
        0.0, 0.0, 1.0
    )

    private fun defaultCov() = CovarianceMatrix15.diagonal(
        doubleArrayOf(
            1.0, 1.0, 1.0,
            0.5, 0.5, 0.5,
            0.01, 0.01, 0.01,
            0.01, 0.01, 0.01,
            1e-4, 1e-4, 1e-4
        )
    )

    @Test
    fun `steady forward fixture retains forward speed and damps lateral drift`() {
        val vel = doubleArrayOf(15.0, 0.8, -0.3)
        val gate = CarConstraintGateInput(
            yawResolved = true,
            mountStable = true,
            slipDetected = false,
            reverseUncertain = false,
            roughRoadScore = 0.1,
            angularRateBodyRads = doubleArrayOf(0.0, 0.0, 0.0)
        )
        val res = CarMotionConstraint.applySoftCarConstraint(
            velocityEnu = vel,
            covariance = defaultCov(),
            rotationBodyToNav3x3 = identityR,
            phoneOffsetBodyM = doubleArrayOf(0.0, 0.0, 0.0),
            gate = gate
        )
        assertTrue(res is CarConstraintResult.Applied)
        val applied = res as CarConstraintResult.Applied
        // Forward speed is left unconstrained
        assertEquals(15.0, applied.updatedVelocityEnu[0], 1e-9)
        // Lateral and vertical speeds are pulled toward zero
        assertTrue(kotlin.math.abs(applied.updatedVelocityEnu[1]) < 0.8)
        assertTrue(kotlin.math.abs(applied.updatedVelocityEnu[2]) < 0.3)
    }

    @Test
    fun `lever arm on a turn accounts for angular rate offset`() {
        // Phone is 1.2 m ahead of vehicle reference (+Xv), turning left at 0.5 rad/s (+Zv).
        // Ideal phone velocity has +0.6 m/s lateral (+Yv) due to omega x l; vehicle ref lateral = 0.
        val phoneOffset = doubleArrayOf(1.2, 0.0, 0.0)
        val omega = doubleArrayOf(0.0, 0.0, 0.5)
        val phoneVelEnu = doubleArrayOf(10.0, 0.6, 0.0)

        val vRef = CarMotionConstraint.computeVehicleReferenceVelocityBody(
            velocityEnu = phoneVelEnu,
            rotationBodyToNav3x3 = identityR,
            angularRateBodyRads = omega,
            phoneOffsetBodyM = phoneOffset
        )
        assertEquals(10.0, vRef[0], 1e-9)
        assertEquals(0.0, vRef[1], 1e-9)
        assertEquals(0.0, vRef[2], 1e-9)
    }

    @Test
    fun `slip, mount loss, reverse uncertainty, and rough road suppress constraint`() {
        val vel = doubleArrayOf(8.0, 0.5, 0.0)
        val base = CarConstraintGateInput(true, true, false, false, 0.1, doubleArrayOf(0.0, 0.0, 0.0))

        val slipRes = CarMotionConstraint.applySoftCarConstraint(
            vel, defaultCov(), identityR, doubleArrayOf(0.0, 0.0, 0.0),
            base.copy(slipDetected = true)
        )
        assertEquals(CarConstraintSkipReason.HIGH_SLIP_OR_SHARP_TURN, (slipRes as CarConstraintResult.Skipped).reason)

        val mountRes = CarMotionConstraint.applySoftCarConstraint(
            vel, defaultCov(), identityR, doubleArrayOf(0.0, 0.0, 0.0),
            base.copy(mountStable = false)
        )
        assertEquals(CarConstraintSkipReason.MOUNT_CHANGE_DETECTED, (mountRes as CarConstraintResult.Skipped).reason)

        val revRes = CarMotionConstraint.applySoftCarConstraint(
            vel, defaultCov(), identityR, doubleArrayOf(0.0, 0.0, 0.0),
            base.copy(reverseUncertain = true)
        )
        assertEquals(CarConstraintSkipReason.UNCERTAIN_REVERSE_TRAVEL, (revRes as CarConstraintResult.Skipped).reason)

        val roughRes = CarMotionConstraint.applySoftCarConstraint(
            vel, defaultCov(), identityR, doubleArrayOf(0.0, 0.0, 0.0),
            base.copy(roughRoadScore = 0.95)
        )
        assertEquals(CarConstraintSkipReason.ROUGH_ROAD_EXCEEDED, (roughRes as CarConstraintResult.Skipped).reason)
    }

    @Test
    fun `constrained replay reduces lateral drift compared to unconstrained replay`() {
        var velConstrained = doubleArrayOf(12.0, 0.0, 0.0)
        var velUnconstrained = doubleArrayOf(12.0, 0.0, 0.0)
        var cov = defaultCov()
        val gate = CarConstraintGateInput(true, true, false, false, 0.1, doubleArrayOf(0.0, 0.0, 0.0))

        repeat(20) {
            // Simulate +0.05 m/s per-step lateral bias drift
            velUnconstrained[1] += 0.05
            velConstrained[1] += 0.05
            val res = CarMotionConstraint.applySoftCarConstraint(
                velConstrained, cov, identityR, doubleArrayOf(0.0, 0.0, 0.0), gate
            ) as CarConstraintResult.Applied
            velConstrained = res.updatedVelocityEnu
            cov = res.updatedCovariance
        }
        assertTrue(kotlin.math.abs(velConstrained[1]) < kotlin.math.abs(velUnconstrained[1]))
    }

    @Test fun yawAndLeverArmUncertaintyReduceConfidenceInLateralCorrection() {
        val gate = CarConstraintGateInput(true, true, false, false, 0.0, DoubleArray(3))
        val result = CarMotionConstraint.applySoftCarConstraint(
            doubleArrayOf(10.0, 1.0, 0.0), defaultCov(), identityR, doubleArrayOf(2.0, 0.0, 0.0), gate
        ) as CarConstraintResult.Applied
        // At identity, lateral measurement = vN - 10*dYaw + 2*dGyroBiasZ.
        val innovation = 0.5 + 100.0 * 0.01 + 4.0 * 1e-4 + 0.25 * 0.25
        assertEquals(0.1 / innovation, result.errorState[8], 1e-10)
        assertEquals(-2e-4 / innovation, result.errorState[14], 1e-10)
        assertEquals(1.0 - 0.5 / innovation, result.updatedVelocityEnu[1], 1e-10)
        assertEquals(0.5 - 0.25 / innovation, result.updatedCovariance[4, 4], 1e-10)
    }

    @Test fun impossibleFramesAndMalformedRatesNeverApplyConstraints() {
        val gate = CarConstraintGateInput(true, true, false, false, 0.0, DoubleArray(3))
        for (rotation in listOf(DoubleArray(9), identityR.copyOf().apply { this[8] = -1.0 })) {
            assertTrue(CarMotionConstraint.applySoftCarConstraint(
                DoubleArray(3), defaultCov(), rotation, DoubleArray(3), gate
            ) is CarConstraintResult.Skipped)
        }
        assertTrue(CarMotionConstraint.evaluateGate(gate.copy(angularRateBodyRads = DoubleArray(2))) !=
            CarConstraintSkipReason.NONE)
    }
}
