package com.aeronavis.core.navigation.matching

data class RoadSegmentCandidate(
    val segmentId: String,
    val distanceM: Double,
    val headingDiffRad: Double,
    val reachableFromPrevious: Boolean,
    val isOneWayCompatible: Boolean
)

data class RoadHypothesis(
    val segmentId: String?,
    val score: Double,
    val isUnmatched: Boolean = false
)

data class MatchingResult(
    val hypotheses: List<RoadHypothesis>,
    val isAmbiguous: Boolean,
    val rawPoseUnmodified: Boolean = true
)
