import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import javax.imageio.ImageIO
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.*
import org.aeronavis.diagnostics.*
import org.aeronavis.driving.*
import org.aeronavis.maps.search.Point
import org.aeronavis.preview.*
import org.aeronavis.regions.*
import org.aeronavis.storage.history.NavigationSessionEntity
import org.aeronavis.summary.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalTestApi::class)
class DeviceAudit {
    private val sample = NavigationSessionEntity("fixture", "CAR", 0, 60000, 1234.0, 50.0,
        1000, 2000, 12.0, "STOP", 300000, 1)
    private val endpoint = PreviewEndpoint("Station", "Pilot", Point(0.0, 0.0), "B", null, true, "sample")
    private val diagnostics = DiagnosticsController.mapToUiState(SensorDiagnosticsInput(
        1000000, 500000, 500000, DiagnosticReading.Observed(50.0), DiagnosticReading.Unknown,
        DiagnosticReading.Unknown, DiagnosticReading.Observed(0L), DiagnosticReading.Observed(true),
        ThermalCondition.NOMINAL, false, true, false, false, EligibleGuidanceMode.SATELLITE_ONLY))
    private val diagram = LocalDiagram(mapOf("A" to GroundPoint(0.0, 0.0), "B" to GroundPoint(0.0, 100.0)),
        listOf("A" to "B"), "Synthetic audit fixture")
    private val screens = listOf("regions", "cancel", "retry", "resume", "preview", "mount", "driving", "paused", "summary", "settings")
    private var clicks = 0

    @Composable private fun screen(name: String) {
        when (name) {
            "regions" -> RegionScreen(RegionState(Phase.IDLE, offer = PilotCatalog.offers.first()),
                LocalDate.of(2026, 1, 1), sample = true) { clicks++ }
            "cancel", "retry", "resume" -> RegionScreen(RegionState(
                when (name) {
                    "cancel" -> Phase.TRANSFERRING
                    "resume" -> Phase.PAUSED
                    else -> Phase.FAILED
                }, message = if (name == "cancel") null else "Synthetic interruption",
                offer = PilotCatalog.offers.first(), canRetry = true),
                LocalDate.of(2026, 1, 1)) { clicks++ }
            "preview" -> {
                var query by remember { mutableStateOf("") }
                PreviewScreen(PreviewState(query = query, manualStart = endpoint,
                destination = endpoint.copy(label = "Market", nodeId = "C", isManualStart = false))) {
                    if (it is PreviewAction.QueryChanged) {
                        if (it.query != query) clicks++
                        query = it.query
                    } else clicks++
                }
            }
            "mount" -> DiagnosticsScreen(diagnostics, { clicks++ })
            "driving", "paused" -> DrivingScreen(DriveFrame(
                if (name == "paused") Condition.FORK else Condition.GOOD, diagram, listOf("A","B"),
                ReliableFix(GroundPoint(0.0, 15.0), 1, 0f), "Turn right", 85.0)
                .present(2, 3000000000L)) { clicks++ }
            "summary" -> TripCompletionSummaryScreen(TripCompletionUiState(tripStopped = true,
                trackedM = 1234.0, saveStatus = SaveStatusUi.Failed("Storage full")), { clicks++ }, { clicks++ })
            "settings" -> HistorySettingsScreen(HistorySettingsUiState(historyEnabled = true,
                summaries = listOf(sample, sample.copy(sessionId = "second"))),
                { clicks++ }, { clicks++ }, { clicks++ }, { clicks++ })
        }
    }

    @Test fun historyConsentIsOneLabelledToggleAtLargeFont() {
        runDesktopComposeUiTest(width = 360, height = 800) {
            var enabled by mutableStateOf(false)
            var changes = 0
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                    MaterialTheme {
                        HistorySettingsScreen(HistorySettingsUiState(historyEnabled = enabled),
                            { enabled = it; changes++ }, {}, {}, {})
                    }
                }
            }
            val toggle = onNode(isToggleable() and hasText("Save optional trip summaries") and
                hasText("Off by default", substring = true))
            toggle.assertIsOff().performClick()
            toggle.assertIsOn()
            assertEquals(1, changes)
            onAllNodes(isToggleable()).assertCountEquals(1)
        }
    }

    @Test fun bundledNotices() {
        val rows = mutableListOf("notice,viewport,font,insetDp,bodyPresent,endReached")
        for (doc in BundledNoticeProvider().loadAllNotices()) {
            assertTrue(doc.availableOffline && doc.body.isNotBlank())
            for ((w,h) in listOf(360 to 800, 800 to 360)) for (scale in listOf(1f,1.6f)) {
                runDesktopComposeUiTest(width = w, height = h) {
                    setContent {
                        CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
                            MaterialTheme {
                                Box(Modifier.fillMaxSize().padding(vertical = 24.dp)) {
                                    HistorySettingsScreen(HistorySettingsUiState(selectedNotice = doc), {}, {}, {}, {})
                                }
                            }
                        }
                    }
                    val body = onNodeWithText(doc.body)
                    body.assertExists()
                    val scroll = onNode(hasScrollAction())
                    scroll.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100000f) }
                    waitForIdle()
                    val node = body.fetchSemanticsNode()
                    val endReached = node.positionInRoot.y + node.size.height <= h - 24
                    assertTrue("Notice body must be visible through its last line", body.isDisplayed() && endReached)
                    rows.add("${doc.type},${w}x$h,$scale,24,${body.isDisplayed()},$endReached")
                }
            }
        }
        File("build/notices.csv").writeText(rows.joinToString("\n", postfix = "\n"))
    }

    @Test fun defaultTheme() {
        val colors = lightColorScheme()
        val pairs = mapOf(
            "surface text" to (colors.onSurface to colors.surface),
            "button" to (colors.onPrimary to colors.primary),
            "outline label" to (colors.primary to colors.surface),
            "card text" to (colors.onSurfaceVariant to colors.surfaceVariant),
            "outline" to (colors.outline to colors.surface)
        )
        File("build/theme.csv").printWriter().use { writer ->
            for ((name,pair) in pairs) {
                fun rgb(c: androidx.compose.ui.graphics.Color) = "%06X".format(c.toArgb() and 0xffffff)
                writer.println("$name,${rgb(pair.first)},${rgb(pair.second)}")
            }
        }
    }

    @Test fun controls() {
        val diagnosticsVisibility = mutableListOf("viewport,font,insetDp,lastRowDisplayed")
        val rows = mutableListOf("screen,viewport,font,insetDp,control,widthDp,heightDp,touchWidthDp,touchHeightDp,visible,callback")
        for (name in screens) for ((w,h) in listOf(360 to 800, 800 to 360)) for (scale in listOf(1f,1.6f)) for (inset in listOf(0,24)) {
            runDesktopComposeUiTest(width = w, height = h) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
                        MaterialTheme {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(top = inset.dp, bottom = inset.dp)) { screen(name) }
                        }
                    }
                }
                if (name == "mount") {
                    val end = onNodeWithText("Guidance mode")
                    diagnosticsVisibility.add("${w}x$h,$scale,$inset,${end.isDisplayed()}")
                }
                val controls = onAllNodes(hasClickAction()).fetchSemanticsNodes()
                assertTrue(controls.isNotEmpty())
                for (node in controls) {
                    val label = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                        ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
                    val item = onNode(SemanticsMatcher("control") { it.id == node.id })
                    val search = node.config.contains(SemanticsActions.SetText)
                    if (node.config.contains(SemanticsProperties.Disabled)) continue
                    if (node.ancestors().any { it.config.contains(SemanticsActions.ScrollBy) }) item.performScrollTo()
                    waitForIdle()
                    if (scale == 1.6f && inset == 24 &&
                        (name == "mount" && w == 800 || name == "settings" && w == 360 && label.startsWith("Open-Source"))) {
                        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File("build/$name.png"))
                    }
                    val bounds = item.fetchSemanticsNode().boundsInRoot
                    val touch = item.fetchSemanticsNode().touchBoundsInRoot
                    val before = clicks
                    if (item.isDisplayed()) {
                        if (search) item.performTextInput("sample") else item.performClick()
                    }
                    waitForIdle()
                    assertTrue("Control hidden on $name at $w x $h", item.isDisplayed())
                    assertEquals("Control callback count on $name", 1, clicks - before)
                    val csvLabel = label.ifBlank { "(unnamed)" }.replace("\"", "\"\"")
                    rows.add(listOf(name, "${w}x$h", scale, inset, "\"$csvLabel\"",
                        bounds.width.toInt(), bounds.height.toInt(), touch.width.toInt(), touch.height.toInt(),
                        item.isDisplayed(), clicks-before).joinToString(","))
                }
            }
        }
        File("build/diagnostics.csv").writeText(diagnosticsVisibility.joinToString("\n", postfix = "\n"))
        File("build/controls.csv").writeText(rows.joinToString("\n", postfix = "\n"))
    }

    private fun SemanticsNode.ancestors() = generateSequence(parent) { it.parent }
}
