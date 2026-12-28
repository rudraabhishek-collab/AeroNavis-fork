package org.aeronavis.app

import android.app.Application
import android.net.Uri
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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.aeronavis.regions.Action
import org.aeronavis.regions.LocalMap
import org.aeronavis.regions.Phase as MapPhase
import org.aeronavis.regions.PilotCatalog
import org.aeronavis.regions.RegionManager
import org.aeronavis.regions.RegionScreen
import org.aeronavis.regions.RegionState
import org.aeronavis.storage.regions.RegionDatabase
import org.aeronavis.storage.regions.RegionRepository
import org.aeronavis.storage.transfer.ArchiveSource
import org.aeronavis.storage.transfer.RegionTransfer
import java.io.FileNotFoundException
import java.time.LocalDate

class RegionActivity : ComponentActivity() {
    private val model by viewModels<RegionModel>()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsState()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                if (it != null) model.importFile(it)
            }
            MaterialTheme {
                RegionScreen(state, LocalDate.now(), sample = true) { action ->
                    when (action) {
                        Action.BACK -> finish()
                        Action.IMPORT -> picker.launch(arrayOf("application/zip", "application/octet-stream"))
                        else -> model.handle(action)
                    }
                }
            }
        }
    }
}

class RegionModel(private val app: Application) : AndroidViewModel(app) {
    val state = MutableStateFlow(RegionState())
    private var manager: RegionManager? = null

    init { connect() }

    private fun connect() {
        if (manager != null) return
        state.value = RegionState()
        viewModelScope.launch {
            val root = app.noBackupFilesDir.toPath().resolve("region-demo")
            val staging = root.resolve("staging")
            var repo: RegionRepository? = null
            try {
                withContext(Dispatchers.IO) {
                    repo = RegionRepository.open(root.resolve("catalog"), staging, PilotCatalog.verifier,
                        builder = { Room.databaseBuilder(app, RegionDatabase::class.java, it.toString()) },
                        checks = LocalMap.Companion::verify)
                }
                val controller = RegionManager(requireNotNull(repo),
                    RegionTransfer(staging, PilotCatalog.verifier), staging, PilotCatalog.offers)
                manager = controller
                controller.refresh()
                controller.state.collect { state.value = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = RegionState(MapPhase.FAILED, message = "Map storage unavailable. Try reopening.")
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    manager?.close()
                    repo?.close()
                }
                manager = null
            }
        }
    }

    fun importFile(uri: Uri) {
        viewModelScope.launch {
            manager?.start(ArchiveSource.local {
                app.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
            })
        }
    }

    fun handle(action: Action) {
        val controller = manager
        if (controller == null) {
            if (action == Action.RETRY) connect()
            return
        }
        viewModelScope.launch {
            when (action) {
                Action.SAMPLE -> state.value.offer?.let { offer ->
                    controller.start(ArchiveSource.local { app.assets.open("${offer.version}.zip") })
                }
                Action.DOWNLOAD -> state.value.offer?.download?.let { controller.start(it) }
                Action.CANCEL -> controller.cancel()
                Action.RETRY -> controller.retry()
                Action.REMOVE -> controller.remove()
                else -> Unit
            }
        }
    }
}
