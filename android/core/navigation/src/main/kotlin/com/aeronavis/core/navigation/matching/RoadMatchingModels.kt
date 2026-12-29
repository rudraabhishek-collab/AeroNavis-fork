package com.aeronavis.core.navigation.matching

data class RoadSegmentCandidate(
    val segmentId: String,
    val distanceM: Double,
    val headingDiffRad: Double? = null,
    val reachableFromPrevious: Boolean? = null,
    val isOneWayCompatible: Boolean? = null,
    val toNode: String? = null,
    val fraction: Double = 0.0
)

data class RoadHypothesis(
    val segmentId: String?,
    val score: Double,
    val isUnmatched: Boolean = false,
    val candidate: RoadSegmentCandidate? = null
)

data class MatchingResult(
    val hypotheses: List<RoadHypothesis>,
    val isAmbiguous: Boolean,
    val rawPoseUnmodified: Boolean = true
)

/** Local east/north metres. Course is clockwise from north, absent at low speed. */
fun projectRoad(from: String, to: String, east: Double, north: Double, endEast: Double,
                endNorth: Double, x: Double, y: Double, course: Double?): RoadSegmentCandidate? {
    val dx = endEast - east
    val dy = endNorth - north
    val length2 = dx*dx + dy*dy
    if (!length2.isFinite() || length2 <= 0) return null
    val fraction = ((x-east)*dx + (y-north)*dy) / length2
    if (!fraction.isFinite() || fraction <= 0 || fraction >= 1) return null
    val distance = kotlin.math.hypot(x-east-fraction*dx,y-north-fraction*dy)
    val angle = course?.let {
        val delta = it - kotlin.math.atan2(dx,dy)
        kotlin.math.atan2(kotlin.math.sin(delta),kotlin.math.cos(delta))
    }
    return RoadSegmentCandidate(from,distance,angle,isOneWayCompatible = angle?.let {
        kotlin.math.abs(it) < Math.PI/2
    }, toNode = to, fraction = fraction)
}
