package com.aeronavis.core.maps.router

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalCarRouterTest {

    private val router = LocalCarRouter(
        nodes = setOf("A", "B", "C", "D", "ISOLATED"),
        edges = listOf(
            GraphEdge("A", "B", 100.0),
            GraphEdge("B", "C", 100.0), // banned after A->B
            GraphEdge("B", "D", 150.0),
            GraphEdge("D", "C", 150.0)
        ),
        bannedTurns = setOf("A->B" to "B->C")
    )

    @Test
    fun `prohibited turn restriction is never returned`() {
        val res = router.submitRequest(RouteRequest("trip-1", 1L, "v1", "A", "C"))
        assertEquals(RouteStatus.SUCCESS, res.status)
        assertEquals(listOf("A", "B", "D", "C"), res.geometryNodes)
        assertEquals(400.0, res.totalDistanceM, 1e-6)
    }

    @Test
    fun `superseded request is cancelled and only latest succeeds`() {
        val latest = router.submitRequest(RouteRequest("trip-2", 2L, "v1", "A", "D"))
        val stale = router.submitRequest(RouteRequest("trip-2", 1L, "v1", "A", "C"))
        assertEquals(RouteStatus.SUCCESS, latest.status)
        assertEquals(RouteStatus.SUPERSEDED_CANCELLED, stale.status)
    }

    @Test
    fun `disconnected destination returns DISCONNECTED without invented segment`() {
        val res = router.submitRequest(RouteRequest("trip-3", 1L, "v1", "A", "ISOLATED"))
        assertEquals(RouteStatus.DISCONNECTED, res.status)
        assertEquals(emptyList<Maneuver>(), res.maneuvers)
    }
}
