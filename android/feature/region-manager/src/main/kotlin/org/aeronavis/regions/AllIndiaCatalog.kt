package org.aeronavis.regions

import com.google.gson.JsonParser
import org.aeronavis.storage.transfer.ArchiveSource
import java.io.InputStream

enum class RegionKind { CITY, STATE }

data class BoundingBox(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLon: Double get() = (minLon + maxLon) / 2.0

    fun isValid(): Boolean = minLat < maxLat && minLon < maxLon &&
        minLat >= 6.0 && maxLat <= 38.0 && minLon >= 68.0 && maxLon <= 98.0
}

data class IndiaRegionEntry(
    val regionId: String,
    val name: String,
    val stateOrUt: String,
    val kind: RegionKind,
    val bbox: BoundingBox,
    val version: String,
    val sequence: Long,
    val archiveBytes: Long,
    val expandedBytes: Long,
    val sha256: String,
    val downloadUrl: String
) {
    fun toOffer(sourceFactory: (IndiaRegionEntry) -> ArchiveSource?): Offer = Offer(
        region = regionId,
        version = version,
        sequence = sequence,
        archiveBytes = archiveBytes,
        expandedBytes = expandedBytes,
        download = sourceFactory(this)
    )
}

/**
 * Metadata-only All-India offline region catalog.
 * Packs are hosted externally (CDN/object storage) and downloaded on demand into app storage.
 */
object AllIndiaCatalog {
    private const val CATALOG_RESOURCE = "all_india_regions.json"

    fun load(
        resourceOpener: (String) -> InputStream? = { path ->
            AllIndiaCatalog::class.java.classLoader?.getResourceAsStream(path)
        }
    ): List<IndiaRegionEntry> {
        val stream = resourceOpener(CATALOG_RESOURCE)
            ?: throw IllegalStateException("Missing bundled $CATALOG_RESOURCE metadata.")
        val root = stream.bufferedReader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
        val array = root.getAsJsonArray("regions")
        return array.map { elem ->
            val obj = elem.asJsonObject
            val bboxObj = obj.getAsJsonObject("bbox")
            IndiaRegionEntry(
                regionId = obj.get("region_id").asString,
                name = obj.get("name").asString,
                stateOrUt = obj.get("state_or_ut").asString,
                kind = RegionKind.valueOf(obj.get("kind").asString),
                bbox = BoundingBox(
                    minLat = bboxObj.get("min_lat").asDouble,
                    minLon = bboxObj.get("min_lon").asDouble,
                    maxLat = bboxObj.get("max_lat").asDouble,
                    maxLon = bboxObj.get("max_lon").asDouble
                ),
                version = obj.get("version").asString,
                sequence = obj.get("sequence").asLong,
                archiveBytes = obj.get("archive_bytes").asLong,
                expandedBytes = obj.get("expanded_bytes").asLong,
                sha256 = obj.get("sha256").asString,
                downloadUrl = obj.get("download_url").asString
            )
        }
    }

    fun search(query: String, catalog: List<IndiaRegionEntry> = load()): List<IndiaRegionEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return catalog
        return catalog.filter {
            it.name.lowercase().contains(q) ||
                it.stateOrUt.lowercase().contains(q) ||
                it.regionId.lowercase().contains(q)
        }
    }

    fun findById(regionId: String, catalog: List<IndiaRegionEntry> = load()): IndiaRegionEntry? =
        catalog.firstOrNull { it.regionId == regionId }
}
