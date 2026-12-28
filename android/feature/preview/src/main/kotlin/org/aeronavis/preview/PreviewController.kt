package org.aeronavis.preview

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.aeronavis.maps.search.LocalSearch
import org.aeronavis.maps.search.LookupState
import org.aeronavis.maps.search.Place
import org.aeronavis.maps.search.Point
import org.aeronavis.maps.search.Rejection
import org.aeronavis.maps.search.Results
import org.aeronavis.maps.search.SearchSession
import org.aeronavis.maps.search.Selection
import org.aeronavis.storage.regions.Snapshot
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class GraphEdgeSpec(val from: String, val to: String, val distanceM: Double)

/**
 * Pure-JVM offline route planner mirroring LocalCarRouter semantics for unit tests
 * and hosts without the Android SDK. Android debug hosts wrap LocalCarRouter directly.
 */
class OfflineGraphPlanner(
    private val nodes: Set<String>,
    edges: List<GraphEdgeSpec>,
    private val bannedTurns: Set<Pair<String, String>> = emptySet(),
    private val beforeStep: suspend (RoutePlanRequest) -> Unit = {}
) : RoutePlanner {
    private val adj = edges.groupBy { it.from }
    private val latestByTrip = ConcurrentHashMap<String, Long>()

    override suspend fun calculate(request: RoutePlanRequest): RoutePlanResponse {
        latestByTrip.merge(request.tripId, request.requestId) { old, new -> maxOf(old, new) }
        beforeStep(request)
        if (latestByTrip[request.tripId] != request.requestId) {
            return RoutePlanResponse(request.requestId, request.regionVersion, RouteOutcome.SUPERSEDED_CANCELLED)
        }
        if (request.startNode !in nodes || request.endNode !in nodes) {
            return RoutePlanResponse(request.requestId, request.regionVersion, RouteOutcome.OUTSIDE_COVERAGE)
        }

        val dist = HashMap<String, Double>()
        val prev = HashMap<String, String?>()
        val pq = PriorityQueue<Pair<String, Double>>(compareBy { it.second })
        dist[request.startNode] = 0.0
        prev[request.startNode] = null
        pq.add(request.startNode to 0.0)

        while (pq.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (latestByTrip[request.tripId] != request.requestId) {
                return RoutePlanResponse(request.requestId, request.regionVersion, RouteOutcome.SUPERSEDED_CANCELLED)
            }
            val (u, d) = pq.poll()!!
            if (d > (dist[u] ?: Double.POSITIVE_INFINITY)) continue
            if (u == request.endNode) break
            for (edge in adj[u].orEmpty()) {
                val p = prev[u]
                if (p != null && ("$p->$u" to "${edge.from}->${edge.to}") in bannedTurns) continue
                val nd = d + edge.distanceM
                if (nd < (dist[edge.to] ?: Double.POSITIVE_INFINITY)) {
                    dist[edge.to] = nd
                    prev[edge.to] = u
                    pq.add(edge.to to nd)
                }
            }
        }

        if (request.endNode !in dist) {
            return RoutePlanResponse(request.requestId, request.regionVersion, RouteOutcome.DISCONNECTED)
        }

        val path = mutableListOf<String>()
        var cur: String? = request.endNode
        while (cur != null) {
            path.add(cur)
            cur = prev[cur]
        }
        path.reverse()

        val maneuvers = path.zipWithNext { from, to ->
            val edgeDist = adj[from]?.first { it.to == to }?.distanceM ?: 0.0
            PreviewManeuver("Proceed from $from to $to", edgeDist, from, to)
        }

        return RoutePlanResponse(
            requestId = request.requestId,
            regionVersion = request.regionVersion,
            outcome = RouteOutcome.SUCCESS,
            totalDistanceM = dist[request.endNode] ?: 0.0,
            maneuvers = maneuvers,
            geometryNodes = path
        )
    }
}

/**
 * Coordinates local search (#32) and region-bound car routing (#33) on one pinned #31 snapshot.
 * Manual preview works without location permission or network access. Live guidance always
 * passes through [requestStartGuidance] and cannot be authorized by a manual start point.
 */
class PreviewController(
    private val scope: CoroutineScope,
    private val snapshot: Snapshot,
    private val search: LocalSearch,
    private val planner: RoutePlanner,
    private val credits: String,
    private val coverageRings: List<List<Point>> = emptyList(),
    private val nodePoints: Map<String, Point> = emptyMap(),
    private val placeNodes: Map<String, String> = emptyMap(),
    private val tripId: String = "manual-preview"
) : AutoCloseable {
    private val searchSession = SearchSession(scope, search)
    private val routeRequestSeq = AtomicLong(0L)
    private var pendingRoute: Job? = null
    private var closed = false

    private val current = MutableStateFlow(
        PreviewState(
            regionId = snapshot.region,
            regionVersion = snapshot.version,
            manifestDigest = snapshot.manifestDigest,
            credits = credits,
            coverageRings = coverageRings,
            nodePoints = nodePoints
        )
    )
    val state = current.asStateFlow()

    private val searchObserver: Job = scope.launch {
        searchSession.state.collect { lookup ->
            when (lookup) {
                LookupState.Idle -> Unit
                is LookupState.Loading -> current.update {
                    it.copy(searchLoading = true, searchUnavailable = null)
                }
                is LookupState.Complete -> current.update { prev ->
                    when (val res = lookup.results) {
                        Results.Empty -> prev.copy(
                            searchLoading = false,
                            searchResults = emptyList(),
                            searchEmpty = prev.query.isNotBlank(),
                            searchUnavailable = null
                        )
                        Results.MissingIndex -> prev.copy(
                            searchLoading = false,
                            searchResults = emptyList(),
                            searchEmpty = false,
                            searchUnavailable = "Local search index is missing from this region pack."
                        )
                        Results.InvalidIndex -> prev.copy(
                            searchLoading = false,
                            searchResults = emptyList(),
                            searchEmpty = false,
                            searchUnavailable = "Local search index could not be verified."
                        )
                        is Results.Matches -> prev.copy(
                            searchLoading = false,
                            searchResults = res.places,
                            searchEmpty = false,
                            searchUnavailable = null
                        )
                    }
                }
            }
        }
    }

    fun submitQuery(query: String): Long {
        check(!closed)
        current.update { it.copy(query = query, guidanceGate = null) }
        return searchSession.submit(query)
    }

    fun selectManualStart(point: Point, label: String = "Manual start", nodeId: String? = null): Boolean {
        check(!closed)
        return when (val sel = search.validate(point)) {
            is Selection.Rejected -> {
                current.update {
                    it.copy(
                        errorTitle = "Manual start unavailable",
                        errorExplanation = sel.reason.explanation,
                        guidanceGate = null
                    )
                }
                false
            }
            is Selection.Accepted -> {
                val resolvedNode = nodeId ?: nearestNode(sel.point)
                val endpoint = PreviewEndpoint(
                    label = label,
                    locality = "Manual pin (not live GPS)",
                    point = sel.point,
                    nodeId = resolvedNode,
                    placeId = null,
                    isManualStart = true,
                    manifestDigest = sel.manifestDigest
                )
                pendingRoute?.cancel()
                routeRequestSeq.incrementAndGet()
                current.update {
                    it.copy(
                        routePhase = PreviewPhase.EMPTY,
                        route = null,
                        manualStart = endpoint,
                        errorTitle = null,
                        errorExplanation = null,
                        guidanceGate = null,
                        guidanceAuthorized = false
                    )
                }
                true
            }
        }
    }

    fun selectDestinationPlace(place: Place): Boolean {
        check(!closed)
        return when (val sel = search.select(place.id)) {
            is Selection.Rejected -> {
                rejectDestination(sel.reason)
                false
            }
            is Selection.Accepted -> {
                val endpoint = PreviewEndpoint(
                    label = place.displayText,
                    locality = place.locality,
                    point = sel.point,
                    nodeId = placeNodes[place.id.key] ?: nearestNode(sel.point),
                    placeId = place.id,
                    isManualStart = false,
                    manifestDigest = sel.manifestDigest
                )
                acceptDestination(endpoint)
                true
            }
        }
    }

    fun dropDestinationPin(point: Point, label: String = "Dropped pin", nodeId: String? = null): Boolean {
        check(!closed)
        return when (val sel = search.validate(point)) {
            is Selection.Rejected -> {
                rejectDestination(sel.reason)
                false
            }
            is Selection.Accepted -> {
                val endpoint = PreviewEndpoint(
                    label = label,
                    locality = "Dropped pin",
                    point = sel.point,
                    nodeId = nodeId ?: nearestNode(sel.point),
                    placeId = null,
                    isManualStart = false,
                    manifestDigest = sel.manifestDigest
                )
                acceptDestination(endpoint)
                true
            }
        }
    }

    private fun acceptDestination(endpoint: PreviewEndpoint) {
        // Cancel any stale in-flight route for the previous destination immediately.
        pendingRoute?.cancel()
        routeRequestSeq.incrementAndGet()
        current.update {
            it.copy(
                routePhase = PreviewPhase.EMPTY,
                route = null,
                destination = endpoint,
                errorTitle = null,
                errorExplanation = null,
                guidanceGate = null,
                guidanceAuthorized = false
            )
        }
    }

    private fun rejectDestination(reason: Rejection) {
        // Cancel stale route work but preserve accepted manualStart and last valid route.
        pendingRoute?.cancel()
        routeRequestSeq.incrementAndGet()
        current.update {
            it.copy(
                errorTitle = "Destination cannot be routed",
                errorExplanation = reason.explanation,
                guidanceGate = null
            )
        }
    }

    /** Compute a route preview offline without requesting location permission. */
    fun requestRoutePreview(): Long? {
        check(!closed)
        val snap = current.value
        val start = snap.manualStart
        val dest = snap.destination
        if (start == null || dest == null) {
            current.update {
                it.copy(
                    routePhase = PreviewPhase.FAILED,
                    errorTitle = "Select start and destination",
                    errorExplanation = "Choose a manual start point and a valid destination inside the installed region."
                )
            }
            return null
        }
        if (start.manifestDigest != snapshot.manifestDigest || dest.manifestDigest != snapshot.manifestDigest) {
            current.update {
                it.copy(
                    routePhase = PreviewPhase.FAILED,
                    errorTitle = "Region changed",
                    errorExplanation = Rejection.STALE_PLACE.explanation
                )
            }
            return null
        }
        val startNode = start.nodeId
        val endNode = dest.nodeId
        if (startNode == null || endNode == null) {
            current.update {
                it.copy(
                    routePhase = PreviewPhase.FAILED,
                    errorTitle = "No routable road nearby",
                    errorExplanation = "This selection is inside coverage but not linked to a road node in this pack. Try a different pin."
                )
            }
            return null
        }

        val reqId = routeRequestSeq.incrementAndGet()
        pendingRoute?.cancel()
        current.update {
            it.copy(
                routePhase = PreviewPhase.LOADING,
                errorTitle = null,
                errorExplanation = null,
                guidanceGate = null,
                guidanceAuthorized = false
            )
        }

        val request = RoutePlanRequest(
            tripId = tripId,
            requestId = reqId,
            regionVersion = snapshot.version,
            startNode = startNode,
            endNode = endNode
        )

        pendingRoute = scope.launch(Dispatchers.Default) {
            val response = try {
                planner.calculate(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RoutePlanResponse(reqId, snapshot.version, RouteOutcome.DISCONNECTED)
            }

            if (!isActive || closed) return@launch
            if (response.requestId != routeRequestSeq.get()) return@launch
            if (response.outcome == RouteOutcome.SUPERSEDED_CANCELLED) return@launch
            if (response.regionVersion != snapshot.version) {
                current.update {
                    it.copy(
                        routePhase = PreviewPhase.FAILED,
                        errorTitle = "Route version mismatch",
                        errorExplanation = "The returned route did not match pinned region ${snapshot.version}. Reopen preview."
                    )
                }
                return@launch
            }

            when (response.outcome) {
                RouteOutcome.SUCCESS -> current.update {
                    it.copy(
                        routePhase = PreviewPhase.READY,
                        route = RoutePreview(
                            regionId = snapshot.region,
                            regionVersion = snapshot.version,
                            manifestDigest = snapshot.manifestDigest,
                            requestId = reqId,
                            totalDistanceM = response.totalDistanceM,
                            maneuvers = response.maneuvers,
                            geometryNodes = response.geometryNodes,
                            credits = credits
                        ),
                        errorTitle = null,
                        errorExplanation = null
                    )
                }
                RouteOutcome.OUTSIDE_COVERAGE -> current.update {
                    it.copy(
                        routePhase = PreviewPhase.FAILED,
                        errorTitle = "Outside installed region",
                        errorExplanation = Rejection.OUTSIDE_COVERAGE.explanation
                    )
                }
                RouteOutcome.DISCONNECTED -> current.update {
                    it.copy(
                        routePhase = PreviewPhase.FAILED,
                        errorTitle = "No connected road route",
                        errorExplanation = "These points cannot be connected by legal car turns in the installed offline road network."
                    )
                }
                RouteOutcome.STALE_REGION -> current.update {
                    it.copy(
                        routePhase = PreviewPhase.FAILED,
                        errorTitle = "Region changed",
                        errorExplanation = Rejection.STALE_PLACE.explanation
                    )
                }
                RouteOutcome.NO_ROUTE_NODE -> current.update {
                    it.copy(
                        routePhase = PreviewPhase.FAILED,
                        errorTitle = "No routable road nearby",
                        errorExplanation = "Drop a pin closer to a mapped road in this region."
                    )
                }
                RouteOutcome.SUPERSEDED_CANCELLED -> Unit
            }
        }
        return reqId
    }

    /**
     * Separate gate for starting live guidance. A manual start point never satisfies
     * live location requirements.
     */
    fun requestStartGuidance(access: LocationRequirement): GuidanceGate {
        check(!closed)
        val snap = current.value
        val gate = when {
            snap.route == null || snap.routePhase != PreviewPhase.READY -> GuidanceGate.Blocked(
                title = "Preview a valid route first",
                explanation = "Live guidance needs a verified route from the installed offline region."
            )
            access == LocationRequirement.DENIED -> GuidanceGate.Blocked(
                title = "Precise location required",
                explanation = "Live guidance needs precise location permission. Your offline route preview stays available without it.",
                needsPermission = true
            )
            access == LocationRequirement.APPROXIMATE -> GuidanceGate.Blocked(
                title = "Precise location required",
                explanation = "Approximate location is not accurate enough for turn-by-turn guidance. Switch to precise location or keep using preview.",
                needsPermission = true
            )
            access == LocationRequirement.DISABLED -> GuidanceGate.Blocked(
                title = "Turn on location services",
                explanation = "Device location is disabled. Enable GPS/location services to start live guidance.",
                needsLocationEnabled = true
            )
            access == LocationRequirement.READY_NO_LIVE_FIX -> GuidanceGate.Blocked(
                title = "Waiting for live car position",
                explanation = "A manual start point is for preview only and cannot authorize live guidance.",
                needsLiveFix = true
            )
            else -> GuidanceGate.Allowed
        }
        current.update {
            it.copy(
                guidanceGate = gate,
                guidanceAuthorized = gate is GuidanceGate.Allowed
            )
        }
        return gate
    }

    fun dismissGuidanceGate() {
        current.update { it.copy(guidanceGate = null) }
    }

    fun saveState(): SavedPreviewState {
        val snap = current.value
        return SavedPreviewState(
            manifestDigest = snapshot.manifestDigest,
            query = snap.query,
            manualStart = snap.manualStart,
            destination = snap.destination
        )
    }

    /** Restore across rotation only if the pinned manifest digest still matches. */
    fun restore(saved: SavedPreviewState): Boolean {
        if (saved.manifestDigest != snapshot.manifestDigest) return false
        current.update {
            it.copy(
                query = saved.query,
                manualStart = saved.manualStart?.takeIf { ep -> ep.manifestDigest == snapshot.manifestDigest },
                destination = saved.destination?.takeIf { ep -> ep.manifestDigest == snapshot.manifestDigest },
                guidanceAuthorized = false,
                guidanceGate = null
            )
        }
        return true
    }

    private fun nearestNode(point: Point): String? {
        if (nodePoints.isEmpty()) return null
        return nodePoints.minByOrNull { (_, p) ->
            val dlng = p.longitude - point.longitude
            val dlat = p.latitude - point.latitude
            dlng * dlng + dlat * dlat
        }?.key
    }

    override fun close() {
        closed = true
        pendingRoute?.cancel()
        searchObserver.cancel()
        searchSession.close()
    }
}
