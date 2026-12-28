package org.aeronavis.regions

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class Action { DOWNLOAD, IMPORT, SAMPLE, CANCEL, RETRY, REMOVE, BACK }

private val ink = Color(0xff162f42)
private val teal = Color(0xff00675f)
private val muted = Color(0xff455f70)
private val warning = Color(0xff90400d)
private val rounded = RoundedCornerShape(14.dp)

@Composable
fun RegionScreen(state: RegionState, today: LocalDate, sample: Boolean = false, act: (Action) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val map = state.map
    Surface(Modifier.fillMaxSize(), color = Color(0xfff5f8fa), contentColor = ink) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= 680.dp
            val panel: @Composable ColumnScope.() -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { act(Action.BACK) }) { Text("‹  Back", color = teal) }
                    Spacer(Modifier.weight(1f))
                    Text("OFFLINE MAPS", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = muted)
                }
                Text("Pragati Maidan", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                Text("New Delhi   /   Synthetic pilot", color = muted)
                if (map != null) {
                    Text("✓  Ready offline   ·   ${map.version}", color = teal, fontWeight = FontWeight.Bold)
                }
                if (!wide) MapPanel(map)
                state.message?.let { message ->
                    Column(Modifier.fillMaxWidth().background(Color(0xffffebd9), rounded).padding(14.dp)) {
                        Text(message, color = warning, fontWeight = FontWeight.SemiBold)
                        if (map != null) Text("Your installed map is still available.", color = warning)
                    }
                }
                when (state.phase) {
                    Phase.OPENING -> Text("Checking installed maps…")
                    Phase.VERIFYING -> Text("Verifying and reopening map…")
                    Phase.TRANSFERRING -> {
                        val total = requireNotNull(state.offer).archiveBytes
                        val fraction = (state.received.toFloat() / total).coerceIn(0f, 1f)
                        Text("Transferring   ·   ${(fraction * 100).toInt()}%", fontWeight = FontWeight.Bold)
                        LinearProgressIndicator(progress = { fraction }, color = teal, trackColor = Color(0xffcfe1df),
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(rounded))
                        Text("${state.received} of $total bytes", color = muted)
                        OutlinedButton({ act(Action.CANCEL) }) { Text("Cancel transfer", color = teal) }
                    }
                    else -> Unit
                }
                if (!state.busy) {
                    if (state.message != null) {
                        Primary(if (state.phase == Phase.PAUSED) "Resume" else "Retry") { act(Action.RETRY) }
                    }
                    val offer = state.offer
                    if (offer != null) {
                        if (offer.download != null && state.message == null) {
                            Primary(if (map == null) "Download map" else "Download update") { act(Action.DOWNLOAD) }
                        }
                        if (sample && (state.message == null || !state.canRetry)) {
                            Primary(if (map == null) "Install sample map" else "Install sample update") {
                                act(Action.SAMPLE)
                            }
                        }
                        OutlinedButton({ act(Action.IMPORT) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = rounded) { Text("Import local ZIP", color = teal) }
                        if (map == null) Text("English  ·  ${offer.expandedBytes} bytes expanded", color = muted)
                        Text(String.format(Locale.ROOT, "%.2f MiB free space needed for %s",
                            offer.requiredBytes / 1048576.0, offer.version), fontSize = 14.sp, color = muted)
                    }
                }
                if (map == null && state.phase == Phase.IDLE && state.offer == null) {
                    Text("No newer release is available. Previously removed versions cannot be reinstalled.", color = muted)
                }
                if (map != null) {
                    HorizontalDivider()
                    Text("Coverage", fontWeight = FontWeight.Bold)
                    Text(map.extent, color = muted, fontSize = 14.sp)
                    Text("Source ${map.date}  ·  ${ChronoUnit.DAYS.between(map.date, today)} days old",
                        color = muted, fontSize = 14.sp)
                    Text("${map.language}  ·  ${map.bytes} bytes installed", color = muted, fontSize = 14.sp)
                    if (!state.busy) TextButton({ confirm = true }) { Text("Remove map", color = warning) }
                }
            }
            val scroll = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)
            if (wide) Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).then(scroll), verticalArrangement = Arrangement.spacedBy(10.dp), content = panel)
                Column(Modifier.weight(1.2f).padding(14.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) { MapPanel(map) }
            } else Column(Modifier.fillMaxSize().then(scroll), verticalArrangement = Arrangement.spacedBy(10.dp),
                content = panel)
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Remove this map?") },
        text = { Text("New trips will need another verified release. Active trips keep their current map.") },
        confirmButton = { TextButton({ confirm = false; act(Action.REMOVE) }) { Text("Remove") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Keep map") } })
}

@Composable
private fun Primary(label: String, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = rounded,
        colors = ButtonDefaults.buttonColors(containerColor = teal)) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MapPanel(map: LocalMap?) {
    if (map == null) {
        Column(Modifier.fillMaxWidth().background(Color(0xffe3eeef), rounded).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Canvas(Modifier.size(60.dp)) {
                val w = size.width
                for (i in 0..2) {
                    val x = i * w / 3
                    val top = if (i == 1) 0f else w * .12f
                    drawRect(if (i == 1) teal else Color(0xff58a399), Offset(x, top), Size(w * .30f, w * .72f))
                }
                drawLine(Color.White, Offset(0f, w * .6f), Offset(w * .96f, w * .28f), 3.dp.toPx())
            }
            Text("No map installed", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Import a verified region to see its streets and labels without a connection.", color = muted)
        }
        return
    }
    var zoom by remember(map) { mutableFloatStateOf(1f) }
    var center by remember(map) { mutableStateOf(Offset(.5f, .5f)) }
    val radius = .5f / zoom
    val x = center.x.coerceIn(radius, 1f - radius)
    val y = center.y.coerceIn(radius, 1f - radius)
    val view = Bounds((x - radius) * 1000, (y - radius) * 600, (x + radius) * 1000, (y + radius) * 600)
    val features = map.visible(view)
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.65f).clip(rounded)
        .background(Color(0xffe4e9e6)).pointerInput(map) {
            detectTransformGestures { _, pan, scale, _ ->
                zoom = (zoom * scale).coerceIn(1f, 4f)
                val r = .5f / zoom
                center = Offset((center.x - pan.x / size.width / zoom).coerceIn(r, 1f - r),
                    (center.y - pan.y / size.height / zoom).coerceIn(r, 1f - r))
            }
        }) {
        val width = maxWidth
        val height = maxHeight
        fun px(v: Float) = (v - view.left) / (view.right - view.left)
        fun py(v: Float) = (v - view.top) / (view.bottom - view.top)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Local map" }) {
            fun screen(p: XY) = Offset(px(p.x) * size.width, py(p.y) * size.height)
            fun line(points: List<XY>, color: Color, stroke: Float) {
                points.zipWithNext { a, b ->
                    drawLine(color, screen(a), screen(b), stroke.dp.toPx() * zoom, StrokeCap.Round)
                }
            }
            for (tile in features) {
                val park = tile.park
                drawRect(Color(0xffa4d6aa), Offset(px(park.left) * size.width, py(park.top) * size.height),
                    Size((park.right - park.left) / 1000 * zoom * size.width,
                        (park.bottom - park.top) / 600 * zoom * size.height))
                tile.roads.forEach { line(it, Color.White, 3f) }
            }
            line(map.water, Color(0xff92cdea), 14f)
            line(map.arterial, Color.White, 8f)
            line(map.arterial, Color(0xffefba5d), 4f)
        }
        for (tile in features) {
            val p = tile.position
            if (px(p.x) in 0f..1f && py(p.y) in 0f..1f) {
                Text(tile.label, Modifier.align(Alignment.Center)
                    .offset(width * (px(p.x) - .5f), height * (py(p.y) - .5f))
                    .background(Color(0xf5ffffff), RoundedCornerShape(6.dp)).padding(4.dp),
                    fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ink)
            }
        }
    }
    Text(map.credits, color = muted, fontSize = 12.sp, lineHeight = 16.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ zoom = 1f; center = Offset(.5f, .5f) }) { Text("Fit region", color = teal) }
        Spacer(Modifier.weight(1f))
        OutlinedButton({ zoom = (zoom / 1.5f).coerceAtLeast(1f) }, enabled = zoom > 1) { Text("−", color = muted) }
        Spacer(Modifier.width(8.dp))
        OutlinedButton({ zoom = (zoom * 1.5f).coerceAtMost(4f) }, enabled = zoom < 4) { Text("+", color = teal) }
    }
}
