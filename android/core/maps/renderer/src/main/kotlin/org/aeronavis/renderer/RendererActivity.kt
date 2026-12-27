package org.aeronavis.renderer

import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import io.github.dellisd.spatialk.geojson.Position
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.rememberCameraState
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.style.BaseStyle

private val requests = AtomicInteger()
private val center = CameraPosition(target = Position(77.23388671875, 28.61345942400442), zoom = 14.0)

class RendererActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val omitHindi = intent.getBooleanExtra("omitHindi", false)
        setContent {
            var result by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                val missing = withContext(Dispatchers.IO) {
                    verifySnapshot { path ->
                        if (omitHindi && path == HINDI) throw FileNotFoundException(path)
                        assets.open("$ROOT/$path").use { it.readBytes() }
                    }
                }
                if (missing == null) {
                    MapLibre.getInstance(applicationContext)
                    HttpRequestUtil.setOkHttpClient(OkHttpClient.Builder().addInterceptor {
                        requests.incrementAndGet()
                        throw IOException("Remote map request blocked")
                    }.build())
                }
                result = missing.orEmpty()
            }
            MaterialTheme {
                Surface(color = Color(0xfff8fafc), modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        Text("Offline map lab", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                        when (result) {
                            null -> Text("Checking snapshot…", Modifier.padding(16.dp))
                            "" -> PilotMap(Modifier.weight(1f))
                            else -> Text("Incomplete pack · $result", Modifier.padding(16.dp), color = Color(0xff991b1b))
                        }
                        Text("AeroNavis · Synthetic map (MIT) · Noto (OFL)", Modifier.padding(12.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private fun peakRss(): String = try {
    File("/proc/self/status").useLines { lines ->
        lines.firstOrNull { it.startsWith("VmHWM:") }?.substringAfter(':')?.trim() ?: "unknown"
    }
} catch (_: IOException) {
    "unknown"
}

@Composable
private fun PilotMap(modifier: Modifier) {
    val camera = rememberCameraState(center)
    var first by remember { mutableStateOf<Long?>(null) }
    var counts by remember { mutableStateOf("Awaiting symbols") }
    var failed by remember { mutableStateOf(false) }
    var peak by remember { mutableStateOf("…") }
    var blocked by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            blocked = requests.get()
            peak = withContext(Dispatchers.IO) { peakRss() }
            delay(500)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val viewport = DpRect(0.dp, 0.dp, maxWidth, maxHeight)
        MaplibreMap(
            modifier = Modifier.fillMaxSize(),
            baseStyle = BaseStyle.Uri("asset://$ROOT/style.json"),
            cameraState = camera,
            zoomRange = 14f..16f,
            onMapLoadFailed = { failed = true },
        )
        LaunchedEffect(viewport, camera) {
            while (true) {
                camera.projection?.let { projection ->
                    val labels = projection.queryRenderedFeatures(viewport, setOf("places")).size
                    val markers = projection.queryRenderedFeatures(viewport, setOf("markers")).size
                    if (labels > 0 && first == null) {
                        first = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
                    }
                    counts = "$labels labels · $markers markers"
                }
                delay(if (first == null) 50L else 250L)
            }
        }
    }
    Row {
        TextButton(onClick = { camera.position = center }) { Text("Reset") }
        TextButton(onClick = { camera.position = center.copy(target = Position(77.2299, 28.6173), zoom = 15.0) }) {
            Text("West")
        }
        TextButton(onClick = { camera.position = center.copy(target = Position(77.2379, 28.6096), zoom = 15.0) }) {
            Text("East")
        }
    }
    val status = when {
        blocked > 0 -> "Remote requests blocked"
        failed -> "Map load failed"
        else -> counts
    }
    Text("$ROOT · $status\nFirst label: ${first?.let { "$it ms" } ?: "pending"} · HTTP: $blocked\nPeak RSS: $peak",
        Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium)
}
