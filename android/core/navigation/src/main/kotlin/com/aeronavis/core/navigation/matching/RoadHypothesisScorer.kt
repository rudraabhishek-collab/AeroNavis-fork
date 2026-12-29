package com.aeronavis.core.navigation.matching

import kotlin.math.abs
import kotlin.math.max

/**
 * Scores competing road hypotheses without forced snapping.
 * Never modifies estimator filter state.
 */
class RoadHypothesisScorer(
    private val ambiguityMargin: Double = 0.35,
    private val headingWeight: Double = 0.5
) {
    fun score(
        candidates: List<RoadSegmentCandidate>,
        poseRadius95M: Double
    ): MatchingResult {
        val normRadius = max(poseRadius95M, 1.0)
        val eligible = candidates.filter { c ->
            val edge = c.toNode
            val projectionValid = if (edge == null) c.fraction == 0.0 else
                edge.isNotBlank() && edge != c.segmentId && c.fraction > 0.0 && c.fraction < 1.0
            c.segmentId.isNotBlank() && projectionValid &&
                c.reachableFromPrevious != false && c.isOneWayCompatible != false &&
                poseRadius95M.isFinite() && poseRadius95M >= 0 && c.distanceM in 0.0..normRadius &&
                c.headingDiffRad?.let { abs(it) <= Math.PI } != false
        }
        // A junction has no single heading. Missing course evidence cannot decide a fork.
        val compareCourse = eligible.all { it.headingDiffRad != null }
        val credible = eligible.map { c ->
            val angularCost = if (compareCourse) headingWeight * abs(requireNotNull(c.headingDiffRad)) else 0.0
            RoadHypothesis(c.segmentId, c.distanceM / normRadius + angularCost, false, c)
        }.sortedBy { it.score }

        if (credible.isEmpty()) {
            return MatchingResult(
                hypotheses = listOf(RoadHypothesis(segmentId = null, score = Double.POSITIVE_INFINITY, isUnmatched = true)),
                isAmbiguous = false,
                rawPoseUnmodified = true
            )
        }

        val bestScore = credible.first().score
        val retained = credible.filter { it.score - bestScore <= ambiguityMargin }
        return MatchingResult(
            hypotheses = retained,
            isAmbiguous = retained.size > 1,
            rawPoseUnmodified = true
        )
    }
}
