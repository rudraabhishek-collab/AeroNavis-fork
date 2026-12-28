package org.aeronavis.regions

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aeronavis.storage.regions.RegionLease
import org.aeronavis.storage.regions.RegionRepository
import org.aeronavis.storage.transfer.ArchiveSource
import org.aeronavis.storage.transfer.RegionTransfer
import org.aeronavis.storage.transfer.RegionTransfer.Code
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.atomic.AtomicBoolean

data class Offer(val region: String, val version: String, val sequence: Long,
                 val archiveBytes: Long, val expandedBytes: Long, val download: ArchiveSource? = null) {
    val requiredBytes get() = archiveBytes + expandedBytes + 1024 * 1024
}

enum class Phase { OPENING, IDLE, TRANSFERRING, VERIFYING, FAILED, PAUSED }

data class RegionState(
    val phase: Phase = Phase.OPENING,
    val map: LocalMap? = null,
    val offer: Offer? = null,
    val received: Long = 0,
    val message: String? = null,
    val canRetry: Boolean = false
) {
    val busy get() = phase == Phase.OPENING || phase == Phase.TRANSFERRING || phase == Phase.VERIFYING
}

/** Keep the UI lease separate from trip leases. One manager per region. */
class RegionManager(
    private val repository: RegionRepository,
    private val transfer: RegionTransfer,
    private val staging: Path,
    private val offers: List<Offer>
) {
    private val region = offers.first().region
    private val mutex = Mutex()
    private val cancelled = AtomicBoolean()
    private var lease: RegionLease? = null
    @Volatile private var retrySource: ArchiveSource? = null
    private val current = MutableStateFlow(RegionState())
    val state = current.asStateFlow()

    init {
        require(offers.all { it.region == region })
        require(offers.zipWithNext().all { (a, b) -> a.sequence < b.sequence })
    }

    private suspend fun reopen() {
        val next = repository.pin(region)
        try {
            val map = next?.let { LocalMap.read(it.snapshot.directory) }
            if (map != null && map.visible(LocalMap.full).isEmpty()) throw MissingLabels()
            val floor = repository.releaseFloor(region) ?: 0
            val offer = offers.firstOrNull { it.sequence > floor }
            lease?.close()
            lease = next
            current.value = RegionState(Phase.IDLE, map, offer)
        } catch (error: Throwable) {
            next?.close()
            throw error
        }
    }

    private suspend fun operate(action: suspend () -> Unit) = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext
        try {
            action()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            val code = (failure as? RegionTransfer.Failure)?.code
            val message = when {
                failure is MissingLabels -> "Map labels are missing. Choose a complete pack."
                code == Code.SPACE -> "Not enough space. Free storage and retry."
                code == Code.INTERRUPTED && retrySource === current.value.offer?.download ->
                    "Connection lost. Resume when connected."
                code == Code.INTERRUPTED -> "Import interrupted. Retry or select the file again."
                code == Code.STORAGE -> "Storage unavailable. Check device storage."
                code == Code.RESPONSE -> "Download unavailable. Try again when connected."
                code == Code.RELEASE -> "This version is out of date."
                code == Code.INCOMPATIBLE -> "This pack needs a compatible app version."
                code == Code.CANCELLED -> null
                code != null -> "Pack verification failed. Choose a trusted copy."
                else -> "Could not reopen this map. Check the local pack."
            }
            val phase = when (code) {
                Code.CANCELLED -> Phase.IDLE
                Code.INTERRUPTED -> if (retrySource === current.value.offer?.download) Phase.PAUSED else Phase.FAILED
                else -> Phase.FAILED
            }
            current.update { it.copy(phase = phase, message = message,
                canRetry = message != null && retrySource != null) }
        } finally {
            mutex.unlock()
        }
    }

    suspend fun refresh() = operate {
        reopen()
        val offer = current.value.offer ?: return@operate
        val slot = staging.resolve(region).resolve(offer.version)
        if (Files.isDirectory(slot.resolve("verified"))) {
            publish(offer, null)
        } else if (offer.download != null && Files.isRegularFile(slot.resolve("checkpoint"))) {
            retrySource = offer.download
            current.update { it.copy(phase = Phase.PAUSED, canRetry = true,
                message = "Download paused.", received = slot.resolve("archive.part").toFile().length()) }
        }
    }

    private suspend fun request(offer: Offer) = RegionTransfer.Request(region, offer.version,
        offer.archiveBytes, offer.expandedBytes, repository.releaseFloor(region) ?: 0)

    private suspend fun publish(offer: Offer, staged: RegionTransfer.Staged?) {
        current.update { it.copy(phase = Phase.VERIFYING) }
        val snapshot = try {
            repository.activate(request(offer), staged)
        } catch (missing: MissingLabels) {
            // #31 has not published the rejected files. Return them to #24's cleanup slot.
            val slot = staging.resolve(region).resolve(offer.version)
            Files.move(slot.resolve("verified"), slot.resolve("unpack"), ATOMIC_MOVE)
            throw missing
        }
        reopen()
        check(lease?.snapshot == snapshot)
        retrySource = null
    }

    suspend fun start(source: ArchiveSource) = operate {
        val offer = current.value.offer ?: return@operate
        retrySource = source
        cancelled.set(false)
        current.update { it.copy(phase = Phase.TRANSFERRING, received = 0, message = null, canRetry = false) }
        val job = currentCoroutineContext().job
        if (Files.isDirectory(staging.resolve(region).resolve(offer.version).resolve("verified"))) {
            publish(offer, null)
            return@operate
        }
        val staged = transfer.stage(request(offer), source, { cancelled.get() || !job.isActive }) { progress ->
            current.update { it.copy(received = progress.received(),
                phase = if (progress.received() == progress.expected()) Phase.VERIFYING else Phase.TRANSFERRING) }
        }
        publish(offer, staged)
    }

    suspend fun retry() = retrySource?.let { start(it) } ?: refresh()
    fun cancel() { cancelled.set(true) }

    suspend fun remove() = operate {
        val version = lease?.snapshot?.version ?: return@operate
        repository.remove(region, version)
        retrySource = null
        reopen()
    }

    suspend fun close() = mutex.withLock {
        lease?.close()
        lease = null
        retrySource = null
    }
}
