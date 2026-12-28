package com.aeronavis.core.fusion.covariance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ErrorStateCovarianceTest {

    private fun rotZ(angleRad: Double): DoubleArray {
        val c = cos(angleRad)
        val s = sin(angleRad)
        return doubleArrayOf(
            c, -s, 0.0,
            s, c, 0.0,
            0.0, 0.0, 1.0
        )
    }

    private fun rotateVec(r: DoubleArray, v: DoubleArray): DoubleArray = doubleArrayOf(
        r[0] * v[0] + r[1] * v[1] + r[2] * v[2],
        r[3] * v[0] + r[4] * v[1] + r[5] * v[2],
        r[6] * v[0] + r[7] * v[1] + r[8] * v[2]
    )

    private fun expSo3(dtheta: DoubleArray): DoubleArray {
        // First-order + second-order Rodrigues for small dtheta
        val k = ErrorStateCovariance.skew(dtheta)
        val out = DoubleArray(9)
        for (i in 0 until 3) out[i * 3 + i] = 1.0
        for (i in 0 until 9) out[i] += k[i]
        return out
    }

    private fun matMul3(a: DoubleArray, b: DoubleArray): DoubleArray {
        val out = DoubleArray(9)
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                var s = 0.0
                for (k in 0 until 3) s += a[i * 3 + k] * b[k * 3 + j]
                out[i * 3 + j] = s
            }
        }
        return out
    }

    @Test
    fun `analytic velocity-attitude Jacobian matches finite differences across orientations`() {
        val fBody = doubleArrayOf(1.5, -0.4, 9.81)
        val omega = doubleArrayOf(0.01, -0.02, 0.15)
        val dt = 0.01
        val eps = 1e-6

        for (yawDeg in listOf(0.0, 45.0, 90.0, 160.0)) {
            val r = rotZ(Math.toRadians(yawDeg))
            val fx = ErrorStateCovariance.buildTransitionMatrixF(r, fBody, omega, dt)

            for (axis in 0 until 3) {
                val dPlus = DoubleArray(3).apply { this[axis] = eps }
                val dMinus = DoubleArray(3).apply { this[axis] = -eps }

                val aPlus = rotateVec(matMul3(r, expSo3(dPlus)), fBody)
                val aMinus = rotateVec(matMul3(r, expSo3(dMinus)), fBody)

                for (row in 0 until 3) {
                    val fd = ((aPlus[row] - aMinus[row]) / (2.0 * eps)) * dt
                    val analytic = fx[(3 + row) * 15 + (6 + axis)]
                    assertEquals(fd, analytic, 1e-6)
                }
            }
        }
    }

    @Test
    fun `repeated prediction without updates grows uncertainty and preserves PSD`() {
        var cov = CovarianceMatrix15.diagonal(
            doubleArrayOf(
                1.0, 1.0, 1.0,
                0.25, 0.25, 0.25,
                0.01, 0.01, 0.01,
                0.01, 0.01, 0.01,
                1e-4, 1e-4, 1e-4
            )
        )
        val initialPosVar = cov[0, 0]
        val initialVelVar = cov[3, 3]

        val r = rotZ(Math.toRadians(30.0))
        val fBody = doubleArrayOf(0.8, 0.0, 9.81)
        val omega = doubleArrayOf(0.0, 0.0, 0.05)

        repeat(100) {
            val res = ErrorStateCovariance.propagate(cov, r, fBody, omega, 0.01)
            assertTrue(res is CovarianceValidationResult.Valid)
            cov = (res as CovarianceValidationResult.Valid).matrix
        }

        assertTrue(cov[0, 0] > initialPosVar)
        assertTrue(cov[3, 3] > initialVelVar)
    }

    @Test
    fun `injection reset and origin change preserve valid PSD covariance`() {
        val cov = CovarianceMatrix15.diagonal(DoubleArray(15) { 0.1 })
        val resetRes = ErrorStateCovariance.resetAfterInjection(cov, doubleArrayOf(0.01, -0.005, 0.02))
        assertTrue(resetRes is CovarianceValidationResult.Valid)

        val originRes = ErrorStateCovariance.transformOnOriginChange(
            (resetRes as CovarianceValidationResult.Valid).matrix,
            rotZ(Math.toRadians(90.0))
        )
        assertTrue(originRes is CovarianceValidationResult.Valid)
    }

    @Test
    fun `invalid nonfinite, asymmetric, or non-PSD covariances are rejected`() {
        val nonFinite = CovarianceMatrix15.diagonal(DoubleArray(15) { 1.0 }).apply {
            this[0, 0] = Double.NaN
        }
        assertTrue(nonFinite.validate() is CovarianceValidationResult.Invalid)

        val asymmetric = CovarianceMatrix15.diagonal(DoubleArray(15) { 1.0 }).apply {
            this[0, 1] = 0.5
            this[1, 0] = 0.0
        }
        assertTrue(asymmetric.validate() is CovarianceValidationResult.Invalid)

        val nonPsd = CovarianceMatrix15.diagonal(DoubleArray(15) { 1.0 }).apply {
            this[4, 4] = -0.1
        }
        assertTrue(nonPsd.validate() is CovarianceValidationResult.Invalid)
    }
}
