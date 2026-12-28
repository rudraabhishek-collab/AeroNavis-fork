package org.aeronavis.preview

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.aeronavis.maps.search.LocalSearch
import org.aeronavis.maps.search.Point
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

private fun sign(bytes: ByteArray): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec("preview-test".toByteArray(), "HmacSHA256"))
    return HexFormat.of().formatHex(mac.doFinal(bytes))
}

class PreviewControllerTest {
    @get:Rule val temp = TemporaryFolder()
    private val verifier = RegionTransfer.SignatureVerifier { id, raw, signature ->
        id == "preview-test" && signature == sign(raw)
    }

    private val example = JsonParser.parseString(
        Path.of("../../core/maps/search/src/test/resources/preview.json").readText()
    ).asJsonObject

    private val coverageRings: List<List<Point>> = example["coverage_polygon"].asJsonArray.map { ring ->
        ring.asJsonArray.map { pair ->
            val p = pair.asJsonArray
            Point(p[0].asDouble, p[1].asDouble)
        }
    }

    private val nodePoints = mapOf(
        "A" to Point(77.225, 28.615),
        "B" to Point(77.260, 28.620),
        "C" to Point(77.230, 28.620),
        "D" to Point(77.255, 28.630),
        "Z" to Point(77.265, 28.615) // disconnected island node inside coverage
    )

    private val placeNodes = mapOf(
        "A" to "A",
        "east" to "B",
        "west" to "C",
        "hole" to "D"
    )

    private val baseEdges = listOf(
        GraphEdgeSpec("A", "B", 180.0),
        GraphEdgeSpec("B", "C", 90.0),   // forbidden via A->B->C turn restriction
        GraphEdgeSpec("B", "D", 140.0),
        GraphEdgeSpec("D", "C", 100.0),
        GraphEdgeSpec("A", "C", 320.0)
    )
    private val baseBannedTurns = setOf("A->B" to "B->C")

    private lateinit var repository: RegionRepository
    private lateinit var lease: RegionLease
    private lateinit var staging: Path
    private lateinit var search: LocalSearch
    private lateinit var credits: String

    private suspend fun install(sequence: Int = 1) {
        val files = ZipFile("../../core/storage/transfer/src/test/resources/pilot.zip").use { zip ->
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
        manifest.addProperty("signing_key_id", "preview-test")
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
        repository = RegionRepository.open(
            temp.newFolder().toPath(),
            staging,
            verifier,
            builder = { Room.databaseBuilder<RegionDatabase>(it.toString()) }
        )
        install(1)
        lease = repository.pin(REGION)!!
        credits = lease.snapshot.directory.resolve("ATTRIBUTION.txt").readText().trim()
        search = LocalSearch.open(lease, canDisplay = { s -> s.none { it in '\u0900'..'\u097f' } })
    }

    @After fun cleanup() = runBlocking {
        lease.close()
        repository.close()
    }

    private fun newController(scope: CoroutineScope, planner: RoutePlanner) = PreviewController(
        scope = scope,
        snapshot = lease.snapshot,
        search = search,
        planner = planner,
        credits = credits,
        coverageRings = coverageRings,
        nodePoints = nodePoints,
        placeNodes = placeNodes
    )

    @Test fun ambiguousDuplicateNamesAndValidManualRoute() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val controller = newController(this, planner)
        try {
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            controller.submitQuery("Central Park")
            val ambiguous = withTimeout(5_000) {
                controller.state.first { !it.searchLoading && it.searchResults.size == 2 }
            }
            assertTrue(ambiguous.hasAmbiguousResults)
            assertEquals(listOf("east", "west"), ambiguous.searchResults.map { it.id.key })
            val east = ambiguous.searchResults.first { it.id.key == "east" }

            assertTrue(controller.selectDestinationPlace(east))
            assertNotNull(controller.requestRoutePreview())
            val ready = withTimeout(5_000) {
                controller.state.first { it.routePhase == PreviewPhase.READY }
            }
            val route = requireNotNull(ready.route)
            assertEquals("v1", route.regionVersion)
            assertEquals(180.0, route.totalDistanceM, 0.001)
            assertEquals(listOf("A", "B"), route.geometryNodes)
            assertEquals(1, route.maneuvers.size)
            assertFalse(ready.guidanceAuthorized)
        } finally {
            controller.close()
        }
    }

    @Test fun outsideCoverageAndHolePinPreserveManualStartAndRoute() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val controller = newController(this, planner)
        try {
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            assertTrue(controller.dropDestinationPin(nodePoints.getValue("B"), "East Gate", "B"))
            controller.requestRoutePreview()
            val validState = withTimeout(5_000) {
                controller.state.first { it.routePhase == PreviewPhase.READY }
            }
            val savedRoute = requireNotNull(validState.route)

            // Pin inside excluded coverage hole
            assertFalse(controller.dropDestinationPin(Point(77.245, 28.625), "Hole Pin"))
            assertTrue(controller.state.value.errorExplanation.orEmpty().contains("region"))
            assertEquals("A", controller.state.value.manualStart?.nodeId)
            assertEquals(savedRoute, controller.state.value.route)

            // Pin completely outside exterior polygon
            assertFalse(controller.dropDestinationPin(Point(77.10, 28.50), "Far Pin"))
            assertTrue(controller.state.value.errorExplanation.orEmpty().contains("region"))
            assertEquals("A", controller.state.value.manualStart?.nodeId)
        } finally {
            controller.close()
        }
    }

    @Test fun unresolvedPlaceRejectedWithoutLosingManualStart() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val controller = newController(this, planner)
        try {
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            controller.submitQuery("Pragati Maidan")
            val hits = withTimeout(5_000) {
                controller.state.first { !it.searchLoading && it.searchResults.isNotEmpty() }
            }
            val unresolved = hits.searchResults.first()
            assertFalse(controller.selectDestinationPlace(unresolved))
            assertTrue(controller.state.value.errorExplanation.orEmpty().contains("Drop a pin"))
            assertEquals("A", controller.state.value.manualStart?.nodeId)
        } finally {
            controller.close()
        }
    }

    @Test fun disconnectedRoadExplainsFailureOffline() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val controller = newController(this, planner)
        try {
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            assertTrue(controller.dropDestinationPin(nodePoints.getValue("Z"), "Island Road", "Z"))
            controller.requestRoutePreview()
            val failed = withTimeout(5_000) {
                controller.state.first { it.routePhase == PreviewPhase.FAILED }
            }
            assertEquals("No connected road route", failed.errorTitle)
            assertEquals("A", failed.manualStart?.nodeId)
        } finally {
            controller.close()
        }
    }

    @Test fun delayedStaleRouteCannotOverwriteNewDestination() = runBlocking {
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val planner = RoutePlanner { req ->
            if (req.endNode == "B") {
                firstEntered.complete(Unit)
                releaseFirst.await()
                RoutePlanResponse(req.requestId, req.regionVersion, RouteOutcome.SUCCESS, 180.0,
                    listOf(PreviewManeuver("Proceed A->B", 180.0, "A", "B")), listOf("A", "B"))
            } else {
                RoutePlanResponse(req.requestId, req.regionVersion, RouteOutcome.SUCCESS, 320.0,
                    listOf(PreviewManeuver("Proceed A->C", 320.0, "A", "C")), listOf("A", "C"))
            }
        }
        val controller = newController(this, planner)
        try {
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            assertTrue(controller.dropDestinationPin(nodePoints.getValue("B"), "Old Dest", "B"))
            controller.requestRoutePreview()
            withTimeout(5_000) { firstEntered.await() }

            // User changes destination before slow first route completes
            assertTrue(controller.dropDestinationPin(nodePoints.getValue("C"), "New Dest", "C"))
            controller.requestRoutePreview()
            val second = withTimeout(5_000) {
                controller.state.first { it.routePhase == PreviewPhase.READY }
            }
            assertEquals("New Dest", second.destination?.label)
            assertEquals(listOf("A", "C"), second.route?.geometryNodes)

            // Release delayed first result — must NOT overwrite destination C
            releaseFirst.complete(Unit)
            delay(50)
            assertEquals("New Dest", controller.state.value.destination?.label)
            assertEquals(listOf("A", "C"), controller.state.value.route?.geometryNodes)
            assertEquals(320.0, controller.state.value.route?.totalDistanceM ?: 0.0, 0.001)
        } finally {
            controller.close()
        }
    }

    @Test fun manualStartCannotAuthorizeLiveGuidance() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val controller = newController(this, planner)
        try {
            // Even before a route is ready, guidance is blocked
            assertTrue(controller.requestStartGuidance(LocationRequirement.READY_WITH_LIVE_FIX) is GuidanceGate.Blocked)

            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            assertTrue(controller.dropDestinationPin(nodePoints.getValue("B"), "East Gate", "B"))
            controller.requestRoutePreview()
            withTimeout(5_000) { controller.state.first { it.routePhase == PreviewPhase.READY } }

            // Denied, approximate, disabled, and manual-only states must all block live guidance
            for (req in listOf(
                LocationRequirement.DENIED,
                LocationRequirement.APPROXIMATE,
                LocationRequirement.DISABLED,
                LocationRequirement.READY_NO_LIVE_FIX
            )) {
                val gate = controller.requestStartGuidance(req)
                assertTrue("Expected Blocked for $req", gate is GuidanceGate.Blocked)
                assertFalse(controller.state.value.guidanceAuthorized)
            }
            val liveGate = controller.requestStartGuidance(LocationRequirement.READY_WITH_LIVE_FIX)
            assertTrue(liveGate is GuidanceGate.Allowed)
            assertTrue(controller.state.value.guidanceAuthorized)
        } finally {
            controller.close()
        }
    }

    @Test fun regionVersionMismatchFailsClosed() = runBlocking {
        val badVersionPlanner = RoutePlanner { req ->
            RoutePlanResponse(req.requestId, "v99-mismatch", RouteOutcome.SUCCESS, 100.0)
        }
        val controller = newController(this, badVersionPlanner)
        try {
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            assertTrue(controller.dropDestinationPin(nodePoints.getValue("B"), "East Gate", "B"))
            controller.requestRoutePreview()
            val failed = withTimeout(5_000) {
                controller.state.first { it.routePhase == PreviewPhase.FAILED }
            }
            assertEquals("Route version mismatch", failed.errorTitle)
            assertNull(failed.route)
        } finally {
            controller.close()
        }
    }

    @Test fun rotationPreservesLastValidSelectionAndRejectsStaleManifest() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val first = newController(this, planner)
        val saved: SavedPreviewState
        try {
            assertTrue(first.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            first.submitQuery("Central Park")
            withTimeout(5_000) { first.state.first { !it.searchLoading && it.searchResults.isNotEmpty() } }
            assertTrue(first.dropDestinationPin(nodePoints.getValue("C"), "West Gate", "C"))
            saved = first.saveState()
        } finally {
            first.close()
        }

        val recreated = newController(this, planner)
        try {
            assertTrue(recreated.restore(saved))
            assertEquals("Central Park", recreated.state.value.query)
            assertEquals("A", recreated.state.value.manualStart?.nodeId)
            assertEquals("C", recreated.state.value.destination?.nodeId)
            assertFalse(recreated.state.value.guidanceAuthorized)

            assertFalse(recreated.restore(saved.copy(manifestDigest = "00".repeat(32))))
        } finally {
            recreated.close()
        }
    }

    @Test fun captures() = runBlocking {
        val planner = OfflineGraphPlanner(nodePoints.keys, baseEdges, baseBannedTurns)
        val controller = newController(this, planner)
        try {
            // 1. Empty state
            capture("empty", controller.state.value)

            // 2. Ambiguous duplicate names
            assertTrue(controller.selectManualStart(nodePoints.getValue("A"), "Start Gate", "A"))
            controller.submitQuery("Central Park")
            val ambiguous = withTimeout(5_000) {
                controller.state.first { !it.searchLoading && it.searchResults.size == 2 }
            }
            capture("ambiguous", ambiguous)

            // 3. Loading state
            capture("loading", ambiguous.copy(routePhase = PreviewPhase.LOADING))

            // 4. Valid route preview
            val east = ambiguous.searchResults.first { it.id.key == "east" }
            assertTrue(controller.selectDestinationPlace(east))
            controller.requestRoutePreview()
            val valid = withTimeout(5_000) {
                controller.state.first { it.routePhase == PreviewPhase.READY }
            }
            capture("valid", valid)

            // 5. Failed outside-coverage hole pin (preserving manual start & route)
            assertFalse(controller.dropDestinationPin(Point(77.245, 28.625), "Hole Pin"))
            val failed = controller.state.value
            capture("failed", failed)
            capture("large-text", failed, scale = 1.6f)

            // 6. Guidance gate dialog when precise location is denied
            controller.requestStartGuidance(LocationRequirement.DENIED)
            capture("guidance-gate", controller.state.value)
        } finally {
            controller.close()
        }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun capture(name: String, state: PreviewState, scale: Float = 1f) {
        val dir = Path.of("build/screens").createDirectories()
        for ((width, height) in listOf(412 to 892, 892 to 412)) {
            val scene = ImageComposeScene(width, height, Density(1f, scale)) {
                MaterialTheme { PreviewScreen(state) {} }
            }
            try {
                val orientation = if (height > width) "portrait" else "landscape"
                scene.render().use { image ->
                    image.encodeToData()!!.use { dir.resolve("$name-$orientation.png").writeBytes(it.bytes) }
                }
            } finally {
                scene.close()
            }
        }
    }
}
