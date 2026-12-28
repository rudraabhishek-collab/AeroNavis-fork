package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.aeronavis.core.maps.router.GraphEdge
import com.aeronavis.core.maps.router.LocalCarRouter
import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteStatus
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.aeronavis.maps.search.LocalSearch
import org.aeronavis.maps.search.Point
import org.aeronavis.preview.LocationRequirement
import org.aeronavis.preview.PreviewAction
import org.aeronavis.preview.PreviewController
import org.aeronavis.preview.PreviewManeuver
import org.aeronavis.preview.PreviewPhase
import org.aeronavis.preview.PreviewScreen
import org.aeronavis.preview.PreviewState
import org.aeronavis.preview.RouteOutcome
import org.aeronavis.preview.RoutePlanResponse
import org.aeronavis.preview.RoutePlanner
import org.aeronavis.regions.LocalMap
import org.aeronavis.regions.PilotCatalog
import org.aeronavis.storage.regions.RegionDatabase
import org.aeronavis.storage.regions.RegionLease
import org.aeronavis.storage.regions.RegionRepository
import java.nio.file.Files
import kotlin.io.path.readText

/** Debug-only route preview screen wired to #31 lease, #32 search, and #33 LocalCarRouter. */
class PreviewActivity : ComponentActivity() {
    private val model by viewModels<PreviewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsState()
            val locationPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { /* User may retry Start guidance after updating permission. */ }

            MaterialTheme {
                PreviewScreen(state) { action ->
                    when (action) {
                        PreviewAction.Back -> finish()
                        PreviewAction.RequestPermission -> locationPermission.launch(
                            arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
                        )
                        PreviewAction.OpenLocationSettings -> startActivity(
                            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        )
                        PreviewAction.StartGuidance -> model.requestStartGuidance(currentLocationRequirement())
                        else -> model.handle(action)
                    }
                }
            }
        }
    }

    private fun currentLocationRequirement(): LocationRequirement = when (locationAccess()) {
        Access.DENIED -> LocationRequirement.DENIED
        Access.APPROXIMATE -> LocationRequirement.APPROXIMATE
        Access.DISABLED -> LocationRequirement.DISABLED
        Access.READY -> LocationRequirement.READY_NO_LIVE_FIX
    }
}

class PreviewModel(private val app: Application) : AndroidViewModel(app) {
    val state = MutableStateFlow(
        PreviewState(
            routePhase = PreviewPhase.EMPTY,
            errorTitle = null,
            errorExplanation = null
        )
    )
    private var controller: PreviewController? = null

    init {
        viewModelScope.launch {
            val root = app.noBackupFilesDir.toPath().resolve("region-demo")
            val staging = root.resolve("staging")
            var repo: RegionRepository? = null
            var lease: RegionLease? = null
            try {
                val (openedRepo, pinnedLease) = withContext(Dispatchers.IO) {
                    val r = RegionRepository.open(
                        root.resolve("catalog"),
                        staging,
                        PilotCatalog.verifier,
                        builder = { Room.databaseBuilder(app, RegionDatabase::class.java, it.toString()) },
                        checks = LocalMap.Companion::verify
                    )
                    val regionId = PilotCatalog.offers.first().region
                    r to r.pin(regionId)
                }
                repo = openedRepo
                lease = pinnedLease
                if (lease == null) {
                    state.value = PreviewState(
                        routePhase = PreviewPhase.EMPTY,
                        errorTitle = "No offline region installed",
                        errorExplanation = "Open Manage offline maps first to install a verified pilot pack."
                    )
                    return@launch
                }

                val snapshot = lease.snapshot
                val dir = snapshot.directory
                val manifest = JsonParser.parseString(dir.resolve("manifest.json").readText()).asJsonObject
                val rings = manifest["coverage_polygon"].asJsonArray.map { ring ->
                    ring.asJsonArray.map { pair ->
                        val arr = pair.asJsonArray
                        Point(arr[0].asDouble, arr[1].asDouble)
                    }
                }
                val credits = dir.resolve("ATTRIBUTION.txt").readText().trim()
                val placeNodes = readPlaceNodes(dir.resolve("search/names.json"))
                val planner = buildLocalCarRouterPlanner(dir.resolve("routing/graph.json"))
                val search = LocalSearch.open(lease, canDisplay = { true })
                val ctrl = PreviewController(
                    scope = viewModelScope,
                    snapshot = snapshot,
                    search = search,
                    planner = planner,
                    credits = credits,
                    coverageRings = rings,
                    placeNodes = placeNodes
                )
                controller = ctrl
                ctrl.state.collect { state.value = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = PreviewState(
                    routePhase = PreviewPhase.FAILED,
                    errorTitle = "Preview unavailable",
                    errorExplanation = "Could not open the pinned offline region for route preview."
                )
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    controller?.close()
                    lease?.close()
                    repo?.close()
                }
                controller = null
            }
        }
    }

    private fun readPlaceNodes(namesPath: java.nio.file.Path): Map<String, String> {
        if (!Files.isRegularFile(namesPath)) return emptyMap()
        val places = JsonParser.parseString(namesPath.readText()).asJsonObject["places"]?.asJsonArray ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        for (el in places) {
            val row = el.asJsonObject
            val node = row["node"]?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            val key = row["id"]?.takeIf { it.isJsonPrimitive }?.asString ?: node
            map[key] = node
        }
        return map
    }

    private fun buildLocalCarRouterPlanner(graphPath: java.nio.file.Path): RoutePlanner {
        if (!Files.isRegularFile(graphPath)) {
            return RoutePlanner { req ->
                RoutePlanResponse(req.requestId, req.regionVersion, RouteOutcome.DISCONNECTED)
            }
        }
        val json = JsonParser.parseString(graphPath.readText()).asJsonObject
        val nodes = json["nodes"].asJsonArray.map { it.asString }.toSet()
        val edges = json["edges"].asJsonArray.map {
            val e = it.asJsonObject
            GraphEdge(e["from"].asString, e["to"].asString, e["distance_m"].asDouble)
        }
        val banned = json["banned_turns"]?.asJsonArray?.map {
            val pair = it.asJsonArray
            pair[0].asString to pair[1].asString
        }?.toSet() ?: emptySet()
        val router = LocalCarRouter(nodes, edges, banned)
        return RoutePlanner { req ->
            val result = router.submitRequest(
                RouteRequest(req.tripId, req.requestId, req.regionVersion, req.startNode, req.endNode)
            )
            val outcome = when (result.status) {
                RouteStatus.SUCCESS -> RouteOutcome.SUCCESS
                RouteStatus.OUTSIDE_COVERAGE -> RouteOutcome.OUTSIDE_COVERAGE
                RouteStatus.DISCONNECTED -> RouteOutcome.DISCONNECTED
                RouteStatus.SUPERSEDED_CANCELLED -> RouteOutcome.SUPERSEDED_CANCELLED
            }
            RoutePlanResponse(
                requestId = result.requestId,
                regionVersion = result.regionVersion,
                outcome = outcome,
                totalDistanceM = result.totalDistanceM,
                maneuvers = result.maneuvers.map { PreviewManeuver(it.instruction, it.distanceM, it.fromNode, it.toNode) },
                geometryNodes = result.geometryNodes
            )
        }
    }

    fun handle(action: PreviewAction) {
        val ctrl = controller ?: return
        when (action) {
            is PreviewAction.QueryChanged -> ctrl.submitQuery(action.query)
            is PreviewAction.SelectPlace -> ctrl.selectDestinationPlace(action.place)
            is PreviewAction.DropPin -> ctrl.dropDestinationPin(action.point, action.label)
            PreviewAction.PreviewRoute -> ctrl.requestRoutePreview()
            PreviewAction.DismissGuidanceGate -> ctrl.dismissGuidanceGate()
            else -> Unit
        }
    }

    fun requestStartGuidance(access: LocationRequirement) {
        controller?.requestStartGuidance(access)
    }
}
