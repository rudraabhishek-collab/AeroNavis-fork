package com.aeronavis.core.fusion.car

import com.aeronavis.core.fusion.covariance.CovarianceMatrix15
import com.aeronavis.core.fusion.covariance.CovarianceValidationResult
import kotlin.math.abs

enum class CarConstraintSkipReason {
    NONE,
    ALIGNMENT_UNRESOLVED,
    MOUNT_CHANGE_DETECTED,
    HIGH_SLIP_OR_SHARP_TURN,
    ROUGH_ROAD_EXCEEDED,
    UNCERTAIN_REVERSE_TRAVEL,
    NON_FINITE_INPUT
}

data class CarConstraintNoiseConfig(
    val baseLateralSigmaMps: Double = 0.25,
    val baseVerticalSigmaMps: Double = 0.20,
    val softTurnYawRateRads: Double = 0.35,
    val maxTurnYawRateRads: Double = 0.85,
    val turnInflationFactor: Double = 2.0,
    val moderateRoughnessThreshold: Double = 0.4,
    val maxRoughnessThreshold: Double = 0.8,
    val roughnessInflationFactor: Double = 2.5
)

data class CarConstraintGateInput(
    val yawResolved: Boolean,
    val mountStable: Boolean,
    val slipDetected: Boolean,
    val reverseUncertain: Boolean,
    val roughRoadScore: Double,
    val angularRateBodyRads: DoubleArray
)

sealed class CarConstraintResult {
    data class Applied(
        val updatedVelocityEnu: DoubleArray,
        val updatedCovariance: CovarianceMatrix15,
        val vehicleRefVelocityBody: DoubleArray,
        val lateralSigmaMps: Double,
        val verticalSigmaMps: Double
    ) : CarConstraintResult()

    data class Skipped(
        val reason: CarConstraintSkipReason
    ) : CarConstraintResult()
}

/**
 * Gated soft lateral & vertical zero-velocity constraints (Car NHC) at the vehicle
 * reference point, leaving forward vehicle speed unconstrained.
 * Car MVP only — cannot be reused for motorcycles without separate lean/vibration validation.
 */
object CarMotionConstraint {

    private const val N = CovarianceMatrix15.DIM

    fun computeVehicleReferenceVelocityBody(
        velocityEnu: DoubleArray,
        rotationBodyToNav3x3: DoubleArray,
        angularRateBodyRads: DoubleArray,
        phoneOffsetBodyM: DoubleArray
    ): DoubleArray {
        require(velocityEnu.size == 3 && rotationBodyToNav3x3.size == 9)
        require(angularRateBodyRads.size == 3 && phoneOffsetBodyM.size == 3)

        // v_phone_body = (R_b^n)^T * v_enu
        val vPhoneBody = DoubleArray(3)
        for (i in 0 until 3) {
            vPhoneBody[i] = rotationBodyToNav3x3[0 * 3 + i] * velocityEnu[0] +
                rotationBodyToNav3x3[1 * 3 + i] * velocityEnu[1] +
                rotationBodyToNav3x3[2 * 3 + i] * velocityEnu[2]
        }

        // omega x lever_arm
        val wx = angularRateBodyRads[1] * phoneOffsetBodyM[2] - angularRateBodyRads[2] * phoneOffsetBodyM[1]
        val wy = angularRateBodyRads[2] * phoneOffsetBodyM[0] - angularRateBodyRads[0] * phoneOffsetBodyM[2]
        val wz = angularRateBodyRads[0] * phoneOffsetBodyM[1] - angularRateBodyRads[1] * phoneOffsetBodyM[0]

        // v_ref_body = v_phone_body - (omega x lever_arm)
        return doubleArrayOf(
            vPhoneBody[0] - wx,
            vPhoneBody[1] - wy,
            vPhoneBody[2] - wz
        )
    }

    fun evaluateGate(
        gate: CarConstraintGateInput,
        config: CarConstraintNoiseConfig = CarConstraintNoiseConfig()
    ): CarConstraintSkipReason {
        if (!gate.roughRoadScore.isFinite() || gate.angularRateBodyRads.any { !it.isFinite() }) {
            return CarConstraintSkipReason.NON_FINITE_INPUT
        }
        if (!gate.yawResolved) return CarConstraintSkipReason.ALIGNMENT_UNRESOLVED
        if (!gate.mountStable) return CarConstraintSkipReason.MOUNT_CHANGE_DETECTED
        if (gate.reverseUncertain) return CarConstraintSkipReason.UNCERTAIN_REVERSE_TRAVEL
        if (gate.slipDetected || abs(gate.angularRateBodyRads[2]) > config.maxTurnYawRateRads) {
            return CarConstraintSkipReason.HIGH_SLIP_OR_SHARP_TURN
        }
        if (gate.roughRoadScore > config.maxRoughnessThreshold) {
            return CarConstraintSkipReason.ROUGH_ROAD_EXCEEDED
        }
        return CarConstraintSkipReason.NONE
    }

    fun applySoftCarConstraint(
        velocityEnu: DoubleArray,
        covariance: CovarianceMatrix15,
        rotationBodyToNav3x3: DoubleArray,
        phoneOffsetBodyM: DoubleArray,
        gate: CarConstraintGateInput,
        config: CarConstraintNoiseConfig = CarConstraintNoiseConfig()
    ): CarConstraintResult {
        if (velocityEnu.any { !it.isFinite() } ||
            rotationBodyToNav3x3.any { !it.isFinite() } ||
            phoneOffsetBodyM.any { !it.isFinite() }
        ) {
            return CarConstraintResult.Skipped(CarConstraintSkipReason.NON_FINITE_INPUT)
        }
        val covCheck = covariance.validate()
        if (covCheck is CovarianceValidationResult.Invalid) {
            return CarConstraintResult.Skipped(CarConstraintSkipReason.NON_FINITE_INPUT)
        }

        val skipReason = evaluateGate(gate, config)
        if (skipReason != CarConstraintSkipReason.NONE) {
            return CarConstraintResult.Skipped(skipReason)
        }

        var inflation = 1.0
        if (abs(gate.angularRateBodyRads[2]) > config.softTurnYawRateRads) {
            inflation *= config.turnInflationFactor
        }
        if (gate.roughRoadScore > config.moderateRoughnessThreshold) {
            inflation *= config.roughnessInflationFactor
        }

        val sigmaLat = config.baseLateralSigmaMps * inflation
        val sigmaVert = config.baseVerticalSigmaMps * inflation

        val vRefBody = computeVehicleReferenceVelocityBody(
            velocityEnu = velocityEnu,
            rotationBodyToNav3x3 = rotationBodyToNav3x3,
            angularRateBodyRads = gate.angularRateBodyRads,
            phoneOffsetBodyM = phoneOffsetBodyM
        )

        // Residual y = [0 - v_ref_y, 0 - v_ref_z]
        val y0 = -vRefBody[1]
        val y1 = -vRefBody[2]

        // H (2x15): rows 1 and 2 of (R_b^n)^T mapped to dv_enu (indices 3..5)
        val h = Array(2) { DoubleArray(N) }
        for (c in 0 until 3) {
            h[0][3 + c] = rotationBodyToNav3x3[c * 3 + 1]
            h[1][3 + c] = rotationBodyToNav3x3[c * 3 + 2]
        }

        // P * H^T (15x2)
        val pHt = Array(N) { DoubleArray(2) }
        for (i in 0 until N) {
            for (j in 0 until 2) {
                var sum = 0.0
                for (k in 0 until N) sum += covariance[i, k] * h[j][k]
                pHt[i][j] = sum
            }
        }

        // S = H * P * H^T + R_nhc (2x2)
        val s00 = h[0].indices.sumOf { h[0][it] * pHt[it][0] } + sigmaLat * sigmaLat
        val s01 = h[0].indices.sumOf { h[0][it] * pHt[it][1] }
        val s11 = h[1].indices.sumOf { h[1][it] * pHt[it][1] } + sigmaVert * sigmaVert
        val detS = s00 * s11 - s01 * s01
        if (!detS.isFinite() || detS <= 1e-18) {
            return CarConstraintResult.Skipped(CarConstraintSkipReason.NON_FINITE_INPUT)
        }

        val invS00 = s11 / detS
        val invS01 = -s01 / detS
        val invS11 = s00 / detS

        // K = P * H^T * S^-1 (15x2)
        val kMat = Array(N) { DoubleArray(2) }
        for (i in 0 until N) {
            kMat[i][0] = pHt[i][0] * invS00 + pHt[i][1] * invS01
            kMat[i][1] = pHt[i][0] * invS01 + pHt[i][1] * invS11
        }

        // Velocity update dv = K[3..5] * y
        val updatedVel = doubleArrayOf(
            velocityEnu[0] + kMat[3][0] * y0 + kMat[3][1] * y1,
            velocityEnu[1] + kMat[4][0] * y0 + kMat[4][1] * y1,
            velocityEnu[2] + kMat[5][0] * y0 + kMat[5][1] * y1
        )

        // Joseph-form covariance update: (I - K H) P (I - K H)^T + K R K^T
        val iMinusKH = DoubleArray(N * N)
        for (i in 0 until N) {
            for (j in 0 until N) {
                val base = if (i == j) 1.0 else 0.0
                iMinusKH[i * N + j] = base - (kMat[i][0] * h[0][j] + kMat[i][1] * h[1][j])
            }
        }
        val tmp = DoubleArray(N * N)
        for (i in 0 until N) {
            for (j in 0 until N) {
                var sum = 0.0
                for (k in 0 until N) sum += iMinusKH[i * N + k] * covariance[k, j]
                tmp[i * N + j] = sum
            }
        }
        val r00 = sigmaLat * sigmaLat
        val r11 = sigmaVert * sigmaVert
        val updatedCovArr = DoubleArray(N * N)
        for (i in 0 until N) {
            for (j in 0 until N) {
                var sum = kMat[i][0] * r00 * kMat[j][0] + kMat[i][1] * r11 * kMat[j][1]
                for (k in 0 until N) sum += tmp[i * N + k] * iMinusKH[j * N + k]
                updatedCovArr[i * N + j] = sum
            }
        }

        val validated = CovarianceMatrix15(updatedCovArr).symmetrized().validate()
        if (validated is CovarianceValidationResult.Invalid) {
            return CarConstraintResult.Skipped(CarConstraintSkipReason.NON_FINITE_INPUT)
        }

        return CarConstraintResult.Applied(
            updatedVelocityEnu = updatedVel,
            updatedCovariance = (validated as CovarianceValidationResult.Valid).matrix,
            vehicleRefVelocityBody = vRefBody,
            lateralSigmaMps = sigmaLat,
            verticalSigmaMps = sigmaVert
        )
    }
}
