package org.aeronavis.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.aeronavis.maps.search.Place
import org.aeronavis.maps.search.Point
import java.util.Locale

sealed interface PreviewAction {
    data object Back : PreviewAction
    data class QueryChanged(val query: String) : PreviewAction
    data class SelectPlace(val place: Place) : PreviewAction
    data class DropPin(val point: Point, val label: String) : PreviewAction
    data object PreviewRoute : PreviewAction
    data object StartGuidance : PreviewAction
    data object DismissGuidanceGate : PreviewAction
    data object OpenLocationSettings : PreviewAction
    data object RequestPermission : PreviewAction
}

private val ink = Color(0xff162f42)
private val teal = Color(0xff00675f)
private val tealSoft = Color(0xffdff0ee)
private val muted = Color(0xff455f70)
private val warning = Color(0xff90400d)
private val warningSoft = Color(0xffffebd9)
private val surfaceBg = Color(0xfff5f8fa)
private val rounded = RoundedCornerShape(14.dp)

@Composable
fun PreviewScreen(
    state: PreviewState,
    beforeStart: @Composable () -> Unit = {},
    act: (PreviewAction) -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = surfaceBg, contentColor = ink) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= 680.dp
            val controls: @Composable ColumnScope.() -> Unit = {
                Header(state) { act(PreviewAction.Back) }
                if (!wide) PreviewMapCard(state)
                OfflineBanner()
                ErrorBanner(state)
                EndpointSummary(state)
                if (state.routePhase == PreviewPhase.LOADING) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(rounded),
                        color = teal,
                        trackColor = Color(0xffcfe1df)
                    )
                    Text("Calculating offline car route…", color = muted, fontSize = 14.sp)
                }
                if (state.route == null) {
                    SearchBlock(state, act)
                }
                state.route?.let { RouteCard(it) }
                beforeStart()
                ActionButtons(state, act)
                if (state.route != null) {
                    SearchBlock(state, act)
                }
            }
            val scroll = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.weight(1.05f).then(scroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = controls
                    )
                    Column(
                        Modifier.weight(1f).padding(14.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PreviewMapCard(state)
                        state.credits.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = muted, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().then(scroll),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    controls()
                    state.credits.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = muted, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
        }
    }

    val gate = state.guidanceGate
    if (gate is GuidanceGate.Blocked) {
        AlertDialog(
            onDismissRequest = { act(PreviewAction.DismissGuidanceGate) },
            title = { Text(gate.title, color = ink, fontWeight = FontWeight.Bold) },
            text = { Text(gate.explanation, color = muted) },
            confirmButton = {
                when {
                    gate.needsPermission -> TextButton({
                        act(PreviewAction.DismissGuidanceGate)
                        act(PreviewAction.RequestPermission)
                    }) { Text("Allow precise location", color = teal) }
                    gate.needsLocationEnabled -> TextButton({
                        act(PreviewAction.DismissGuidanceGate)
                        act(PreviewAction.OpenLocationSettings)
                    }) { Text("Location settings", color = teal) }
                    else -> TextButton({ act(PreviewAction.DismissGuidanceGate) }) {
                        Text("Keep previewing", color = teal)
                    }
                }
            },
            dismissButton = {
                if (gate.needsPermission || gate.needsLocationEnabled) {
                    TextButton({ act(PreviewAction.DismissGuidanceGate) }) {
                        Text("Keep previewing", color = muted)
                    }
                }
            }
        )
    }
}

@Composable
private fun Header(state: PreviewState, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text("‹  Back", color = teal) }
        Spacer(Modifier.weight(1f))
        Text("ROUTE PREVIEW", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = muted)
    }
    Text("Plan offline", fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
    val version = state.regionVersion.ifBlank { "unpinned" }
    Text("${state.regionId.ifBlank { "Installed region" }}   ·   $version", color = muted, fontSize = 14.sp)
}

@Composable
private fun OfflineBanner() {
    Row(
        Modifier.fillMaxWidth().background(tealSoft, rounded).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Offline preview · No location permission needed",
            color = teal,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun EndpointSummary(state: PreviewState) {
    Column(
        Modifier.fillMaxWidth().background(Color.White, rounded).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val start = state.manualStart
        Text("MANUAL START (NOT LIVE GPS)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = muted)
        Text(
            start?.let { "${it.label} · ${it.locality}" } ?: "No manual start selected",
            fontWeight = FontWeight.SemiBold,
            color = ink
        )
        HorizontalDivider()
        val dest = state.destination
        Text("DESTINATION", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = muted)
        Text(
            dest?.let { "${it.label} · ${it.locality}" } ?: "Search a place or drop a pin",
            fontWeight = FontWeight.SemiBold,
            color = ink
        )
    }
}

@Composable
private fun SearchBlock(state: PreviewState, act: (PreviewAction) -> Unit) {
    OutlinedTextField(
        value = state.query,
        onValueChange = { act(PreviewAction.QueryChanged(it)) },
        label = { Text("Search installed places") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = rounded
    )
    if (state.searchLoading) {
        Text("Searching local index…", color = muted, fontSize = 13.sp)
    }
    state.searchUnavailable?.let {
        Text(it, color = warning, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
    if (state.hasAmbiguousResults) {
        Text(
            "Multiple places share this name. Choose the locality below.",
            color = teal,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
    if (state.searchEmpty && state.searchResults.isEmpty() && state.searchUnavailable == null) {
        Text("No matching local places found. Try dropping a pin inside coverage.", color = muted, fontSize = 13.sp)
    }
    if (state.searchResults.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().background(Color.White, rounded).padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (place in state.searchResults) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { act(PreviewAction.SelectPlace(place)) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(place.displayText, fontWeight = FontWeight.SemiBold, color = ink)
                        val detail = buildString {
                            append(place.locality)
                            append(" · ")
                            append(place.id.key)
                            if (place.missingGlyphs) append(" · fallback script")
                        }
                        Text(detail, fontSize = 12.sp, color = muted)
                    }
                    Text("Select", color = teal, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(state: PreviewState) {
    val title = state.errorTitle ?: return
    Column(
        Modifier.fillMaxWidth().background(warningSoft, rounded).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, color = warning, fontWeight = FontWeight.Bold)
        state.errorExplanation?.let { Text(it, color = warning, fontSize = 14.sp) }
        if (state.manualStart != null) {
            Text("Your last valid manual start is still kept.", color = warning, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RouteCard(route: RoutePreview) {
    Column(
        Modifier.fillMaxWidth().background(Color.White, rounded).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatDistance(route.totalDistanceM),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = teal
            )
            Spacer(Modifier.weight(1f))
            Text(
                "Pack ${route.regionVersion}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = muted
            )
        }
        Text("${route.maneuvers.size} maneuver(s) · Offline preview only", fontSize = 13.sp, color = muted)
        HorizontalDivider()
        for ((idx, step) in route.maneuvers.withIndex()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${idx + 1}.", fontWeight = FontWeight.Bold, color = teal, modifier = Modifier.width(24.dp))
                Text(step.instruction, color = ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(formatDistance(step.distanceM), color = muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ActionButtons(state: PreviewState, act: (PreviewAction) -> Unit) {
    Button(
        onClick = { act(PreviewAction.PreviewRoute) },
        enabled = state.canPreviewRoute,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = rounded,
        colors = ButtonDefaults.buttonColors(containerColor = teal)
    ) {
        Text("Preview route", fontWeight = FontWeight.SemiBold)
    }
    OutlinedButton(
        onClick = { act(PreviewAction.StartGuidance) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = rounded
    ) {
        Text("Start guidance", color = ink, fontWeight = FontWeight.SemiBold)
    }
    Text(
        "Preview uses your manual start without location access. Start guidance requires precise location and a live car fix.",
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = muted
    )
}

@Composable
private fun PreviewMapCard(state: PreviewState) {
    val allPoints = state.coverageRings.flatten() + state.nodePoints.values
    val minLng = allPoints.minOfOrNull { it.longitude } ?: 77.21
    val maxLng = allPoints.maxOfOrNull { it.longitude } ?: 77.28
    val minLat = allPoints.minOfOrNull { it.latitude } ?: 28.60
    val maxLat = allPoints.maxOfOrNull { it.latitude } ?: 28.64
    val padLng = ((maxLng - minLng) * 0.08).coerceAtLeast(0.002)
    val padLat = ((maxLat - minLat) * 0.08).coerceAtLeast(0.002)

    Box(
        Modifier.fillMaxWidth()
            .aspectRatio(1.65f)
            .clip(rounded)
            .background(Color(0xffe4e9e6))
            .semantics { contentDescription = "Offline route preview map" }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            fun screen(p: Point): Offset {
                val x = ((p.longitude - (minLng - padLng)) / ((maxLng + padLng) - (minLng - padLng))).toFloat()
                val y = (1.0 - (p.latitude - (minLat - padLat)) / ((maxLat + padLat) - (minLat - padLat))).toFloat()
                return Offset(x * size.width, y * size.height)
            }

            // Exterior coverage ring + excluded hole ring(s)
            state.coverageRings.forEachIndexed { idx, ring ->
                if (ring.size >= 3) {
                    val path = Path().apply {
                        val first = screen(ring.first())
                        moveTo(first.x, first.y)
                        ring.drop(1).forEach { lineTo(screen(it).x, screen(it).y) }
                        close()
                    }
                    if (idx == 0) {
                        drawPath(path, Color(0xffeef6f1))
                        drawPath(path, teal, style = Stroke(width = 2.dp.toPx()))
                    } else {
                        drawPath(path, Color(0xffdfccc0))
                        drawPath(
                            path,
                            warning,
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                        )
                    }
                }
            }

            // Route geometry polyline
            val routeNodes = state.route?.geometryNodes.orEmpty()
            val routePts = routeNodes.mapNotNull { state.nodePoints[it] }
            if (routePts.size >= 2) {
                routePts.zipWithNext { a, b ->
                    drawLine(Color.White, screen(a), screen(b), 9.dp.toPx(), StrokeCap.Round)
                    drawLine(teal, screen(a), screen(b), 5.dp.toPx(), StrokeCap.Round)
                }
            }

            // Nodes
            state.nodePoints.values.forEach { pt ->
                drawCircle(Color(0xff5b7180), radius = 4.dp.toPx(), center = screen(pt))
            }

            // Manual start & destination pins
            state.manualStart?.let {
                drawCircle(Color.White, radius = 9.dp.toPx(), center = screen(it.point))
                drawCircle(Color(0xff1d4ed8), radius = 6.dp.toPx(), center = screen(it.point))
            }
            state.destination?.let {
                drawCircle(Color.White, radius = 9.dp.toPx(), center = screen(it.point))
                drawCircle(warning, radius = 6.dp.toPx(), center = screen(it.point))
            }
        }
        if (state.coverageRings.isEmpty()) {
            Text(
                "No region map loaded",
                Modifier.align(Alignment.Center),
                color = muted,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun formatDistance(meters: Double): String =
    if (meters >= 1000.0) String.format(Locale.ROOT, "%.2f km", meters / 1000.0)
    else String.format(Locale.ROOT, "%.0f m", meters)
