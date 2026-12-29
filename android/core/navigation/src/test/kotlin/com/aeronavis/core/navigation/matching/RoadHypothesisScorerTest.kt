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

    @Test fun directedProjectionAndMissingCourse() {
        fun edge(from: Double,to: Double,heading: Double?) =
            requireNotNull(projectRoad("A","B",from,0.0,to,0.0,50.0,1.0,heading))
        val east = edge(0.0,100.0,Math.PI/2)
        assertEquals(0.5,east.fraction,1e-12)
        assertEquals(1.0,east.distanceM,1e-12)
        val scorer = RoadHypothesisScorer()
        assertEquals(east,scorer.score(listOf(east,edge(100.0,0.0,Math.PI/2)),5.0).hypotheses.single().candidate)
        assertTrue(scorer.score(listOf(edge(0.0,100.0,null),edge(100.0,0.0,null)),5.0).isAmbiguous)
    }

    @Test fun unknownCourseCannotBreakATieAtAnIntersection() {
        val node = RoadSegmentCandidate("junction", 0.0)
        val flyover = RoadSegmentCandidate("upper", 1.0, headingDiffRad = 0.0)
        assertTrue(RoadHypothesisScorer().score(listOf(node, flyover), 8.0).isAmbiguous)
    }

    @Test fun invalidProjectionCannotBeSelected() {
        val edge = RoadSegmentCandidate("a", 0.0, toNode = "b", fraction = Double.NaN)
        assertTrue(RoadHypothesisScorer().score(listOf(edge), 5.0).hypotheses.single().isUnmatched)
    }
}
