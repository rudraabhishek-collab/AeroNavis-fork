package com.aeronavis.core.fusion.covariance

data class ImuNoiseParameters(
    val accelNoiseDensityMps2SqrtHz: Double = 0.02,
    val gyroNoiseDensityRadsSqrtHz: Double = 0.0015,
    val accelBiasWalkMps3SqrtHz: Double = 0.001,
    val gyroBiasWalkRads2SqrtHz: Double = 0.0001
) {
    init {
        require(
            accelNoiseDensityMps2SqrtHz > 0.0 &&
                gyroNoiseDensityRadsSqrtHz > 0.0 &&
                accelBiasWalkMps3SqrtHz > 0.0 &&
                gyroBiasWalkRads2SqrtHz > 0.0
        ) { "All IMU noise parameters must be strictly positive" }
    }

    companion object {
        val DEFAULT_CONSUMER_MEMS = ImuNoiseParameters()
    }
}

sealed class CovarianceValidationResult {
    data class Valid(val matrix: CovarianceMatrix15) : CovarianceValidationResult()
    data class Invalid(val reason: String) : CovarianceValidationResult()
}

/**
 * Row-major 15x15 covariance matrix for [dp, dv, dtheta, dba, dbg].
 */
class CovarianceMatrix15(val data: DoubleArray) {
    init {
        require(data.size == DIM * DIM) { "Expected ${DIM * DIM} elements, got ${data.size}" }
    }

    operator fun get(row: Int, col: Int): Double = data[row * DIM + col]
    operator fun set(row: Int, col: Int, value: Double) {
        data[row * DIM + col] = value
    }

    fun copy(): CovarianceMatrix15 = CovarianceMatrix15(data.copyOf())

    fun symmetrized(): CovarianceMatrix15 {
        val out = DoubleArray(DIM * DIM)
        for (i in 0 until DIM) {
            for (j in i until DIM) {
                val avg = this[i, j] * 0.5 + this[j, i] * 0.5
                out[i * DIM + j] = avg
                out[j * DIM + i] = avg
            }
        }
        return CovarianceMatrix15(out)
    }

    fun validate(
        symmetryTol: Double = 1e-10,
        psdTol: Double = -1e-12
    ): CovarianceValidationResult {
        require(symmetryTol.isFinite() && symmetryTol >= 0 && psdTol.isFinite() && psdTol <= 0)
        for (v in data) {
            if (!v.isFinite()) {
                return CovarianceValidationResult.Invalid("Non-finite covariance entry")
            }
        }
        for (i in 0 until DIM) {
            for (j in i + 1 until DIM) {
                if (kotlin.math.abs(this[i, j] - this[j, i]) > symmetryTol) {
                    return CovarianceValidationResult.Invalid("Covariance asymmetry exceeds tolerance at ($i,$j)")
                }
            }
        }
        // Congruence scale to correlation units before LDL^T. A zero
        // variance implies an exactly zero row by Cauchy-Schwarz.
        for (i in 0 until DIM) {
            if (this[i, i] < 0.0 || (this[i, i] == 0.0 &&
                    (0 until DIM).any { this[i, it] != 0.0 || this[it, i] != 0.0 })) {
                return CovarianceValidationResult.Invalid("Invalid variance or nonzero null row")
            }
        }
        val sym = symmetrized()
        val scales = DoubleArray(DIM) { kotlin.math.sqrt(this[it, it]) }
        val l = Array(DIM) { DoubleArray(DIM) }
        val d = DoubleArray(DIM)
        for (j in 0 until DIM) {
            var sum = 0.0
            for (k in 0 until j) {
                sum += l[j][k] * l[j][k] * d[k]
            }
            val dj = (if (scales[j] == 0.0) 0.0 else 1.0) - sum
            if (!dj.isFinite() || dj < psdTol) {
                return CovarianceValidationResult.Invalid("Covariance not positive semidefinite at pivot $j ($dj)")
            }
            d[j] = if (dj > 0.0) dj else 0.0
            l[j][j] = 1.0
            for (i in j + 1 until DIM) {
                var off = 0.0
                for (k in 0 until j) {
                    off += l[i][k] * l[j][k] * d[k]
                }
                val corr = if (scales[i] == 0.0 || scales[j] == 0.0) 0.0
                    else sym[i, j] / scales[i] / scales[j]
                val residual = corr - off
                if (!residual.isFinite() || (d[j] <= 1e-15 && kotlin.math.abs(residual) > -psdTol)) {
                    return CovarianceValidationResult.Invalid("Inconsistent null pivot")
                }
                l[i][j] = if (d[j] > 1e-15) residual / d[j] else 0.0
            }
        }
        return CovarianceValidationResult.Valid(sym)
    }

    companion object {
        const val DIM = 15

        fun diagonal(diag15: DoubleArray): CovarianceMatrix15 {
            require(diag15.size == DIM) { "Expected 15 diagonal entries" }
            val out = DoubleArray(DIM * DIM)
            for (i in 0 until DIM) {
                out[i * DIM + i] = diag15[i]
            }
            return CovarianceMatrix15(out)
        }
    }
}
