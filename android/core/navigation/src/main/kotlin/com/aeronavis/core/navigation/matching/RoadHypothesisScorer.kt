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
        val credible = candidates
            .filter { it.reachableFromPrevious != false && it.isOneWayCompatible != false &&
                poseRadius95M.isFinite() && poseRadius95M >= 0 && it.distanceM in 0.0..normRadius &&
                it.headingDiffRad?.isFinite() != false }
            .map { c ->
                val cost = (c.distanceM / normRadius) + headingWeight * (c.headingDiffRad?.let { abs(it) } ?: Math.PI / 2)
                RoadHypothesis(segmentId = c.segmentId, score = cost, isUnmatched = false, candidate = c)
            }
            .sortedBy { it.score }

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
