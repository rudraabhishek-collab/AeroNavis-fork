package org.aeronavis.storage.regions

import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.gson.JsonParser
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.aeronavis.storage.transfer.PackVerifier
import org.aeronavis.storage.transfer.RegionTransfer
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.*
import java.security.MessageDigest
import java.util.UUID

@ConsistentCopyVisibility
data class Snapshot internal constructor(
    val region: String, val version: String, val directory: Path, val manifestDigest: String
)

class RegionLease internal constructor(val snapshot: Snapshot, private val release: suspend () -> Unit) {
    suspend fun close() = withContext(NonCancellable) { release() }
}

/** One owner per private catalog. Run disk operations on a background dispatcher. */
class RegionRepository private constructor(
    root: Path,
    private val staging: Path,
    private val verifier: RegionTransfer.SignatureVerifier,
    private val localVerifier: RegionTransfer.SignatureVerifier,
    private val checks: (Path, String) -> Unit,
    private val owner: FileChannel,
    internal val database: RegionDatabase
) {
    private val dao = database.regions()
    private val lock = Mutex()
    private val readers = mutableMapOf<String, Int>()
    private val pending = mutableSetOf<String>()
    private val packs = root.resolve("packs")
    internal var boundary: (String) -> Unit = {}

    companion object {
        suspend fun open(
            root: Path, staging: Path, verifier: RegionTransfer.SignatureVerifier,
            builder: (Path) -> RoomDatabase.Builder<RegionDatabase>,
            localVerifier: RegionTransfer.SignatureVerifier = verifier,
            checks: (Path, String) -> Unit = ::checkPilot
        ): RegionRepository {
            Files.createDirectories(root)
            Files.createDirectories(staging)
            val owner = FileChannel.open(root.resolve("catalog.lock"), CREATE, WRITE)
            var db: RegionDatabase? = null
            try {
                check(owner.tryLock() != null) { "Catalog already open" }
                val file = root.resolve("regions.db")
                val packs = root.resolve("packs")
                check(!Files.isSymbolicLink(packs))
                check(!Files.exists(packs) || (Files.isRegularFile(file) && Files.size(file) > 0)) { "Missing catalog; recover trusted floor first" }
                db = builder(file)
                    .setDriver(BundledSQLiteDriver())
                    .addMigrations(REGION_MIGRATION_1_2)
                    .addCallback(REGION_CALLBACK)
                    .build()
                val repo = RegionRepository(root, staging.toRealPath(), verifier, localVerifier, checks, owner, db)
                repo.reconcile()
                return repo
            } catch (error: Throwable) {
                db?.close()
                owner.close()
                throw error
            }
        }
    }

    private suspend fun <T> transaction(action: suspend () -> T) =
        database.useWriterConnection { it.immediateTransaction { action() } }

    private suspend fun reconcile() {
        val installed = dao.versions()
        val known = installed.map { it.relative_path }.toSet()
        Files.createDirectories(packs)
        Files.newDirectoryStream(packs).use { paths ->
            for (path in paths) {
                val id = path.fileName.toString()
                if (id !in known && isPackId(id)) erase(path)
            }
        }
        for (region in installed.map { it.region_id }.distinct()) recover(region)
    }

    private fun isPackId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

    private fun erase(path: Path) {
        if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
            Files.newDirectoryStream(path).use { children -> children.forEach { erase(it) } }
        }
        Files.deleteIfExists(path)
    }

    private fun inspect(path: Path, req: RegionTransfer.Request, id: String,
                        trust: RegionTransfer.SignatureVerifier): Installed {
        val raw = PackVerifier.verifyDirectory(path, req, trust)
        val manifest = JsonParser.parseString(raw.toString(Charsets.UTF_8)).asJsonObject
        require(manifest["coverage_polygon"].asJsonArray.size() > 0)
        checks(path, req.region())
        val now = System.currentTimeMillis()
        return Installed(
            req.region(), req.version(), manifest["release_sequence"].asLong,
            manifest["expanded_size_bytes"].asLong, id, "manifest.json",
            manifest["source_date"].asString, manifest["graph_format"].asString,
            MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) },
            "verified", now, now, now
        )
    }

    private fun valid(row: Installed): Boolean {
        if (!isPackId(row.relative_path)) return false
        return try {
            // Local reopen verifies identity against the installed digest, not the network floor.
            val request = RegionTransfer.Request(row.region_id, row.version, 1, row.bytes, 0)
            val current = inspect(packs.resolve(row.relative_path), request, row.relative_path, localVerifier)
            current.manifest_digest == row.manifest_digest && current.release_seq == row.release_seq
        } catch (_: RegionTransfer.Failure) {
            false
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private suspend fun recover(region: String): Installed? {
        val active = dao.active(region) ?: return null
        val candidates = dao.versions().filter { it.region_id == region && it.state == "verified" }
            .sortedByDescending { it.version == active.version }
        val invalid = mutableListOf<Installed>()
        val good = candidates.firstOrNull {
            if (valid(it)) true else { invalid.add(it); false }
        }
        if (invalid.isNotEmpty() || good?.version != active.version) transaction {
            if (good == null) dao.clear(active)
            else dao.select(active.copy(version = good.version, updated_at_ms = System.currentTimeMillis()))
            invalid.forEach { dao.quarantine(it.relative_path) }
        }
        return good
    }

    /** If the process died before pickup, retry with the original trusted request alone. */
    suspend fun activate(
        req: RegionTransfer.Request, staged: RegionTransfer.Staged? = null
    ): Snapshot = lock.withLock {
        check(owner.isOpen)
        val source = staging.resolve(req.region()).resolve(req.version()).resolve("verified")
        require(source.toRealPath() == source)
        if (staged != null) require(staged.directory().toRealPath() == source)
        val id = UUID.randomUUID().toString()
        val row = inspect(source, req, id, verifier)
        if (staged != null) require(row.release_seq == staged.releaseSequence())
        require(row.release_seq > (dao.floor(req.region()) ?: 0)) { "Stale release" }
        require(dao.versions().none { it.region_id == req.region() && it.version == req.version() })
        val destination = packs.resolve(id)
        Files.walk(source).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { path ->
                FileChannel.open(path, READ).use { it.force(true) }
            }
        }
        Files.move(source, destination, ATOMIC_MOVE)
        FileChannel.open(packs, READ).use { it.force(true) }
        FileChannel.open(source.parent, READ).use { it.force(true) }
        boundary("moved")
        transaction {
            val old = dao.active(req.region())
            require(row.release_seq > (dao.floor(req.region()) ?: 0))
            dao.insert(row)
            dao.advance(Floor(req.region(), row.release_seq))
            dao.select(Active(req.region(), req.version(), row.release_seq,
                old?.created_at_ms ?: row.created_at_ms, row.created_at_ms))
            boundary("beforeCommit")
        }
        boundary("committed")
        snapshot(row)
    }

    private fun snapshot(row: Installed) =
        Snapshot(row.region_id, row.version, packs.resolve(row.relative_path), row.manifest_digest)

    /** Supply this floor to #24. Null means no local history, not permission to downgrade. */
    suspend fun releaseFloor(region: String): Long? = lock.withLock {
        check(owner.isOpen)
        dao.floor(region)
    }

    suspend fun pin(region: String): RegionLease? = lock.withLock {
        check(owner.isOpen)
        val row = recover(region) ?: return null
        val id = row.relative_path
        readers[id] = (readers[id] ?: 0) + 1
        var closed = false
        RegionLease(snapshot(row)) {
            lock.withLock {
                if (!closed) {
                    closed = true
                    val remaining = readers.getValue(id) - 1
                    if (remaining > 0) readers[id] = remaining else {
                        readers.remove(id)
                        if (pending.remove(id)) erase(packs.resolve(id))
                    }
                }
            }
        }
    }

    suspend fun remove(region: String, version: String): Unit = lock.withLock {
        check(owner.isOpen)
        val row = dao.versions().firstOrNull { it.region_id == region && it.version == version } ?: return
        // Detach now so new trips cannot pin a pending removal. A crash releases all leases.
        require(isPackId(row.relative_path))
        transaction {
            dao.active(row.region_id)?.takeIf { it.version == row.version }?.let { dao.clear(it) }
            dao.forget(row)
        }
        if (row.relative_path in readers) pending.add(row.relative_path)
        else erase(packs.resolve(row.relative_path))
    }

    suspend fun close() = lock.withLock {
        check(readers.isEmpty()) { "Release all trip leases first" }
        database.close()
        owner.close()
    }
}
