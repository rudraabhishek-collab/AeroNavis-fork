package com.aeronavis.core.navigation.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadHypothesisScorerTest {

    @Test
    fun `stacked road retains both credible hypotheses and flags ambiguity`() {
        val scorer = RoadHypothesisScorer()
        val result = scorer.score(
            candidates = listOf(
                RoadSegmentCandidate("flyover-upper", distanceM = 2.0, headingDiffRad = 0.05, reachableFromPrevious = true, isOneWayCompatible = true),
                RoadSegmentCandidate("surface-lower", distanceM = 2.5, headingDiffRad = 0.05, reachableFromPrevious = true, isOneWayCompatible = true)
            ),
            poseRadius95M = 10.0
        )
        assertTrue(result.isAmbiguous)
        assertEquals(2, result.hypotheses.size)
        assertTrue(result.rawPoseUnmodified)
    }

    @Test
    fun `unreachable segment is rejected and missing road yields unmatched`() {
        val scorer = RoadHypothesisScorer()
        val result = scorer.score(
            candidates = listOf(
                RoadSegmentCandidate("unreachable-ramp", distanceM = 1.0, headingDiffRad = 0.0, reachableFromPrevious = false, isOneWayCompatible = true)
            ),
            poseRadius95M = 10.0
        )
        assertEquals(1, result.hypotheses.size)
        assertTrue(result.hypotheses.first().isUnmatched)
    }
}
