package org.aeronavis.regions

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.room.Room
import kotlinx.coroutines.*
import org.aeronavis.storage.regions.RegionDatabase
import org.aeronavis.storage.regions.RegionRepository
import org.aeronavis.storage.transfer.ArchiveSource
import org.aeronavis.storage.transfer.RegionTransfer
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.*

class RegionManagerTest {
    @get:Rule val temp = TemporaryFolder()
    private val root get() = temp.root.toPath().toRealPath()
    private val staging get() = root.resolve("transfer")
    private lateinit var repo: RegionRepository
    private lateinit var manager: RegionManager
    private val state get() = manager.state.value
    private fun source(version: Int) = ArchiveSource.local { Path.of("demo/pilot-$version.zip").inputStream() }

    private suspend fun open(
        offers: List<Offer> = PilotCatalog.offers,
        checks: (Path, String) -> Unit = LocalMap.Companion::verify
    ) {
        repo = RegionRepository.open(root.resolve("catalog"), staging, PilotCatalog.verifier,
            builder = { Room.databaseBuilder<RegionDatabase>(it.toString()) }, checks = checks)
        manager = RegionManager(repo, RegionTransfer(staging, PilotCatalog.verifier), staging, offers)
        manager.refresh()
    }

    @After fun close() = runBlocking {
        manager.close()
        repo.close()
    }

    @Test fun coldStartImportRestartAndRemove() = runBlocking {
        open()
        assertNull(state.map)
        manager.start(source(1))
        assertEquals(Phase.IDLE, state.phase)
        close()
        open()
        val map = requireNotNull(state.map)
        assertEquals("pilot-1", map.version)
        assertTrue(map.credits.contains("ODbL"))
        assertEquals(listOf("Pragati Maidan"), map.visible(Bounds(0f, 300f, 500f, 600f)).map { it.label })
        assertEquals(4, map.visible(LocalMap.full).size)
        manager.remove()
        assertNull(state.map)
        assertEquals("pilot-2", state.offer?.version)
    }

    @Test fun insufficientSpaceKeepsMap() = runBlocking {
        open()
        manager.start(source(1))
        close()
        val huge = PilotCatalog.offers.last().copy(expandedBytes = 1L shl 55)
        open(listOf(huge))
        manager.start(source(2))
        assertTrue(state.message.orEmpty().contains("space"))
        assertEquals("pilot-1", state.map?.version)
    }

    @Test fun interruptedUpdateResumesAfterRestart() = runBlocking {
        val bytes = Path.of("demo/pilot-2.zip").readBytes()
        val offsets = mutableListOf<Long>()
        val remote = ArchiveSource { offset, _, _ ->
            offsets.add(offset)
            val end = if (offset == 0L) 2300 else bytes.size
            ArchiveSource.Response(bytes.copyOfRange(offset.toInt(), end).inputStream(), offset, "same")
        }
        val offers = listOf(PilotCatalog.offers.first(), PilotCatalog.offers.last().copy(download = remote))
        open(offers)
        manager.start(source(1))
        manager.start(remote)
        assertEquals(Phase.PAUSED, state.phase)
        assertEquals("pilot-1", state.map?.version)
        close()
        open(offers)
        assertEquals(2300L, state.received)
        manager.retry()
        assertEquals(listOf(0L, 2300L), offsets)
        assertEquals("pilot-2", state.map?.version)
    }

    @Test fun cancelBeforeReading() = runBlocking {
        open()
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val job = launch(Dispatchers.IO) {
            manager.start(ArchiveSource.local {
                entered.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
                Path.of("demo/pilot-1.zip").inputStream()
            })
        }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        manager.cancel()
        resume.countDown()
        job.join()
        assertEquals(Phase.IDLE, state.phase)
        assertNull(state.map)
        assertFalse(staging.resolve("in-del-pragati-v1/pilot-1/archive.part").exists())
    }

    @Test fun missingLabelsCannotBeReady() = runBlocking {
        open()
        val dir = root.resolve("broken").createDirectories()
        val map = dir.resolve("tiles").createDirectories().resolve("region_tiles.json")
        map.writeText("{}")
        dir.resolve("manifest.json").writeText("""{"coverage_polygon":[[[1,2],[3,4]]]}""")
        assertThrows(MissingLabels::class.java) { LocalMap.read(dir) }
        assertNull(state.map)
    }

    @Test fun rejectedLabelsPreserveVersionAndRetry() = runBlocking {
        var reject = true
        open { path, region ->
            LocalMap.verify(path, region)
            if (reject && path.endsWith("pilot-2/verified")) throw MissingLabels()
        }
        manager.start(source(1))
        manager.start(source(2))
        assertEquals(Phase.FAILED, state.phase)
        assertTrue(state.message.orEmpty().contains("labels"))
        assertEquals("pilot-1", state.map?.version)
        assertEquals(1L, repo.releaseFloor(PilotCatalog.offers.first().region))
        reject = false
        manager.retry()
        assertEquals("pilot-2", state.map?.version)
    }

    @Test fun captures() = runBlocking {
        open()
        capture("empty", state)
        capture("transferring", state.copy(phase = Phase.TRANSFERRING, received = 2870))
        manager.start(source(1))
        assertNotNull(state.map)
        capture("ready", state)
        manager.start(ArchiveSource { _, _, _ -> throw RegionTransfer.Failure(RegionTransfer.Code.RESPONSE) })
        assertEquals(Phase.FAILED, state.phase)
        assertEquals("pilot-1", state.map?.version)
        capture("failed", state)
        capture("large-text", state, 1.6f)
        manager.start(source(2))
        assertEquals("pilot-2", state.map?.version)
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun capture(name: String, state: RegionState, scale: Float = 1f) {
        val dir = Path.of("build/screens").createDirectories()
        for ((width, height) in listOf(412 to 892, 892 to 412)) {
            val scene = ImageComposeScene(width, height, Density(1f, scale)) {
                MaterialTheme { RegionScreen(state, LocalDate.of(2026, 12, 28), sample = true) {} }
            }
            try {
                val orientation = if (height > width) "portrait" else "landscape"
                scene.render().use { image ->
                    image.encodeToData()!!.use { dir.resolve("$name-$orientation.png").writeBytes(it.bytes) }
                }
            } finally { scene.close() }
        }
    }
}
