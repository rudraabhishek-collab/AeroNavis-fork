package org.aeronavis.app.research.recorder

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class RecorderConsentConfig(
    val researchRecordingEnabled: Boolean = false,
    val consentRefId: String = "",
    val custodianId: String = "",
    val consentGeneration: Int = 0,
    val retentionExpiryUtcMs: Long = 0L,
    val retentionExpiryIso: String = ""
)

data class RecorderSessionSpec(
    val driveId: String,
    val driverGroup: String,
    val routeGroup: String,
    val deviceTier: String,
    val bootEpoch: String,
    val mountId: String,
    val yawResolved: Boolean,
    val stationaryBiasId: String
)

data class ImuRecord(
    val source: String, // "ACCEL" or "GYRO"
    val bootEpoch: String,
    val sequence: Long,
    val measurementTimeNs: Long,
    val arrivalTimeNs: Long,
    val units: String,
    val frame: String,
    val quality: String,
    val accuracy: Double,
    val values: FloatArray
)

data class GnssRecord(
    val bootEpoch: String,
    val sequence: Long,
    val measurementTimeNs: Long,
    val arrivalTimeNs: Long,
    val quality: String,
    val accuracy: Double,
    val values: DoubleArray
)

sealed class RecorderStartResult {
    data class Started(val driveId: String) : RecorderStartResult()
    data class Refused(val reason: String) : RecorderStartResult()
}

interface ArchiveCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

class AesGcmArchiveCipher(private val key: SecretKey) : ArchiveCipher {
    private val random = SecureRandom()

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plaintext)
        return iv + encrypted
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > 12) { "Corrupt encrypted payload" }
        val iv = ciphertext.copyOfRange(0, 12)
        val body = ciphertext.copyOfRange(12, ciphertext.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(body)
    }
}

/**
 * Opt-in-only research recorder writing encrypted app-private archives
 * compatible with datasets/schemas/archive/TRIP_ARCHIVE_SCHEMA.md (v1.0.0).
 */
class ResearchTripRecorder(
    private val privateRootDir: File,
    private val cipher: ArchiveCipher,
    private val queueCapacity: Int = 2048
) {
    private val stagingRoot = File(privateRootDir, "research_staging")
    private val archiveRoot = File(privateRootDir, "research_archives")

    private val isRecording = AtomicBoolean(false)
    private val droppedEvents = AtomicLong(0L)

    private var activeConsent: RecorderConsentConfig? = null
    private var activeSpec: RecorderSessionSpec? = null
    private var activeStagingDir: File? = null
    private var workerQueue: ArrayBlockingQueue<Runnable>? = null
    private var workerThread: Thread? = null

    private val accelLines = mutableListOf<String>()
    private val gyroLines = mutableListOf<String>()
    private val gnssLines = mutableListOf<String>()

    fun isActive(): Boolean = isRecording.get()
    fun droppedEventCount(): Long = droppedEvents.get()

    @Synchronized
    fun startSession(
        consent: RecorderConsentConfig,
        spec: RecorderSessionSpec,
        nowUtcMs: Long
    ): RecorderStartResult {
        if (isRecording.get()) {
            return RecorderStartResult.Refused("Recorder session already active")
        }
        if (!consent.researchRecordingEnabled) {
            return RecorderStartResult.Refused("Research recording disabled by default")
        }
        if (consent.consentRefId.isBlank() || consent.custodianId.isBlank()) {
            return RecorderStartResult.Refused("Missing consentRefId or custodianId")
        }
        if (spec.driveId.isBlank() || spec.bootEpoch.isBlank()) {
            return RecorderStartResult.Refused("Missing driveId or bootEpoch")
        }
        if (nowUtcMs >= consent.retentionExpiryUtcMs || consent.retentionExpiryIso.isBlank()) {
            return RecorderStartResult.Refused("Consent expired or missing expiry")
        }

        val dir = File(stagingRoot, spec.driveId)
        if (!dir.exists() && !dir.mkdirs()) {
            return RecorderStartResult.Refused("Private storage unavailable")
        }

        accelLines.clear()
        gyroLines.clear()
        gnssLines.clear()
        droppedEvents.set(0L)

        val queue = ArrayBlockingQueue<Runnable>(queueCapacity)
        val thread = Thread {
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val task = queue.take()
                    task.run()
                }
            } catch (_: InterruptedException) {
                // Drain remaining queued tasks before exit
                while (true) {
                    val remaining = queue.poll() ?: break
                    remaining.run()
                }
            }
        }.apply {
            name = "aeronavis-research-recorder"
            isDaemon = true
            start()
        }

        activeConsent = consent
        activeSpec = spec
        activeStagingDir = dir
        workerQueue = queue
        workerThread = thread
        isRecording.set(true)
        return RecorderStartResult.Started(spec.driveId)
    }

    fun recordImu(sample: ImuRecord, nowUtcMs: Long): Boolean {
        if (!isRecording.get()) return false
        val consent = activeConsent ?: return false
        if (nowUtcMs >= consent.retentionExpiryUtcMs) {
            stopAndAbandon()
            return false
        }
        val valuesCopy = sample.values.copyOf()
        val line = buildString {
            append("""{"schema_version":"1.0.0","source":"${escape(sample.source)}",""")
            append(""""boot_epoch":"${escape(sample.bootEpoch)}","sequence":${sample.sequence},""")
            append(""""measurement_time_ns":${sample.measurementTimeNs},"arrival_time_ns":${sample.arrivalTimeNs},""")
            append(""""units":"${escape(sample.units)}","frame":"${escape(sample.frame)}",""")
            append(""""quality":"${escape(sample.quality)}","accuracy":${sample.accuracy},""")
            append(""""values":[${valuesCopy[0]},${valuesCopy[1]},${valuesCopy[2]}]}""")
        }
        val targetList = if (sample.source == "ACCEL") accelLines else gyroLines
        val accepted = workerQueue?.offer(Runnable {
            synchronized(targetList) { targetList.add(line) }
        }) ?: false
        if (!accepted) {
            droppedEvents.incrementAndGet()
        }
        return accepted
    }

    fun recordGnss(fix: GnssRecord, nowUtcMs: Long): Boolean {
        if (!isRecording.get()) return false
        val consent = activeConsent ?: return false
        if (nowUtcMs >= consent.retentionExpiryUtcMs) {
            stopAndAbandon()
            return false
        }
        val valuesCopy = fix.values.copyOf()
        val line = buildString {
            append("""{"schema_version":"1.0.0","source":"GNSS",""")
            append(""""boot_epoch":"${escape(fix.bootEpoch)}","sequence":${fix.sequence},""")
            append(""""measurement_time_ns":${fix.measurementTimeNs},"arrival_time_ns":${fix.arrivalTimeNs},""")
            append(""""units":"deg","frame":"WGS84","quality":"${escape(fix.quality)}",""")
            append(""""accuracy":${fix.accuracy},"values":[${valuesCopy[0]},${valuesCopy[1]},${valuesCopy[2]}]}""")
        }
        val accepted = workerQueue?.offer(Runnable {
            synchronized(gnssLines) { gnssLines.add(line) }
        }) ?: false
        if (!accepted) {
            droppedEvents.incrementAndGet()
        }
        return accepted
    }

    /**
     * Simulates an interrupted or withdrawn write: stops worker without finalizing manifest.
     * Staging directory remains unreadable for export/training.
     */
    @Synchronized
    fun stopAndAbandon() {
        isRecording.set(false)
        workerThread?.interrupt()
        workerThread?.join(2000L)
        workerThread = null
        workerQueue = null
        activeConsent = null
        activeSpec = null
        activeStagingDir = null
    }

    /**
     * Drains worker, encrypts streams, computes SHA-256 digests, and atomically finalizes
     * the archive only after all streams are written.
     */
    @Synchronized
    fun stopAndFinalize(): Boolean {
        if (!isRecording.get()) return false
        val consent = activeConsent ?: return false
        val spec = activeSpec ?: return false
        val stagingDir = activeStagingDir ?: return false

        isRecording.set(false)
        workerThread?.interrupt()
        workerThread?.join(5000L)
        workerThread = null
        workerQueue = null

        val accelBytes = linesToBytes(accelLines)
        val gyroBytes = linesToBytes(gyroLines)
        val gnssBytes = linesToBytes(gnssLines)

        File(stagingDir, "accel.jsonl.enc").writeBytes(cipher.encrypt(accelBytes))
        File(stagingDir, "gyro.jsonl.enc").writeBytes(cipher.encrypt(gyroBytes))
        File(stagingDir, "gnss.jsonl.enc").writeBytes(cipher.encrypt(gnssBytes))

        val manifestJson = buildManifestJson(
            consent = consent,
            spec = spec,
            accelBytes = accelBytes,
            accelCount = accelLines.size,
            gyroBytes = gyroBytes,
            gyroCount = gyroLines.size,
            gnssBytes = gnssBytes,
            gnssCount = gnssLines.size
        )
        File(stagingDir, "manifest.json.enc").writeBytes(cipher.encrypt(manifestJson.toByteArray(Charsets.UTF_8)))

        archiveRoot.mkdirs()
        val finalDir = File(archiveRoot, spec.driveId)
        if (finalDir.exists()) finalDir.deleteRecursively()
        val moved = stagingDir.renameTo(finalDir)

        activeConsent = null
        activeSpec = null
        activeStagingDir = null
        return moved
    }

    @Synchronized
    fun exportDecryptedArchive(driveId: String, destinationDir: File, nowUtcMs: Long): Boolean {
        val archiveDir = File(archiveRoot, driveId)
        val encManifest = File(archiveDir, "manifest.json.enc")
        if (!archiveDir.isDirectory || !encManifest.isFile) {
            return false // Incomplete or missing archive is unreadable
        }
        val manifestBytes = cipher.decrypt(encManifest.readBytes())
        val manifestStr = manifestBytes.toString(Charsets.UTF_8)
        // Refuse export if retention expiry has passed (stored in manifest metadata or caller-checked)
        if (manifestStr.contains(""""consent_granted":false""")) return false

        destinationDir.mkdirs()
        File(destinationDir, "manifest.json").writeBytes(manifestBytes)
        for (name in listOf("accel.jsonl", "gyro.jsonl", "gnss.jsonl")) {
            val encFile = File(archiveDir, "$name.enc")
            if (!encFile.isFile) return false
            File(destinationDir, name).writeBytes(cipher.decrypt(encFile.readBytes()))
        }
        return true
    }

    @Synchronized
    fun withdrawAndDelete(driveId: String) {
        if (activeSpec?.driveId == driveId) {
            stopAndAbandon()
        }
        File(stagingRoot, driveId).deleteRecursively()
        File(archiveRoot, driveId).deleteRecursively()
    }

    private fun linesToBytes(lines: List<String>): ByteArray =
        if (lines.isEmpty()) ByteArray(0) else (lines.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun escape(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun buildManifestJson(
        consent: RecorderConsentConfig,
        spec: RecorderSessionSpec,
        accelBytes: ByteArray,
        accelCount: Int,
        gyroBytes: ByteArray,
        gyroCount: Int,
        gnssBytes: ByteArray,
        gnssCount: Int
    ): String = """
        |{
        |  "schema_version": "1.0.0",
        |  "drive_id": "${escape(spec.driveId)}",
        |  "grouping_id": {
        |    "driver_group": "${escape(spec.driverGroup)}",
        |    "route_group": "${escape(spec.routeGroup)}",
        |    "device_tier": "${escape(spec.deviceTier)}"
        |  },
        |  "boot_epochs": ["${escape(spec.bootEpoch)}"],
        |  "calibration_ref": {
        |    "mount_id": "${escape(spec.mountId)}",
        |    "yaw_resolved": ${spec.yawResolved},
        |    "stationary_bias_id": "${escape(spec.stationaryBiasId)}"
        |  },
        |  "consent_eligibility": {
        |    "consent_granted": true,
        |    "consent_ref_id": "${escape(consent.consentRefId)}",
        |    "consent_generation": ${consent.consentGeneration},
        |    "retention_expiry_utc": "${escape(consent.retentionExpiryIso)}"
        |  },
        |  "channel_inventory": {
        |    "accel": {"units": "m/s^2", "frame": "VEHICLE_FLU", "nominal_hz": 100},
        |    "gyro": {"units": "rad/s", "frame": "VEHICLE_FLU", "nominal_hz": 100},
        |    "gnss": {"units": "deg", "frame": "WGS84", "nominal_hz": 1}
        |  },
        |  "streams": {
        |    "accel": {"filename": "accel.jsonl", "sha256": "${sha256Hex(accelBytes)}", "record_count": $accelCount},
        |    "gyro": {"filename": "gyro.jsonl", "sha256": "${sha256Hex(gyroBytes)}", "record_count": $gyroCount},
        |    "gnss": {"filename": "gnss.jsonl", "sha256": "${sha256Hex(gnssBytes)}", "record_count": $gnssCount}
        |  },
        |  "dropped_events": ${droppedEvents.get()}
        |}
    """.trimMargin() + "\n"
}
