package org.aeronavis.maps.search

import androidx.room.Room
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.aeronavis.storage.regions.RegionDatabase
import org.aeronavis.storage.regions.RegionLease
import org.aeronavis.storage.regions.RegionRepository
import org.aeronavis.storage.transfer.ArchiveSource
import org.aeronavis.storage.transfer.RegionTransfer
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.*

private const val REGION = "in-del-pragati-v1"
private val example = JsonParser.parseReader(
    LocalSearchTest::class.java.getResourceAsStream("/preview.json")!!.reader()
).asJsonObject

private fun sign(bytes: ByteArray): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec("search-test".toByteArray(), "HmacSHA256"))
    return HexFormat.of().formatHex(mac.doFinal(bytes))
}

class LocalSearchTest {
    @get:Rule val temp = TemporaryFolder()
    private val verifier = RegionTransfer.SignatureVerifier { id, raw, signature ->
        id == "search-test" && signature == sign(raw)
    }
    private lateinit var repository: RegionRepository
    private lateinit var lease: RegionLease
    private lateinit var staging: Path

    // Extend the synthetic pilot in memory and use the real #24 and #31 handoff.
    private suspend fun install(sequence: Int) {
        val files = ZipFile("../../storage/transfer/src/test/resources/pilot.zip").use { zip ->
            zip.entries().asSequence().associate { e ->
                e.name to zip.getInputStream(e).use { it.readBytes() }
            }.toMutableMap()
        }
        val manifest = JsonParser.parseString(files.getValue("manifest.json").decodeToString()).asJsonObject
        val names = """{"places":${example["places"]}}""".toByteArray()
        files["search/names.json"] = names
        val asset = manifest["assets"].asJsonObject["name_index"].asJsonObject
        val size = manifest["expanded_size_bytes"].asLong - asset["bytes"].asLong + names.size
        asset.addProperty("bytes", names.size)
        asset.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(names)))
        manifest.addProperty("expanded_size_bytes", size)
        manifest.addProperty("version", "v$sequence")
        manifest.addProperty("release_sequence", sequence)
        manifest.addProperty("signing_key_id", "search-test")
        manifest.add("coverage_polygon", example["coverage_polygon"])
        val raw = manifest.toString().toByteArray()
        files["manifest.json"] = raw
        files["manifest.sig"] = sign(raw).toByteArray()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            files.forEach { (name, content) ->
                out.putNextEntry(ZipEntry(name))
                out.write(content)
            }
        }
        val request = RegionTransfer.Request(REGION, "v$sequence", bytes.size().toLong(), size, sequence - 1L)
        val source = ArchiveSource.local { bytes.toByteArray().inputStream() }
        val staged = RegionTransfer(staging, verifier).stage(request, source, { false }, {})
        repository.activate(request, staged)
    }

    @Before fun setup() = runBlocking {
        staging = temp.newFolder().toPath().toRealPath()
        repository = RegionRepository.open(temp.newFolder().toPath(), staging, verifier,
            builder = { Room.databaseBuilder<RegionDatabase>(it.toString()) })
        install(1)
        lease = repository.pin(REGION)!!
    }

    @After fun cleanup() = runBlocking {
        lease.close()
        repository.close()
    }

    private suspend fun open() = LocalSearch.open(lease, { true })
    private suspend fun LocalSearch.hits(query: String) = (lookup(query) as Results.Matches).places

    @Test fun duplicatesAndLanguageAliases() = runBlocking {
        val search = open()
        val hits = search.hits("  ＣＥＮＴＲＡＬ—Park ")
        assertEquals(listOf("East", "West"), hits.map { it.locality })
        assertEquals(2, hits.map { it.id }.distinct().size)
        assertEquals(hits.first().id, search.hits("पार्क").single().id)
        assertEquals(hits.map { it.id }, open().hits("central").map { it.id })
        assertTrue(hits.all { search.select(it.id) is Selection.Accepted })
    }

    @Test fun missingGlyphFallbackAndNodeOnlyPlace() = runBlocking {
        val search = LocalSearch.open(lease, { label -> label.all { it.code < 128 } })
        val fallback = search.hits("दिल्ली").single()
        assertEquals("Delhi", fallback.displayText)
        assertTrue(fallback.missingGlyphs)
        val node = search.hits("pragati").single().id
        assertEquals(Rejection.UNRESOLVED_PLACE, (search.select(node) as Selection.Rejected).reason)
        val located = LocalSearch.open(lease, { true }) { snapshot, key ->
            assertEquals(lease.snapshot, snapshot)
            assertEquals("A", key)
            Point(77.23, 28.62)
        }
        assertTrue(located.select(node) is Selection.Accepted)
    }

    @Test fun missingBundledGlyphsAreReported() = runBlocking {
        lease.snapshot.directory.resolve("glyphs/NotoSans-Regular.pbf").deleteExisting()
        assertTrue(open().hits("Central").all { it.missingGlyphs })
    }

    @Test fun missingIndexIsDifferentFromEmptyOrDamaged() = runBlocking {
        val search = open()
        assertSame(Results.Empty, search.lookup("absent"))
        assertSame(Results.Empty, search.lookup("   "))
        val path = lease.snapshot.directory.resolve("search/names.json")
        path.writeText("{}")
        assertSame(Results.InvalidIndex, open().lookup("central"))
        path.deleteExisting()
        val missing = open()
        assertSame(Results.MissingIndex, missing.lookup("central"))
        assertTrue(missing.validate(Point(77.23, 28.62)) is Selection.Accepted)
    }

    @Test fun manualStartSurvivesRejectedDestinations() = runBlocking {
        val search = open()
        val start = Point.parse(example["manualStart"].asJsonArray)
        val outside = search.select(search.hits("Test Halt").single().id)
        assertEquals(Rejection.OUTSIDE_COVERAGE, (outside as Selection.Rejected).reason)
        for (pin in listOf(Point(77.245, 28.625), Point(77.24, 28.625), Point(77.28, 28.625))) {
            assertEquals(Rejection.OUTSIDE_COVERAGE, (search.validate(pin) as Selection.Rejected).reason)
        }
        assertTrue(search.validate(Point(77.22, 28.61)) is Selection.Accepted)
        assertTrue(search.validate(Point(77.22, 28.621)) is Selection.Accepted)
        for (bad in listOf(Point(Double.NaN, 1.0), Point(181.0, 1.0), Point(1.0, -91.0))) {
            assertEquals(Rejection.INVALID_POINT, (search.validate(bad) as Selection.Rejected).reason)
        }
        val manual = search.manualPreview(start, outside)
        assertFalse(manual.ready)
        val retained = (manual.start as Selection.Accepted).point
        assertEquals(start, retained)
        assertFalse(retained.toString().contains("77.225"))
        assertTrue(search.manualPreview(retained, search.select(search.hits("central").first().id)).ready)
    }

    @Test fun pilotConcavityAndCorners() {
        val dir = Path.of("../../../../docs/coverage")
        val polygon = JsonParser.parseString(dir.resolve("pilot.geojson").readText()).asJsonObject
            .getAsJsonObject("geometry").getAsJsonArray("coordinates")
        val coverage = Coverage(polygon)
        val cases = JsonParser.parseString(dir.resolve("cases.json").readText()).asJsonObject
        for (element in cases["point_cases"].asJsonArray) {
            val row = element.asJsonObject
            assertEquals(row["id"].asString, row["covered"].asBoolean,
                coverage.contains(Point.parse(row["point"].asJsonArray)))
        }
    }

    @Test fun activationDoesNotMixSelections() = runBlocking {
        val original = open()
        val id = original.hits("central").first().id
        install(2)
        val next = repository.pin(REGION)!!
        try {
            val updated = LocalSearch.open(next, { true })
            val stale = original.select(id)
            assertTrue(stale is Selection.Accepted)
            assertFalse(updated.manualPreview(Point(77.23, 28.62), stale).ready)
            assertEquals(Rejection.STALE_PLACE, (updated.select(id) as Selection.Rejected).reason)
        } finally { next.close() }
    }

    @Test fun lateCompletionCannotReplaceNewQuery() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val search = open()
        val jobs = SupervisorJob(coroutineContext.job)
        val session = SearchSession(CoroutineScope(coroutineContext + jobs)) { query ->
            if (query == "old") {
                started.complete(Unit)
                try { awaitCancellation() } catch (_: CancellationException) {
                    cancelled.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    Results.Empty
                }
            } else search.lookup(query)
        }
        try {
            withTimeout(5000) {
                session.submit("old")
                started.await()
                val latest = session.submit("central")
                cancelled.await()
                val result = session.state.first { it is LookupState.Complete } as LookupState.Complete
                assertEquals(latest, result.revision)
                assertTrue(result.results is Results.Matches)
                release.complete(Unit)
                jobs.children.toList().joinAll()
                assertSame(result, session.state.value)
                assertFalse(result.toString().contains("central"))
            }
        } finally {
            release.complete(Unit)
            session.close()
            jobs.cancel()
        }
        assertSame(LookupState.Idle, session.state.value)
    }

    @Test fun warmLookupTiming() = runBlocking {
        val search = open()
        val queries = listOf("Central", "पार्क", "Absent", "Delhi", "Halt")
        repeat(20) { search.lookup(queries[it % queries.size]) }
        val timings = LongArray(200) { i ->
            val start = System.nanoTime()
            search.lookup(queries[i % queries.size])
            System.nanoTime() - start
        }
        timings.sort()
        println("Warm local lookup: rows=5 samples=200 p95_us=${timings[189] / 1000.0}")
    }
}
