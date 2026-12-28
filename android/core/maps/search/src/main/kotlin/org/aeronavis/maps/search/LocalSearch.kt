package org.aeronavis.maps.search

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.aeronavis.storage.regions.RegionLease
import org.aeronavis.storage.regions.Snapshot
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

data class PlaceId(val manifestDigest: String, val key: String)

class Place internal constructor(
    val id: PlaceId, val displayText: String, val locality: String,
    val missingGlyphs: Boolean, internal val point: Point?
)

sealed interface Results {
    data object Empty : Results
    data object MissingIndex : Results
    data object InvalidIndex : Results
    class Matches(val places: List<Place>) : Results
}

enum class Rejection(val explanation: String) {
    INVALID_POINT("Choose a valid map point."),
    OUTSIDE_COVERAGE("Choose a point inside the installed region or switch regions."),
    UNRESOLVED_PLACE("This place has no mapped position. Drop a pin to continue."),
    STALE_PLACE("Select a result from the current region.")
}

sealed interface Selection {
    class Accepted internal constructor(val point: Point, val manifestDigest: String) : Selection
    class Rejected(val reason: Rejection) : Selection
}

private val separators = Regex("[\\p{Z}\\s\\p{P}]+")
private fun normalize(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).replace(separators, " ").trim()

private data class Entry(val place: Place, val names: List<String>, val locality: String)

/** Open once per #31 lease. The trip coordinator owns and closes the lease. */
class LocalSearch private constructor(
    val snapshot: Snapshot, private val coverage: Coverage,
    private val entries: Map<PlaceId, Entry>, private val unavailable: Results?
) {
    companion object {
        suspend fun open(
            lease: RegionLease,
            canDisplay: (String) -> Boolean,
            resolveNode: (Snapshot, String) -> Point? = { _, _ -> null }
        ): LocalSearch = withContext(Dispatchers.IO) {
            val snapshot = lease.snapshot
            val root = snapshot.directory
            val raw = Files.readAllBytes(root.resolve("manifest.json"))
            require(sha256(raw) == snapshot.manifestDigest) { "Region manifest changed" }
            val manifest = JsonParser.parseString(raw.toString(Charsets.UTF_8)).asJsonObject
            val coverage = Coverage(manifest["coverage_polygon"].asJsonArray)
            val assets = manifest["assets"].asJsonObject
            val path = root.resolve("search/names.json")
            fun unavailable(reason: Results) = LocalSearch(snapshot, coverage, emptyMap(), reason)
            if (Files.notExists(path)) return@withContext unavailable(Results.MissingIndex)
            try {
                val bytes = checkedFile(path, assets["name_index"].asJsonObject)
                val glyphs = root.resolve("glyphs/NotoSans-Regular.pbf")
                val fontAvailable = Files.isRegularFile(glyphs, NOFOLLOW_LINKS) && Files.size(glyphs) > 0
                val index = JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject
                val rows = requireNotNull(index["places"]).asJsonArray
                val entries = linkedMapOf<PlaceId, Entry>()
                for (row in rows) {
                    ensureActive()
                    val record = row.asJsonObject
                    fun field(name: String) = record[name]?.takeIf {
                        it.isJsonPrimitive && it.asJsonPrimitive.isString
                    }?.asString?.trim()?.takeIf { it.isNotEmpty() }
                    val name = requireNotNull(field("name"))
                    val locality = requireNotNull(field("locality"))
                    val node = field("node")
                    val id = PlaceId(snapshot.manifestDigest, requireNotNull(field("id") ?: node))
                    val names = listOfNotNull(name, field("name:en"), field("name:hi")).distinct()
                    val display = names.firstOrNull(canDisplay)
                    val point = record["point"]?.let { Point.parse(it.asJsonArray) }
                        ?: node?.let { resolveNode(snapshot, it) }
                    val place = Place(id, display ?: name, locality,
                        !fontAvailable || display != name || !canDisplay(locality), point)
                    require(id !in entries)
                    entries[id] = Entry(place, names.map(::normalize), normalize(locality))
                }
                LocalSearch(snapshot, coverage, entries, null)
            } catch (_: IOException) {
                unavailable(Results.InvalidIndex)
            } catch (_: com.google.gson.JsonParseException) {
                unavailable(Results.InvalidIndex)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalArgumentException) {
                unavailable(Results.InvalidIndex)
            } catch (_: IllegalStateException) {
                unavailable(Results.InvalidIndex)
            }
        }

        private fun checkedFile(path: Path, asset: JsonObject): ByteArray {
            require(Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) == asset["bytes"].asLong)
            return Files.readAllBytes(path).also { require(sha256(it) == asset["sha256"].asString) }
        }

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    suspend fun lookup(query: String): Results {
        unavailable?.let { return it }
        val key = normalize(query)
        if (key.isEmpty()) return Results.Empty
        val context = currentCoroutineContext()
        val hits = entries.values.filter { entry ->
            context.ensureActive()
            entry.names.any { key in it }
        }.sortedWith(compareBy<Entry>(
            { if (key in it.names) 0 else if (it.names.any { name -> name.startsWith(key) }) 1 else 2 },
            { it.names.first() }, { it.locality }, { it.place.id.key }
        )).map { it.place }
        context.ensureActive()
        return if (hits.isEmpty()) Results.Empty else Results.Matches(hits)
    }

    /** Keep the validated manual start while the driver tries alternate destinations. */
    fun manualPreview(start: Point, destination: Selection): ManualPreview {
        val end = if (destination is Selection.Accepted && destination.manifestDigest != snapshot.manifestDigest) {
            Selection.Rejected(Rejection.STALE_PLACE)
        } else destination
        return ManualPreview(validate(start), end)
    }

    fun select(id: PlaceId): Selection {
        val entry = entries[id] ?: return Selection.Rejected(Rejection.STALE_PLACE)
        val point = entry.place.point ?: return Selection.Rejected(Rejection.UNRESOLVED_PLACE)
        return validate(point)
    }

    /** Use for either endpoint. A rejected destination never changes the caller's manual start. */
    fun validate(point: Point): Selection = when {
        !point.valid -> Selection.Rejected(Rejection.INVALID_POINT)
        !coverage.contains(point) -> Selection.Rejected(Rejection.OUTSIDE_COVERAGE)
        else -> Selection.Accepted(point, snapshot.manifestDigest)
    }
}

class ManualPreview internal constructor(val start: Selection, val destination: Selection) {
    val ready get() = start is Selection.Accepted && destination is Selection.Accepted
}
