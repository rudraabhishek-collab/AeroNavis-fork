package com.aeronavis.core.maps.router

import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline car router respecting one-way edges, turn restrictions, and
 * atomic request-ID cancellation so obsolete routes never reach the active trip.
 */
class LocalCarRouter(
    private val nodes: Set<String>,
    edges: List<GraphEdge>,
    private val bannedTurns: Set<Pair<String, String>> = emptySet() // banned (prev->curr, curr->next) via "prev->curr->next" or edge pair
) {
    private val adj: Map<String, List<GraphEdge>> = edges.groupBy { it.from }
    private val latestRequestByTrip = ConcurrentHashMap<String, Long>()

    fun submitRequest(request: RouteRequest): RouteResult {
        latestRequestByTrip.merge(request.tripId, request.requestId) { old, new -> maxOf(old, new) }
        if (latestRequestByTrip[request.tripId] != request.requestId) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.SUPERSEDED_CANCELLED)
        }

        if (request.startNode !in nodes || request.endNode !in nodes) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.OUTSIDE_COVERAGE)
        }

        val dist = HashMap<String, Double>()
        val prev = HashMap<String, String?>()
        val pq = PriorityQueue<Pair<String, Double>>(compareBy { it.second })

        dist[request.startNode] = 0.0
        prev[request.startNode] = null
        pq.add(request.startNode to 0.0)

        while (pq.isNotEmpty()) {
            if (latestRequestByTrip[request.tripId] != request.requestId) {
                return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.SUPERSEDED_CANCELLED)
            }
            val (u, d) = pq.poll()!!
            if (d > (dist[u] ?: Double.POSITIVE_INFINITY)) continue
            if (u == request.endNode) break

            for (edge in adj[u].orEmpty()) {
                val p = prev[u]
                if (p != null && ("$p->$u" to "${edge.from}->${edge.to}") in bannedTurns) {
                    continue
                }
                val nd = d + edge.distanceM
                if (nd < (dist[edge.to] ?: Double.POSITIVE_INFINITY)) {
                    dist[edge.to] = nd
                    prev[edge.to] = u
                    pq.add(edge.to to nd)
                }
            }
        }

        if (request.endNode !in dist) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.DISCONNECTED)
        }

        val path = mutableListOf<String>()
        var cur: String? = request.endNode
        while (cur != null) {
            path.add(cur)
            cur = prev[cur]
        }
        path.reverse()

        val maneuvers = mutableListOf<Maneuver>()
        for (i in 0 until path.size - 1) {
            val from = path[i]
            val to = path[i + 1]
            val edgeDist = adj[from]?.first { it.to == to }?.distanceM ?: 0.0
            maneuvers.add(Maneuver("Proceed from $from to $to", edgeDist, from, to))
        }

        return RouteResult(
            tripId = request.tripId,
            requestId = request.requestId,
            regionVersion = request.regionVersion,
            status = RouteStatus.SUCCESS,
            maneuvers = maneuvers,
            totalDistanceM = dist[request.endNode] ?: 0.0,
            geometryNodes = path
        )
    }
}
