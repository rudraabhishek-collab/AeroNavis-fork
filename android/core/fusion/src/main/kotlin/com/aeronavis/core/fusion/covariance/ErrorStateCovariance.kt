package com.aeronavis.core.fusion.covariance

/**
 * 15-state ES-EKF covariance propagation, injection reset, and origin transformation.
 * Error-state ordering: [dp(0..2), dv(3..5), dtheta(6..8), dba(9..11), dbg(12..14)].
 */
object ErrorStateCovariance {

    private const val N = CovarianceMatrix15.DIM

    fun skew(v: DoubleArray): DoubleArray {
        require(v.size == 3)
        return doubleArrayOf(
            0.0, -v[2], v[1],
            v[2], 0.0, -v[0],
            -v[1], v[0], 0.0
        )
    }

    /**
     * Builds discrete error-state transition matrix Fx = I_15 + Fc * dt
     * for right-perturbation attitude error in VEHICLE_FLU.
     */
    fun buildTransitionMatrixF(
        rotationBodyToNav3x3: DoubleArray,
        specificForceBody: DoubleArray,
        angularRateBody: DoubleArray,
        dtSeconds: Double
    ): DoubleArray {
        require(rotationBodyToNav3x3.size == 9)
        require(specificForceBody.size == 3 && angularRateBody.size == 3)

        val f = DoubleArray(N * N)
        for (i in 0 until N) f[i * N + i] = 1.0

        // dp_next = dp + dv * dt
        for (i in 0 until 3) {
            f[i * N + (3 + i)] = dtSeconds
        }

        // dv_next += -R_b^n * [f_b]_x * dt * dtheta - R_b^n * dt * dba
        val fSkew = skew(specificForceBody)
        val minusRSkew = multiply3x3(rotationBodyToNav3x3, fSkew)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                f[(3 + r) * N + (6 + c)] = -minusRSkew[r * 3 + c] * dtSeconds
                f[(3 + r) * N + (9 + c)] = -rotationBodyToNav3x3[r * 3 + c] * dtSeconds
            }
        }

        // dtheta_next += (I_3 - [omega_b]_x * dt) * dtheta - I_3 * dt * dbg
        val wSkew = skew(angularRateBody)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                f[(6 + r) * N + (6 + c)] += -wSkew[r * 3 + c] * dtSeconds
            }
            f[(6 + r) * N + (12 + r)] = -dtSeconds
        }
        return f
    }

    /**
     * Builds discrete process noise covariance Q_d (15x15 diagonal).
     */
    fun buildDiscreteProcessNoiseQ(
        noise: ImuNoiseParameters,
        dtSeconds: Double
    ): DoubleArray {
        val q = DoubleArray(N * N)
        val varVel = noise.accelNoiseDensityMps2SqrtHz * noise.accelNoiseDensityMps2SqrtHz * dtSeconds
        val varAtt = noise.gyroNoiseDensityRadsSqrtHz * noise.gyroNoiseDensityRadsSqrtHz * dtSeconds
        val varBa = noise.accelBiasWalkMps3SqrtHz * noise.accelBiasWalkMps3SqrtHz * dtSeconds
        val varBg = noise.gyroBiasWalkRads2SqrtHz * noise.gyroBiasWalkRads2SqrtHz * dtSeconds

        for (i in 0 until 3) {
            q[(3 + i) * N + (3 + i)] = varVel
            q[(6 + i) * N + (6 + i)] = varAtt
            q[(9 + i) * N + (9 + i)] = varBa
            q[(12 + i) * N + (12 + i)] = varBg
        }
        return q
    }

    fun propagate(
        covariance: CovarianceMatrix15,
        rotationBodyToNav3x3: DoubleArray,
        specificForceBody: DoubleArray,
        angularRateBody: DoubleArray,
        dtSeconds: Double,
        noise: ImuNoiseParameters = ImuNoiseParameters.DEFAULT_CONSUMER_MEMS
    ): CovarianceValidationResult {
        if (!dtSeconds.isFinite() || dtSeconds <= 0.0) {
            return CovarianceValidationResult.Invalid("Invalid dtSeconds: $dtSeconds")
        }
        val preCheck = covariance.validate()
        if (preCheck is CovarianceValidationResult.Invalid) return preCheck

        val fx = buildTransitionMatrixF(rotationBodyToNav3x3, specificForceBody, angularRateBody, dtSeconds)
        val qd = buildDiscreteProcessNoiseQ(noise, dtSeconds)
        val pNext = multiplyABAtPlusQ(fx, covariance.data, qd)
        return CovarianceMatrix15(pNext).symmetrized().validate()
    }

    /**
     * Applies attitude error reset Jacobian G = diag(I3, I3, I3 - 0.5*[dtheta]_x, I3, I3).
     */
    fun resetAfterInjection(
        covariance: CovarianceMatrix15,
        deltaTheta: DoubleArray
    ): CovarianceValidationResult {
        require(deltaTheta.size == 3)
        if (deltaTheta.any { !it.isFinite() }) {
            return CovarianceValidationResult.Invalid("Non-finite deltaTheta")
        }
        val g = DoubleArray(N * N)
        for (i in 0 until N) g[i * N + i] = 1.0
        val halfSkew = skew(deltaTheta)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                g[(6 + r) * N + (6 + c)] -= 0.5 * halfSkew[r * 3 + c]
            }
        }
        val reset = multiplyABAtPlusQ(g, covariance.data, DoubleArray(N * N))
        return CovarianceMatrix15(reset).symmetrized().validate()
    }

    /**
     * Transforms position and velocity covariance blocks when the local ENU origin rotates.
     */
    fun transformOnOriginChange(
        covariance: CovarianceMatrix15,
        rotationOldToNew3x3: DoubleArray
    ): CovarianceValidationResult {
        require(rotationOldToNew3x3.size == 9)
        if (rotationOldToNew3x3.any { !it.isFinite() }) {
            return CovarianceValidationResult.Invalid("Non-finite origin rotation matrix")
        }
        val t = DoubleArray(N * N)
        for (i in 6 until N) t[i * N + i] = 1.0
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                t[r * N + c] = rotationOldToNew3x3[r * 3 + c]
                t[(3 + r) * N + (3 + c)] = rotationOldToNew3x3[r * 3 + c]
            }
        }
        val transformed = multiplyABAtPlusQ(t, covariance.data, DoubleArray(N * N))
        return CovarianceMatrix15(transformed).symmetrized().validate()
    }

    private fun multiply3x3(a: DoubleArray, b: DoubleArray): DoubleArray {
        val out = DoubleArray(9)
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                var sum = 0.0
                for (k in 0 until 3) sum += a[i * 3 + k] * b[k * 3 + j]
                out[i * 3 + j] = sum
            }
        }
        return out
    }

    private fun multiplyABAtPlusQ(a: DoubleArray, b: DoubleArray, q: DoubleArray): DoubleArray {
        val ab = DoubleArray(N * N)
        for (i in 0 until N) {
            for (j in 0 until N) {
                var sum = 0.0
                for (k in 0 until N) sum += a[i * N + k] * b[k * N + j]
                ab[i * N + j] = sum
            }
        }
        val out = DoubleArray(N * N)
        for (i in 0 until N) {
            for (j in 0 until N) {
                var sum = q[i * N + j]
                for (k in 0 until N) sum += ab[i * N + k] * a[j * N + k]
                out[i * N + j] = sum
            }
        }
        return out
    }
}
