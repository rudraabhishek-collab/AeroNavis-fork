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
    private val adj: Map<String, List<GraphEdge>> = edges.onEach { require(it.from in nodes && it.to in nodes && it.distanceM.isFinite() && it.distanceM >= 0) }.filter { it.carAllowed }.groupBy { it.from }
    private val latestRequestByTrip = ConcurrentHashMap<String, Long>()

    fun submitRequest(request: RouteRequest): RouteResult {
        latestRequestByTrip.merge(request.tripId, request.requestId) { old, new -> maxOf(old, new) }
        if (latestRequestByTrip[request.tripId] != request.requestId) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.SUPERSEDED_CANCELLED)
        }

        if (request.startNode !in nodes || request.endNode !in nodes) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.OUTSIDE_COVERAGE)
        }

        // Turn legality depends on the incoming directed edge, not just the junction.
        data class Arrival(val node: String, val via: GraphEdge?)
        val start = Arrival(request.startNode, null)
        val dist = hashMapOf(start to 0.0)
        val prev = HashMap<Arrival, Arrival>()
        val pq = PriorityQueue<Pair<Arrival, Double>>(compareBy { it.second })
        pq.add(start to 0.0)
        var end: Arrival? = null
        while (pq.isNotEmpty()) {
            if (latestRequestByTrip[request.tripId] != request.requestId)
                return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.SUPERSEDED_CANCELLED)
            val (u, d) = pq.remove()
            if (d != dist[u]) continue
            if (u.node == request.endNode) {
                end = u
                break
            }
            for (edge in adj[u.node].orEmpty()) {
                val incoming = u.via
                if (incoming != null && ("${incoming.from}->${u.node}" to "${edge.from}->${edge.to}") in bannedTurns) continue
                val next = Arrival(edge.to, edge)
                val cost = d + edge.distanceM
                if (cost < (dist[next] ?: Double.POSITIVE_INFINITY)) {
                    dist[next] = cost
                    prev[next] = u
                    pq.add(next to cost)
                }
            }
        }
        val goal = end ?: return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.DISCONNECTED)
        val arrivals = generateSequence(goal) { prev[it] }.toList().asReversed()
        val path = arrivals.map { it.node }
        val maneuvers = arrivals.mapNotNull { it.via }.map {
            Maneuver("Proceed from ${it.from} to ${it.to}", it.distanceM, it.from, it.to)
        }
        return RouteResult(
            tripId = request.tripId,
            requestId = request.requestId,
            regionVersion = request.regionVersion,
            status = RouteStatus.SUCCESS,
            maneuvers = maneuvers,
            totalDistanceM = dist.getValue(goal),
            geometryNodes = path
        )
    }
}
