package org.aeronavis.app.research.recorder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator

class ResearchRecorderTest {

    private fun newCipher(): ArchiveCipher {
        val kg = KeyGenerator.getInstance("AES").apply { init(128) }
        return AesGcmArchiveCipher(kg.generateKey())
    }

    private fun validConsent(expiryMs: Long = 2_000_000L) = RecorderConsentConfig(
        researchRecordingEnabled = true,
        consentRefId = "consent-test-001",
        custodianId = "shahkhushi0307",
        consentGeneration = 1,
        retentionExpiryUtcMs = expiryMs,
        retentionExpiryIso = "2099-12-31T00:00:00Z"
    )

    private fun validSpec(driveId: String = "drive-test-001") = RecorderSessionSpec(
        driveId = driveId,
        driverGroup = "drv-1",
        routeGroup = "rte-1",
        deviceTier = "mid",
        bootEpoch = "550e8400-e29b-41d4-a716-446655440000",
        mountId = "mount-1",
        yawResolved = true,
        stationaryBiasId = "bias-1"
    )

    @Test
    fun `disabled by default refuses recording and writes no archive`() {
        val root = Files.createTempDirectory("recorder_no_consent").toFile()
        try {
            val recorder = ResearchTripRecorder(root, newCipher())
            val res = recorder.startSession(RecorderConsentConfig(), validSpec(), nowUtcMs = 1_000L)
            assertTrue(res is RecorderStartResult.Refused)
            assertFalse(recorder.isActive())
            assertFalse(File(root, "research_archives").exists())
            assertFalse(File(root, "research_staging").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `interrupted write without finalize cannot be exported`() {
        val root = Files.createTempDirectory("recorder_interrupted").toFile()
        try {
            val recorder = ResearchTripRecorder(root, newCipher())
            val res = recorder.startSession(validConsent(), validSpec("drive-crash-01"), nowUtcMs = 1_000L)
            assertTrue(res is RecorderStartResult.Started)
            recorder.recordImu(
                ImuRecord("ACCEL", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "m/s^2", "VEHICLE_FLU", "GOOD", 0.05, floatArrayOf(1f, 0f, 9.81f)),
                nowUtcMs = 1_001L
            )
            // Simulate crash/abandonment without stopAndFinalize()
            recorder.stopAndAbandon()

            val exportDir = File(root, "exported")
            assertFalse(recorder.exportDecryptedArchive("drive-crash-01", exportDir, nowUtcMs = 1_500L))
            assertFalse(exportDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `withdrawal deletes archive without touching downloaded maps`() {
        val root = Files.createTempDirectory("recorder_delete").toFile()
        try {
            val mapsDir = File(root, "maps/region_1").apply { mkdirs() }
            val mapFile = File(mapsDir, "tiles.mbtiles").apply { writeText("offline-map-data") }

            val recorder = ResearchTripRecorder(root, newCipher())
            recorder.startSession(validConsent(), validSpec("drive-del-01"), nowUtcMs = 1_000L)
            recorder.recordImu(
                ImuRecord("ACCEL", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "m/s^2", "VEHICLE_FLU", "GOOD", 0.05, floatArrayOf(1f, 0f, 9.81f)),
                nowUtcMs = 1_001L
            )
            recorder.recordImu(
                ImuRecord("GYRO", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "rad/s", "VEHICLE_FLU", "GOOD", 0.002, floatArrayOf(0f, 0f, 0.01f)),
                nowUtcMs = 1_001L
            )
            recorder.recordGnss(
                GnssRecord("550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_045_000_000L, "GOOD", 3.5, doubleArrayOf(0.0, 0.0, 100.0)),
                nowUtcMs = 1_002L
            )
            assertTrue(recorder.stopAndFinalize())

            recorder.withdrawAndDelete("drive-del-01")
            assertFalse(File(root, "research_archives/drive-del-01").exists())
            assertTrue(mapFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `finalized encrypted archive exports decrypted files matching schema`() {
        val root = Files.createTempDirectory("recorder_export").toFile()
        try {
            val recorder = ResearchTripRecorder(root, newCipher())
            assertTrue(recorder.startSession(validConsent(), validSpec("drive-ok-01"), nowUtcMs = 1_000L) is RecorderStartResult.Started)
            recorder.recordImu(
                ImuRecord("ACCEL", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "m/s^2", "VEHICLE_FLU", "GOOD", 0.05, floatArrayOf(1f, 0f, 9.81f)),
                nowUtcMs = 1_001L
            )
            recorder.recordImu(
                ImuRecord("GYRO", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "rad/s", "VEHICLE_FLU", "GOOD", 0.002, floatArrayOf(0f, 0f, 0.01f)),
                nowUtcMs = 1_001L
            )
            recorder.recordGnss(
                GnssRecord("550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_045_000_000L, "GOOD", 3.5, doubleArrayOf(0.0, 0.0, 100.0)),
                nowUtcMs = 1_002L
            )
            assertTrue(recorder.stopAndFinalize())

            val exportDir = File(root, "exported/drive-ok-01")
            assertTrue(recorder.exportDecryptedArchive("drive-ok-01", exportDir, nowUtcMs = 1_500L))
            assertTrue(File(exportDir, "manifest.json").isFile)
            assertTrue(File(exportDir, "accel.jsonl").isFile)
            assertTrue(File(exportDir, "gyro.jsonl").isFile)
            assertTrue(File(exportDir, "gnss.jsonl").isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
