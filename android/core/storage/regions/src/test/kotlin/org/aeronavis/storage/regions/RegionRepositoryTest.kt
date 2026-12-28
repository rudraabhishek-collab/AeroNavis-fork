package org.aeronavis.storage.regions

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.aeronavis.storage.transfer.ArchiveSource
import org.aeronavis.storage.transfer.RegionTransfer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.HexFormat
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.*

private const val REGION = "in-del-pragati-v1"
private fun sign(bytes: ByteArray): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec("test-only-signing-secret".toByteArray(), "HmacSHA256"))
    return HexFormat.of().formatHex(mac.doFinal(bytes))
}

private val verifier = RegionTransfer.SignatureVerifier { id, bytes, signature ->
    id == "test-fixture-key-1" && signature == sign(bytes)
}

private class Fixture(val base: Path) {
    val catalog = base.resolve("catalog")
    val staging = base.resolve("transfer")
    suspend fun open(checks: (Path, String) -> Unit = ::checkPilot) =
        RegionRepository.open(catalog, staging, verifier,
            builder = { Room.databaseBuilder<RegionDatabase>(it.toString()) }, checks = checks)

    fun stage(sequence: Long): Pair<RegionTransfer.Request, RegionTransfer.Staged> {
        val output = ByteArrayOutputStream()
        ZipFile("../transfer/src/test/resources/pilot.zip").use { pilot ->
            val manifest = pilot.getInputStream(pilot.getEntry("manifest.json")).reader().readText()
                .replace("\"version\":\"2026.12.24\"", "\"version\":\"v$sequence\"")
                .replace("\"release_sequence\":1", "\"release_sequence\":$sequence").toByteArray()
            ZipOutputStream(output).use { zip ->
                for (entry in pilot.entries()) {
                    zip.putNextEntry(ZipEntry(entry.name))
                    when (entry.name) {
                        "manifest.json" -> zip.write(manifest)
                        "manifest.sig" -> zip.write(sign(manifest).toByteArray())
                        else -> pilot.getInputStream(entry).use { it.copyTo(zip) }
                    }
                }
            }
        }
        val req = RegionTransfer.Request(REGION, "v$sequence", output.size().toLong(), 552, 0)
        val source = ArchiveSource.local { output.toByteArray().inputStream() }
        return req to RegionTransfer(staging, verifier).stage(req, source, { false }, {})
    }

    suspend fun install(repo: RegionRepository, sequence: Long): Snapshot {
        val (request, staged) = stage(sequence)
        return repo.activate(request, staged)
    }
}

object CrashProbe {
    @JvmStatic fun main(args: Array<String>): Unit = runBlocking {
        val fixture = Fixture(Path.of(args[0]))
        val repo = fixture.open()
        repo.boundary = { if (it == args[1]) Runtime.getRuntime().halt(73) }
        fixture.install(repo, 2)
        error("Missed crash boundary")
    }
}

class RegionRepositoryTest {
    @get:Rule val temp = TemporaryFolder()
    private fun fixture() = Fixture(temp.newFolder().toPath().toRealPath())

    @Test fun leasesAndDeferredDeletion() = runBlocking {
        val f = fixture()
        val repo = f.open()
        val one = f.install(repo, 1)
        val a = repo.pin(REGION)!!
        val b = repo.pin(REGION)!!
        val two = f.install(repo, 2)
        val c = repo.pin(REGION)!!
        assertEquals(one, a.snapshot)
        assertEquals(two, c.snapshot)
        repo.remove(REGION, "v1")
        a.close()
        a.close()
        assertTrue(b.snapshot.directory.resolve("ATTRIBUTION.txt").readText().contains("ODbL"))
        b.close()
        assertFalse(one.directory.exists())
        c.close()
        repo.close()
    }

    @Test fun removalDetachesActiveButKeepsItsFilesUntilClose() = runBlocking {
        val f = fixture()
        val repo = f.open()
        val first = f.install(repo, 1)
        val lease = repo.pin(REGION)!!
        repo.remove(REGION, "v1")
        assertNull(repo.pin(REGION))
        assertTrue(first.directory.exists())
        lease.close()
        assertFalse(first.directory.exists())
        repo.close()
        val reopened = f.open()
        assertEquals(1L, reopened.database.regions().floor(REGION))
        reopened.close()
    }

    @Test fun restartBeforePickupAndFailedOfflineChecks() = runBlocking {
        val f = fixture()
        val first = f.open()
        f.install(first, 1)
        val (req, staged) = f.stage(2)
        first.close()
        val bad = f.open { path, region ->
            checkPilot(path, region)
            require(path != staged.directory()) { "Label check failed" }
        }
        val failure = runCatching { bad.activate(req) }.exceptionOrNull()
        assertEquals("Label check failed", failure?.message)
        assertEquals("v1", bad.database.regions().active(REGION)!!.version)
        bad.close()
        val recovered = f.open()
        assertEquals("v2", recovered.activate(req).version)
        assertFalse(staged.directory().exists())
        recovered.close()
    }

    @Test fun databaseRejectsActiveQuarantineAndDowngrade() = runBlocking {
        val f = fixture()
        val repo = f.open()
        val row = f.install(repo, 2)
        val dao = repo.database.regions()
        assertTrue(runCatching { dao.quarantine(row.directory.name) }.isFailure)
        assertTrue(runCatching { dao.advance(Floor(REGION, 1)) }.isFailure)
        assertTrue(runCatching { dao.select(dao.active(REGION)!!.copy(version = "missing")) }.isFailure)
        assertEquals(2L, dao.floor(REGION))
        repo.close()
    }

    @Test fun actualProcessDeathAtEachBoundary() = runBlocking {
        for (point in listOf("moved", "beforeCommit", "committed")) {
            val f = fixture()
            val original = f.open()
            f.install(original, 1)
            original.close()
            val child = ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("probe.classpath"), CrashProbe::class.java.name,
                f.base.toString(), point
            ).inheritIO().start()
            try {
                assertTrue(child.waitFor(30, TimeUnit.SECONDS))
                assertEquals(point, 73, child.exitValue())
            } finally { child.destroyForcibly() }
            val repo = f.open()
            val lease = repo.pin(REGION)!!
            val expected = if (point == "committed") 2 else 1
            assertEquals("v$expected", lease.snapshot.version)
            assertEquals(expected, f.catalog.resolve("packs").listDirectoryEntries().size)
            assertEquals(expected.toLong(), repo.database.regions().floor(REGION))
            lease.close()
            repo.close()
        }
    }

    @Test fun corruptCurrentFallsBackWithoutDowngrade() = runBlocking {
        val f = fixture()
        val repo = f.open()
        val one = f.install(repo, 1)
        val two = f.install(repo, 2)
        repo.close()
        two.directory.resolve("search/names.json").writeText("broken")
        val reopened = f.open()
        val lease = reopened.pin(REGION)!!
        assertEquals(one, lease.snapshot)
        lease.close()
        val dao = reopened.database.regions()
        assertEquals("quarantined", dao.versions().first().state)
        assertEquals(2L, dao.active(REGION)!!.max_release_seq)
        reopened.remove(REGION, "v2")
        val failure = runCatching { f.install(reopened, 2) }.exceptionOrNull()
        assertEquals("Stale release", failure?.message)
        one.directory.resolve("manifest.sig").deleteExisting()
        assertNull(reopened.pin(REGION))
        assertNull(dao.active(REGION))
        assertEquals(2L, dao.floor(REGION))
        reopened.close()
    }

    @Test fun tamperedStagingCannotSwitchPointer() = runBlocking {
        val f = fixture()
        val repo = f.open()
        f.install(repo, 1)
        val (req, staged) = f.stage(2)
        staged.directory().resolve("routing/car_graph.json").writeText("{}")
        val error = runCatching { repo.activate(req, staged) }.exceptionOrNull()
        assertTrue(error is RegionTransfer.Failure)
        assertEquals("v1", repo.database.regions().active(REGION)!!.version)
        repo.close()
    }

    @Test fun migrateMissingFiles() = runBlocking { migrate(false) }
    @Test fun migrateReadablePriorRollback() = runBlocking { migrate(true) }

    private suspend fun migrate(readable: Boolean) {
        val f = fixture()
        val path = f.catalog.createDirectories().resolve("regions.db")
        val id = "00000000-0000-0000-0000-000000000000"
        val pack = f.stage(1).second.directory()
        val digest = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(pack.resolve("manifest.json").readBytes())
        )
        if (readable) pack.moveTo(f.catalog.resolve("packs").createDirectories().resolve(id))
        val schema = Path.of("schemas", RegionDatabase::class.java.name, "1.json").readText()
        val entities = JsonParser.parseString(schema).asJsonObject["database"].asJsonObject["entities"].asJsonArray
        BundledSQLiteDriver().open(path.toString()).use { db ->
            for (entity in entities) {
                val table = entity.asJsonObject
                fun create(sql: String) = db.execSQL(sql.replace("${'$'}{TABLE_NAME}", table["tableName"].asString))
                create(table["createSql"].asString)
                table["indices"].asJsonArray.forEach { create(it.asJsonObject["createSql"].asString) }
            }
            db.execSQL("PRAGMA user_version=1")
            db.execSQL("""INSERT INTO region_version VALUES ('$REGION','v1',1,552,
                '$id','manifest.json','2026-12-24',
                'synthetic-car-graph-v1','$digest','verified',1,1,1)""")
            db.execSQL("INSERT INTO active_region VALUES ('$REGION','v1',7,1,1)")
        }
        val migrated = f.open()
        val dao = migrated.database.regions()
        assertEquals(7L, dao.floor(REGION))
        if (readable) {
            val pinned = migrated.pin(REGION)!!
            assertEquals(digest, pinned.snapshot.manifestDigest)
            assertEquals(7L, dao.active(REGION)!!.max_release_seq)
            pinned.close()
        } else {
            assertEquals("quarantined", dao.versions().single().state)
            assertNull(dao.active(REGION))
        }
        migrated.close()
        BundledSQLiteDriver().open(path.toString()).use { db ->
            db.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
            db.prepare("PRAGMA integrity_check").use { assertTrue(it.step()); assertEquals("ok", it.getText(0)) }
        }
    }
}
