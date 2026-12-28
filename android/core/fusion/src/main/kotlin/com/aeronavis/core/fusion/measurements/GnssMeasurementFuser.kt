package com.aeronavis.core.fusion.measurements

import com.aeronavis.core.fusion.nominal.NominalState
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Observation-time, dimension-aware GNSS measurement gate and fuser.
 * Never fabricates missing velocity, suppresses low-speed course, and rejects
 * stale fixes or multipath spikes via Mahalanobis gating.
 */
class GnssMeasurementFuser(
    private val maxBufferLatenessNs: Long = 2_000_000_000L, // 2.0 s
    private val minCourseSpeedMps: Double = 1.5,
    private val chi2Gate2D: Double = 9.21 // 99% chi-square 2-DOF
) {
    fun fuse(
        predictedAtObs: NominalState,
        currentFilterTimeNs: Long,
        horizVarEn: DoubleArray, // [P_EE, P_NN]
        candidate: GnssCandidate
    ): Pair<NominalState, GateDecision> {
        val ageNs = currentFilterTimeNs - candidate.observationTimeNs
        if (ageNs > maxBufferLatenessNs) {
            return predictedAtObs to GateDecision(
                accepted = false,
                rejectionReason = "STALE_OUTSIDE_BUFFER",
                ageNs = ageNs
            )
        }

        val sigmaMeas = max(candidate.horizAccuracyM, 1.0)
        val rVar = sigmaMeas * sigmaMeas
        val sE = horizVarEn[0] + rVar
        val sN = horizVarEn[1] + rVar

        val innovE = candidate.posEnu[0] - predictedAtObs.positionEnu[0]
        val innovN = candidate.posEnu[1] - predictedAtObs.positionEnu[1]
        val mahaSq = (innovE * innovE) / sE + (innovN * innovN) / sN

        if (mahaSq > chi2Gate2D) {
            return predictedAtObs to GateDecision(
                accepted = false,
                rejectionReason = "MAHALANOBIS_SPIKE_REJECTED",
                ageNs = ageNs,
                mahalanobisSq = mahaSq
            )
        }

        val kE = horizVarEn[0] / sE
        val kN = horizVarEn[1] / sN
        val updatedPos = doubleArrayOf(
            predictedAtObs.positionEnu[0] + kE * innovE,
            predictedAtObs.positionEnu[1] + kN * innovN,
            predictedAtObs.positionEnu[2]
        )

        val courseSuppressed = candidate.speedMps == null || candidate.speedMps < minCourseSpeedMps
        val updatedVel = if (!courseSuppressed && candidate.courseRad != null && candidate.speedMps != null) {
            val vE = candidate.speedMps * sin(candidate.courseRad)
            val vN = candidate.speedMps * cos(candidate.courseRad)
            doubleArrayOf(
                0.5 * (predictedAtObs.velocityEnu[0] + vE),
                0.5 * (predictedAtObs.velocityEnu[1] + vN),
                predictedAtObs.velocityEnu[2]
            )
        } else {
            predictedAtObs.velocityEnu.copyOf()
        }

        return predictedAtObs.copy(
            positionEnu = updatedPos,
            velocityEnu = updatedVel
        ) to GateDecision(
            accepted = true,
            rejectionReason = null,
            ageNs = ageNs,
            mahalanobisSq = mahaSq,
            courseSuppressed = courseSuppressed
        )
    }
}
