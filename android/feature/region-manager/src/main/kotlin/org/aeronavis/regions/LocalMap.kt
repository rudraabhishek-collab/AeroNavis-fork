package org.aeronavis.regions

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import org.aeronavis.storage.regions.checkPilot
import java.nio.file.Path
import java.time.LocalDate
import java.util.Locale
import kotlin.io.path.readText

data class XY(val x: Float, val y: Float)
data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun intersects(other: Bounds) = left < other.right && right > other.left &&
        top < other.bottom && bottom > other.top
}

class MissingLabels : IllegalArgumentException("Missing local map labels")

private fun JsonArray.point() = XY(get(0).asFloat, get(1).asFloat).also {
    require(it.x in 0f..1000f && it.y in 0f..600f)
}
private fun JsonArray.line() = map { it.asJsonArray.point() }.also { require(it.size >= 2) }
private fun JsonArray.bounds() = Bounds(get(0).asFloat, get(1).asFloat, get(2).asFloat, get(3).asFloat)
    .also { require(it.left < it.right && it.top < it.bottom) }

class Tile(val bounds: Bounds, private val content: String) {
    // The signed inventory contains inline vector tiles. No URI loader or remote fallback.
    val features by lazy {
        val data = JsonParser.parseString(content).asJsonObject
        val label = data["label"]?.asString?.takeIf { it.isNotBlank() } ?: throw MissingLabels()
        Features(label, data["position"].asJsonArray.point(), data["park"].asJsonArray.bounds(),
            data["roads"].asJsonArray.map { it.asJsonArray.line() })
    }
}

data class Features(val label: String, val position: XY, val park: Bounds, val roads: List<List<XY>>)

class LocalMap private constructor(
    val version: String, val date: LocalDate, val bytes: Long, val extent: String,
    val language: String, val credits: String, val tiles: List<Tile>,
    val water: List<XY>, val arterial: List<XY>
) {
    fun visible(view: Bounds) = tiles.filter { it.bounds.intersects(view) }.map { it.features }

    companion object {
        val full = Bounds(0f, 0f, 1000f, 600f)

        fun read(directory: Path): LocalMap {
            fun json(path: String) = JsonParser.parseString(directory.resolve(path).readText()).asJsonObject
            val manifest = json("manifest.json")
            val ring = manifest["coverage_polygon"].asJsonArray[0].asJsonArray.map { it.asJsonArray }
            val extent = String.format(Locale.ROOT, "%.3f–%.3f° N  ·  %.3f–%.3f° E",
                ring.minOf { it[1].asDouble }, ring.maxOf { it[1].asDouble },
                ring.minOf { it[0].asDouble }, ring.maxOf { it[0].asDouble })
            val data = json("tiles/region_tiles.json")
            val tiles = data["tiles"]?.asJsonArray?.map {
                val tile = it.asJsonObject
                Tile(tile["bounds"].asJsonArray.bounds(), tile["content"].asString)
            } ?: throw MissingLabels()
            if (tiles.isEmpty()) throw MissingLabels()
            return LocalMap(manifest["version"].asString, LocalDate.parse(manifest["source_date"].asString),
                manifest["expanded_size_bytes"].asLong, extent, data["language"].asString,
                directory.resolve("ATTRIBUTION.txt").readText().trim(), tiles,
                data["water"].asJsonArray.line(), data["arterial"].asJsonArray.line())
        }

        fun verify(directory: Path, region: String) {
            checkPilot(directory, region)
            val map = read(directory)
            val labels = map.visible(full)
            val places = JsonParser.parseString(directory.resolve("search/names.json").readText())
                .asJsonObject["places"].asJsonArray
            if (labels.isEmpty() || labels.none { tile ->
                    places.any { it.asJsonObject["name"].asString == tile.label }
                }) throw MissingLabels()
        }
    }
}
