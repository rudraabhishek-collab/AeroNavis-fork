package com.aeronavis.core.fusion.measurements

import com.aeronavis.core.fusion.nominal.NominalState
import com.aeronavis.core.fusion.covariance.*
import com.aeronavis.core.fusion.nominal.NominalPosePropagator

/**
 * Observation-time, dimension-aware GNSS measurement gate and fuser.
 * Never fabricates missing velocity, suppresses low-speed course, and rejects
 * stale fixes or multipath spikes via Mahalanobis gating.
 */
class GnssMeasurementFuser(
    private val maxBufferLatenessNs: Long = 2_000_000_000L, // 2.0 s
    private val chi2Gate2D: Double = 9.21 // 99% chi-square 2-DOF
) {
    init {
        require(maxBufferLatenessNs >= 0 && chi2Gate2D.isFinite() && chi2Gate2D > 0)
    }

    fun fuse(
        predictedAtObs: NominalState,
        currentFilterTimeNs: Long,
        horizVarEn: DoubleArray, // [P_EE, P_NN]
        candidate: GnssCandidate
    ): Pair<NominalState, GateDecision> {
        if (horizVarEn.size != 2) return predictedAtObs to GateDecision(false, "INVALID_PRIOR")
        val p = CovarianceMatrix15.diagonal(horizVarEn.copyOf(15))
        val result = correct(predictedAtObs, currentFilterTimeNs, p, candidate)
        return result.state to result.decision
    }

    data class Correction(val state: NominalState, val covariance: CovarianceMatrix15, val decision: GateDecision)

    fun valid(c: GnssCandidate, now: Long): Boolean =
        c.observationTimeNs in 0..now && now - c.observationTimeNs <= maxBufferLatenessNs &&
            c.posEnu.size == 2 && c.posEnu.all { it.isFinite() } &&
            c.horizAccuracyM > 0 && (c.horizAccuracyM * c.horizAccuracyM).isFinite() &&
            c.speedMps?.let { !it.isFinite() || it !in 0.0..60.0 } != true && c.courseRad?.let { !it.isFinite() || kotlin.math.abs(it) > 2 * Math.PI } != true

    // H selects east/north. Without speed/course noise estimates these are not independent observations.
    fun correct(state: NominalState, now: Long, prior: CovarianceMatrix15, c: GnssCandidate): Correction {
        val age = now - c.observationTimeNs
        fun reject(reason: String, distance: Double? = null) =
            Correction(state, prior, GateDecision(false, reason, age, distance))
        if (age > maxBufferLatenessNs) return reject("STALE_OUTSIDE_BUFFER")
        if (!valid(c, now) || c.observationTimeNs != state.timestampNs ||
            c.observationTimeNs <= (state.lastGnssNs ?: -1L)) return reject("INVALID_OBSERVATION")
        if (listOf(state.positionEnu,state.velocityEnu,state.gyroBiasRadPerSec,state.accelBiasMps2)
                .any { it.size != 3 || it.any { value -> !value.isFinite() } } ||
            state.quaternionWxyz.size != 4 ||
            kotlin.math.abs(state.quaternionWxyz.sumOf { it*it } - 1.0).let { !it.isFinite() || it > 1e-6 } ||
            state.origin.latDeg !in -90.0..90.0 || state.origin.lonDeg !in -180.0..180.0 ||
            !state.origin.altM.isFinite()) return reject("INVALID_STATE")
        val p = (prior.validate() as? CovarianceValidationResult.Valid)?.matrix ?: return reject("INVALID_PRIOR")
        val r = c.horizAccuracyM.coerceAtLeast(1.0).let { it * it }
        // LDLᵀ solve avoids explicit inversion of innovation covariance.
        val a = p[0,0] + r
        val l = p[1,0] / a
        val b = p[1,1] + r - l * p[0,1]
        if (!a.isFinite() || !b.isFinite() || b <= 0) return reject("INVALID_INNOVATION")
        val x = c.posEnu[0] - state.positionEnu[0]
        val y = c.posEnu[1] - state.positionEnu[1]
        val z = y - l * x
        val d = x / a * x + z / b * z
        if (!d.isFinite() || d > chi2Gate2D) return reject("MAHALANOBIS_SPIKE_REJECTED", d)
        val north = DoubleArray(15) { (p[it,1] - l * p[it,0]) / b }
        val east = DoubleArray(15) { p[it,0] / a - l * north[it] }
        val dx = DoubleArray(15) { east[it] * x + north[it] * y }
        if (!dx.all { it.isFinite() }) return reject("INVALID_CORRECTION")
        // Joseph update, exploiting the two nonzero columns of KH.
        val left = p.copy()
        for (i in 0..14) for (j in 0..14)
            left[i,j] = p[i,j] - east[i]*p[0,j] - north[i]*p[1,j]
        val post = left.copy()
        for (i in 0..14) for (j in 0..14)
            post[i,j] = left[i,j] - left[i,0]*east[j] - left[i,1]*north[j] +
                r * (east[i]*east[j] + north[i]*north[j])
        val reset = ErrorStateCovariance.resetAfterInjection(post.symmetrized(), dx.copyOfRange(6,9))
        if (reset !is CovarianceValidationResult.Valid) return reject("INVALID_POSTERIOR")
        val updated = NominalPosePropagator().inject(state, dx).copy(lastGnssNs = c.observationTimeNs)
        return Correction(updated, reset.matrix, GateDecision(true, null, age, d, courseSuppressed = true))
    }
}
