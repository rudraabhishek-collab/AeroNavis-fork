package com.aeronavis.core.fusion.nominal

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Propagates nominal pose (position, velocity, Hamilton quaternion) in local ENU
 * using bias-corrected IMU specific force and angular rate.
 */
class NominalPosePropagator(
    private val gravityMps2: Double = 9.80665,
    private val maxDtSec: Double = 0.2
) {
    fun propagate(
        state: NominalState,
        measurementTimeNs: Long,
        accelMps2: DoubleArray,
        gyroRadPerSec: DoubleArray
    ): NominalState {
        require(accelMps2.size >= 3 && gyroRadPerSec.size >= 3) { "IMU vectors must have 3 elements" }
        val dtSec = (measurementTimeNs - state.timestampNs) / 1e9
        require(dtSec > 0.0 && dtSec <= maxDtSec) { "Invalid integration interval dt=$dtSec s" }
        require(accelMps2.all { it.isFinite() } && gyroRadPerSec.all { it.isFinite() }) {
            "Non-finite IMU measurement"
        }

        // 1. Subtract biases
        val fB = DoubleArray(3) { i -> accelMps2[i] - state.accelBiasMps2[i] }
        val wB = DoubleArray(3) { i -> gyroRadPerSec[i] - state.gyroBiasRadPerSec[i] }

        // 2. Integrate angular rate into quaternion
        val dTheta = DoubleArray(3) { i -> wB[i] * dtSec }
        val dq = expMapQuaternion(dTheta)
        val qNext = normalizeQuaternion(multiplyQuaternions(state.quaternionWxyz, dq))

        // 3. Rotate specific force to ENU and add gravity once (-g on Up axis)
        val fEnu = rotateVector(qNext, fB)
        val aEnu = doubleArrayOf(fEnu[0], fEnu[1], fEnu[2] - gravityMps2)

        // 4. Propagate velocity and position
        val vNext = DoubleArray(3) { i -> state.velocityEnu[i] + aEnu[i] * dtSec }
        val pNext = DoubleArray(3) { i ->
            state.positionEnu[i] + state.velocityEnu[i] * dtSec + 0.5 * aEnu[i] * dtSec * dtSec
        }

        return state.copy(
            timestampNs = measurementTimeNs,
            positionEnu = pNext,
            velocityEnu = vNext,
            quaternionWxyz = qNext
        )
    }

    fun rebaseOrigin(state: NominalState, newOrigin: EnuOrigin): NominalState {
        val ecef = enuToEcef(state.positionEnu, state.origin)
        val newEnu = ecefToEnu(ecef, newOrigin)
        val rotation = frameRotation(state.origin, newOrigin)
        return state.copy(origin = newOrigin, positionEnu = newEnu,
            velocityEnu = rotateVector(rotation, state.velocityEnu),
            quaternionWxyz = normalizeQuaternion(multiplyQuaternions(rotation, state.quaternionWxyz)))
    }

    // Columns of ENU expressed in ECEF: Rz(lon + pi/2) Rx(pi/2 - lat).
    private fun frameRotation(old: EnuOrigin, new: EnuOrigin): DoubleArray {
        fun frame(p: EnuOrigin) = multiplyQuaternions(
            expMapQuaternion(doubleArrayOf(0.0, 0.0, Math.toRadians(p.lonDeg + 90))),
            expMapQuaternion(doubleArrayOf(Math.toRadians(90 - p.latDeg), 0.0, 0.0)))
        val n = frame(new)
        return multiplyQuaternions(doubleArrayOf(n[0], -n[1], -n[2], -n[3]), frame(old))
    }

    fun rebase(state: NominalState, covariance: com.aeronavis.core.fusion.covariance.CovarianceMatrix15,
               origin: EnuOrigin): Pair<NominalState, com.aeronavis.core.fusion.covariance.CovarianceMatrix15> {
        val q = frameRotation(state.origin, origin)
        val axes = Array(3) { axis -> rotateVector(q, DoubleArray(3).also { it[axis] = 1.0 }) }
        val rotation = DoubleArray(9) { axes[it % 3][it / 3] }
        val result = com.aeronavis.core.fusion.covariance.ErrorStateCovariance.transformOnOriginChange(covariance, rotation)
        require(result is com.aeronavis.core.fusion.covariance.CovarianceValidationResult.Valid)
        return rebaseOrigin(state, origin) to result.matrix
    }

    fun inject(state: NominalState, dx: DoubleArray): NominalState {
        fun add(x: DoubleArray, offset: Int) = DoubleArray(3) { x[it] + dx[it + offset] }
        return state.copy(positionEnu = add(state.positionEnu, 0), velocityEnu = add(state.velocityEnu, 3),
            quaternionWxyz = normalizeQuaternion(multiplyQuaternions(state.quaternionWxyz,
                expMapQuaternion(dx.copyOfRange(6, 9)))),
            accelBiasMps2 = add(state.accelBiasMps2, 9), gyroBiasRadPerSec = add(state.gyroBiasRadPerSec, 12))
    }

    private fun expMapQuaternion(theta: DoubleArray): DoubleArray {
        val angle = sqrt(theta[0] * theta[0] + theta[1] * theta[1] + theta[2] * theta[2])
        if (angle < 1e-12) return doubleArrayOf(1.0, 0.5 * theta[0], 0.5 * theta[1], 0.5 * theta[2])
        val half = 0.5 * angle
        val s = sin(half) / angle
        return doubleArrayOf(cos(half), theta[0] * s, theta[1] * s, theta[2] * s)
    }

    private fun multiplyQuaternions(q1: DoubleArray, q2: DoubleArray): DoubleArray {
        val (w1, x1, y1, z1) = q1
        val (w2, x2, y2, z2) = q2
        return doubleArrayOf(
            w1 * w2 - x1 * x2 - y1 * y2 - z1 * z2,
            w1 * x2 + x1 * w2 + y1 * z2 - z1 * y2,
            w1 * y2 - x1 * z2 + y1 * w2 + z1 * x2,
            w1 * z2 + x1 * y2 - y1 * x2 + z1 * w2
        )
    }

    private fun normalizeQuaternion(q: DoubleArray): DoubleArray {
        val norm = sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])
        require(norm > 1e-12 && norm.isFinite()) { "Invalid quaternion norm: $norm" }
        return doubleArrayOf(q[0] / norm, q[1] / norm, q[2] / norm, q[3] / norm)
    }

    private fun rotateVector(q: DoubleArray, v: DoubleArray): DoubleArray {
        val qv = doubleArrayOf(0.0, v[0], v[1], v[2])
        val qConj = doubleArrayOf(q[0], -q[1], -q[2], -q[3])
        val res = multiplyQuaternions(multiplyQuaternions(q, qv), qConj)
        return doubleArrayOf(res[1], res[2], res[3])
    }

    private fun geodeticToEcef(origin: EnuOrigin): DoubleArray {
        val a = 6378137.0
        val e2 = 6.69437999014e-3
        val lat = Math.toRadians(origin.latDeg)
        val lon = Math.toRadians(origin.lonDeg)
        val n = a / sqrt(1.0 - e2 * sin(lat) * sin(lat))
        return doubleArrayOf(
            (n + origin.altM) * cos(lat) * cos(lon),
            (n + origin.altM) * cos(lat) * sin(lon),
            (n * (1.0 - e2) + origin.altM) * sin(lat)
        )
    }

    private fun enuToEcef(enu: DoubleArray, origin: EnuOrigin): DoubleArray {
        val ref = geodeticToEcef(origin)
        val lat = Math.toRadians(origin.latDeg)
        val lon = Math.toRadians(origin.lonDeg)
        val dx = -sin(lon) * enu[0] - sin(lat) * cos(lon) * enu[1] + cos(lat) * cos(lon) * enu[2]
        val dy = cos(lon) * enu[0] - sin(lat) * sin(lon) * enu[1] + cos(lat) * sin(lon) * enu[2]
        val dz = cos(lat) * enu[1] + sin(lat) * enu[2]
        return doubleArrayOf(ref[0] + dx, ref[1] + dy, ref[2] + dz)
    }

    private fun ecefToEnu(ecef: DoubleArray, origin: EnuOrigin): DoubleArray {
        val ref = geodeticToEcef(origin)
        val dx = ecef[0] - ref[0]
        val dy = ecef[1] - ref[1]
        val dz = ecef[2] - ref[2]
        val lat = Math.toRadians(origin.latDeg)
        val lon = Math.toRadians(origin.lonDeg)
        return doubleArrayOf(
            -sin(lon) * dx + cos(lon) * dy,
            -sin(lat) * cos(lon) * dx - sin(lat) * sin(lon) * dy + cos(lat) * dz,
            cos(lat) * cos(lon) * dx + cos(lat) * sin(lon) * dy + sin(lat) * dz
        )
    }
}
