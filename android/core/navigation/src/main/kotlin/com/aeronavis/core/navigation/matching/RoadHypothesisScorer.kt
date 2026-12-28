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
            .filter { it.reachableFromPrevious && it.isOneWayCompatible && it.distanceM <= normRadius }
            .map { c ->
                val cost = (c.distanceM / normRadius) + headingWeight * abs(c.headingDiffRad)
                RoadHypothesis(segmentId = c.segmentId, score = cost, isUnmatched = false)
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
