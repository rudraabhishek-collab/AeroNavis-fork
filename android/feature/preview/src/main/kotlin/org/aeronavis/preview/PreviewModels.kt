package org.aeronavis.preview

import org.aeronavis.maps.search.Place
import org.aeronavis.maps.search.PlaceId
import org.aeronavis.maps.search.Point

enum class PreviewPhase { EMPTY, LOADING, READY, FAILED }

enum class RouteOutcome {
    SUCCESS,
    OUTSIDE_COVERAGE,
    DISCONNECTED,
    SUPERSEDED_CANCELLED,
    STALE_REGION,
    NO_ROUTE_NODE
}

/**
 * Location readiness reported by the host when the driver taps "Start guidance".
 * Manual start points never authorize live guidance on their own.
 */
enum class LocationRequirement {
    DENIED,
    APPROXIMATE,
    DISABLED,
    READY_NO_LIVE_FIX,
    READY_WITH_LIVE_FIX
}

sealed interface GuidanceGate {
    data object Allowed : GuidanceGate
    data class Blocked(
        val title: String,
        val explanation: String,
        val needsPermission: Boolean = false,
        val needsLocationEnabled: Boolean = false,
        val needsLiveFix: Boolean = false
    ) : GuidanceGate
}

data class PreviewEndpoint(
    val label: String,
    val locality: String,
    val point: Point,
    val nodeId: String?,
    val placeId: PlaceId?,
    val isManualStart: Boolean,
    val manifestDigest: String
)

data class PreviewManeuver(
    val instruction: String,
    val distanceM: Double,
    val fromNode: String,
    val toNode: String
)

data class RoutePreview(
    val regionId: String,
    val regionVersion: String,
    val manifestDigest: String,
    val requestId: Long,
    val totalDistanceM: Double,
    val maneuvers: List<PreviewManeuver>,
    val geometryNodes: List<String>,
    val credits: String
)

data class RoutePlanRequest(
    val tripId: String,
    val requestId: Long,
    val regionVersion: String,
    val startNode: String,
    val endNode: String
)

data class RoutePlanResponse(
    val requestId: Long,
    val regionVersion: String,
    val outcome: RouteOutcome,
    val totalDistanceM: Double = 0.0,
    val maneuvers: List<PreviewManeuver> = emptyList(),
    val geometryNodes: List<String> = emptyList()
)

fun interface RoutePlanner {
    suspend fun calculate(request: RoutePlanRequest): RoutePlanResponse
}

/** Rotation/recreation snapshot. Never log queries or coordinates. */
data class SavedPreviewState(
    val manifestDigest: String,
    val query: String = "",
    val manualStart: PreviewEndpoint? = null,
    val destination: PreviewEndpoint? = null
)

data class PreviewState(
    val regionId: String = "",
    val regionVersion: String = "",
    val manifestDigest: String = "",
    val credits: String = "",
    val query: String = "",
    val searchLoading: Boolean = false,
    val searchResults: List<Place> = emptyList(),
    val searchEmpty: Boolean = false,
    val searchUnavailable: String? = null,
    val manualStart: PreviewEndpoint? = null,
    val destination: PreviewEndpoint? = null,
    val routePhase: PreviewPhase = PreviewPhase.EMPTY,
    val route: RoutePreview? = null,
    val errorTitle: String? = null,
    val errorExplanation: String? = null,
    val guidanceGate: GuidanceGate? = null,
    val guidanceAuthorized: Boolean = false,
    val coverageRings: List<List<Point>> = emptyList(),
    val nodePoints: Map<String, Point> = emptyMap()
) {
    val hasAmbiguousResults: Boolean
        get() = searchResults.size > 1 &&
            searchResults.groupBy { it.displayText.lowercase() }.any { it.value.size > 1 }
    val canPreviewRoute: Boolean
        get() = manualStart != null && destination != null && routePhase != PreviewPhase.LOADING
}
