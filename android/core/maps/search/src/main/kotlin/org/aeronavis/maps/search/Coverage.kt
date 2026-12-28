package org.aeronavis.maps.search

import com.google.gson.JsonArray
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** WGS84, longitude first, matching the trip contract. */
data class Point(val longitude: Double, val latitude: Double) {
    internal val valid get() = longitude in -180.0..180.0 && latitude in -90.0..90.0

    override fun toString() = "Point(redacted)"

    internal companion object {
        fun parse(pair: JsonArray): Point {
            require(pair.size() == 2 && pair.all { it.isJsonPrimitive && it.asJsonPrimitive.isNumber })
            return Point(pair[0].asDouble, pair[1].asDouble).also { require(it.valid) }
        }
    }
}

/** Local pilot polygons with an inclusive exterior and excluded holes (including their edges). */
internal class Coverage(polygon: JsonArray) {
    private val rings = polygon.map { ring ->
        val points = ring.asJsonArray.map { Point.parse(it.asJsonArray) }
        require(points.size >= 4 && points.first() == points.last() && points.distinct().size >= 3)
        require(points.zipWithNext().all { (a, b) -> abs(a.longitude - b.longitude) < 180 })
        require(points.zipWithNext().sumOf { (a, b) ->
            (a.longitude - points.first().longitude) * (b.latitude - points.first().latitude) -
                (b.longitude - points.first().longitude) * (a.latitude - points.first().latitude)
        } != 0.0)
        points
    }.also { require(it.isNotEmpty()) }

    fun contains(point: Point): Boolean =
        point.valid && inside(rings.first(), point) && (1 until rings.size).none { inside(rings[it], point) }

    private fun inside(ring: List<Point>, p: Point): Boolean {
        var odd = false
        for (i in 1 until ring.size) {
            val a = ring[i - 1]
            val b = ring[i]
            val dx = b.longitude - a.longitude
            val dy = b.latitude - a.latitude
            val cross = dx * (p.latitude - a.latitude) - dy * (p.longitude - a.longitude)
            if (abs(cross) <= 1e-12 * (abs(dx) + abs(dy)) &&
                p.longitude in min(a.longitude, b.longitude)..max(a.longitude, b.longitude) &&
                p.latitude in min(a.latitude, b.latitude)..max(a.latitude, b.latitude)
            ) return true
            // Half-open crossings count a vertex only once.
            if ((a.latitude > p.latitude) != (b.latitude > p.latitude) && (cross > 0) == (dy > 0)) {
                odd = !odd
            }
        }
        return odd
    }
}
