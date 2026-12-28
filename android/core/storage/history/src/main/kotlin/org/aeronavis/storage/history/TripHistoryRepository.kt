package org.aeronavis.storage.history

import java.util.UUID

data class ActiveTripCapture(
    val sessionId: String = UUID.randomUUID().toString(),
    val mode: String,
    val startUtcMs: Long,
    val startElapsedNs: Long,
    val historyEnabledAtStart: Boolean,
    val capturedConsentGeneration: Int
)

data class TripStopMetrics(
    val stopUtcMs: Long,
    val stopElapsedNs: Long,
    val trackedM: Double,
    val estimatedM: Double,
    val unknownMs: Long,
    val outageMs: Long,
    val maxBoundM: Double?,
    val endReason: String
)

sealed class SaveResult {
    data class Saved(val sessionId: String) : SaveResult()
    data class Skipped(val reason: String) : SaveResult()
    data class RejectedStaleGeneration(val reason: String) : SaveResult()
    data class StorageFailed(val reason: String) : SaveResult()
}

/**
 * Coordinates opt-in trip summary persistence, 30-day expiry, and atomic deletion.
 * Separate from region pack storage; write failures never block service shutdown.
 */
class TripHistoryRepository(
    private val dao: HistoryDao
) {
    companion object {
        const val THIRTY_DAYS_MS: Long = 30L * 24L * 60L * 60L * 1000L
    }

    fun getPreferences(): PrivacyPreferencesEntity =
        dao.getPreferences() ?: PrivacyPreferencesEntity(id = 1, historyEnabled = false, policyVersion = 1, consentGeneration = 0)

    fun setHistoryEnabled(enabled: Boolean): PrivacyPreferencesEntity {
        val current = getPreferences()
        val next = if (!enabled) {
            dao.deleteAllSessions()
            current.copy(historyEnabled = false, consentGeneration = current.consentGeneration + 1)
        } else {
            current.copy(historyEnabled = true, consentGeneration = current.consentGeneration + 1)
        }
        dao.upsertPreferences(next)
        return next
    }

    fun beginTrip(mode: String, startUtcMs: Long, startElapsedNs: Long): ActiveTripCapture {
        val prefs = getPreferences()
        return ActiveTripCapture(
            mode = mode,
            startUtcMs = startUtcMs,
            startElapsedNs = startElapsedNs,
            historyEnabledAtStart = prefs.historyEnabled,
            capturedConsentGeneration = prefs.consentGeneration
        )
    }

    fun stopAndPersist(capture: ActiveTripCapture, metrics: TripStopMetrics): SaveResult {
        if (!capture.historyEnabledAtStart) {
            return SaveResult.Skipped("History disabled at trip start (default-off)")
        }
        val currentPrefs = getPreferences()
        if (!currentPrefs.historyEnabled) {
            return SaveResult.RejectedStaleGeneration("History disabled before trip stop")
        }
        if (currentPrefs.consentGeneration != capture.capturedConsentGeneration) {
            return SaveResult.RejectedStaleGeneration("Consent generation changed (history cleared or reset)")
        }

        val elapsedMs = ((metrics.stopElapsedNs - capture.startElapsedNs) / 1_000_000L).coerceAtLeast(0L)
        val clampedEstimated = metrics.estimatedM.coerceIn(0.0, metrics.trackedM.coerceAtLeast(0.0))
        val entity = NavigationSessionEntity(
            sessionId = capture.sessionId,
            mode = capture.mode,
            startUtcMs = capture.startUtcMs,
            elapsedMs = elapsedMs,
            trackedM = metrics.trackedM.coerceAtLeast(0.0),
            estimatedM = clampedEstimated,
            unknownMs = metrics.unknownMs.coerceAtLeast(0L),
            outageMs = metrics.outageMs.coerceAtLeast(0L),
            maxBoundM = metrics.maxBoundM,
            endReason = metrics.endReason,
            expiresAtUtcMs = metrics.stopUtcMs + THIRTY_DAYS_MS,
            consentGeneration = capture.capturedConsentGeneration
        )

        return try {
            dao.insertSession(entity)
            SaveResult.Saved(entity.sessionId)
        } catch (ex: Exception) {
            SaveResult.StorageFailed(ex.message ?: "Storage write failed (e.g. disk full)")
        }
    }

    fun listSummaries(nowUtcMs: Long): List<NavigationSessionEntity> {
        dao.purgeExpired(nowUtcMs)
        return dao.listActiveSessions(nowUtcMs)
    }

    fun deleteSummary(sessionId: String): Boolean = dao.deleteSession(sessionId) > 0

    fun deleteAllHistory(): PrivacyPreferencesEntity {
        val current = getPreferences()
        dao.deleteAllSessions()
        val next = current.copy(consentGeneration = current.consentGeneration + 1)
        dao.upsertPreferences(next)
        return next
    }
}
