package org.aeronavis.storage.regions

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Path
import kotlin.io.path.readText

/** Offline checks for the synthetic #23 format. Real engines must supply device checks. */
fun checkPilot(directory: Path, region: String) {
    fun json(file: String): JsonObject = JsonParser.parseString(directory.resolve(file).readText()).asJsonObject
    val tiles = json("tiles/region_tiles.json")
    require(tiles["region"].asString == region && tiles["type"].asString == "synthetic-vector-tiles")
    require(json("style/style.json")["version"].asInt == 8)
    require(directory.resolve("glyphs/NotoSans-Regular.pbf").toFile().length() > 0)
    require(directory.resolve("ATTRIBUTION.txt").readText().contains("ODbL"))
    val places = json("search/names.json").getAsJsonArray("places")
    val label = places.map { it.asJsonObject }.first { it["name"].asString.startsWith("Pragati") }
    require(label["locality"].asString.isNotBlank() && label["node"].asString == "A")

    val graph = json("routing/car_graph.json")
    val edges = graph["directed_edges"].asJsonArray.map {
        val edge = it.asJsonArray
        require(edge[2].asDouble > 0)
        edge[0].asString to edge[1].asString
    }
    val banned = graph["forbidden_turns"].asJsonArray.map {
        it.asJsonArray.map { node -> node.asString }
    }
    require(listOf("A", "B", "C") in banned && ("B" to "C") in edges)
    val legal = listOf("A", "B", "D", "C")
    require(legal.zipWithNext().all { it in edges } && legal.windowed(3).none { it in banned })
}
