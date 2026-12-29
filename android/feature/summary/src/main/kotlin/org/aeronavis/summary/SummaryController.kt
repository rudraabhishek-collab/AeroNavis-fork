package org.aeronavis.summary

import org.aeronavis.storage.history.ActiveTripCapture
import org.aeronavis.storage.history.NavigationSessionEntity
import org.aeronavis.storage.history.SaveResult
import org.aeronavis.storage.history.TripHistoryRepository
import org.aeronavis.storage.history.TripStopMetrics

sealed class SaveStatusUi {
    data class Saved(val sessionId: String) : SaveStatusUi()
    data class Skipped(val reason: String) : SaveStatusUi()
    data class Rejected(val reason: String) : SaveStatusUi()
    data class Failed(val reason: String) : SaveStatusUi()
}

data class TripCompletionUiState(
    val tripStopped: Boolean = false,
    val mode: String = "",
    val elapsedMs: Long = 0L,
    val trackedM: Double = 0.0,
    val estimatedM: Double = 0.0,
    val unknownMs: Long = 0L,
    val outageMs: Long = 0L,
    val maxBoundM: Double? = null,
    val endReason: String = "",
    val saveStatus: SaveStatusUi? = null
)

data class HistorySettingsUiState(
    val historyEnabled: Boolean = false,
    val consentGeneration: Int = 0,
    val retentionDays: Int = 30,
    val summaries: List<NavigationSessionEntity> = emptyList(),
    val deletionFeedback: String? = null,
    val selectedNotice: NoticeDocument? = null,
    val notices: List<NoticeDocument> = emptyList()
)

/**
 * Connects trip completion, privacy/history settings, and offline notice reading
 * to [TripHistoryRepository] without network calls or silent write retries.
 */
class SummaryController private constructor(
    private val repository: TripHistoryRepository,
    private val noticeProvider: NoticeProvider = BundledNoticeProvider(),
    private val clockUtcMs: () -> Long = { System.currentTimeMillis() }
) {
    var completionState: TripCompletionUiState = TripCompletionUiState()
        private set

    companion object {
        /** Stop does not depend on reading old sessions or loading bundled notices. */
        suspend fun finish(
            repository: TripHistoryRepository,
            capture: ActiveTripCapture,
            metrics: TripStopMetrics
        ): TripCompletionUiState = SummaryController(repository).saveCompletion(capture, metrics)

        suspend fun open(repository: TripHistoryRepository, noticeProvider: NoticeProvider = BundledNoticeProvider(),
                         clockUtcMs: () -> Long = { System.currentTimeMillis() }): SummaryController {
            val controller = SummaryController(repository, noticeProvider, clockUtcMs)
            controller.settingsState = controller.loadInitialSettings()
            return controller
        }
    }

    var settingsState: HistorySettingsUiState = HistorySettingsUiState()
        private set

    private suspend fun loadInitialSettings(): HistorySettingsUiState {
        val prefs = repository.getPreferences()
        val now = clockUtcMs()
        val summaries = repository.listSummaries(now)
        val notices = noticeProvider.loadAllNotices()
        return HistorySettingsUiState(
            historyEnabled = prefs.historyEnabled,
            consentGeneration = prefs.consentGeneration,
            summaries = summaries,
            notices = notices,
            selectedNotice = notices.firstOrNull()
        )
    }

    /**
     * Stops the active trip and attempts a single summary write when opted in.
     * Trip stop always succeeds even if storage fails (no silent retry).
     */
    suspend fun completeTrip(capture: ActiveTripCapture, metrics: TripStopMetrics): TripCompletionUiState {
        val result = saveCompletion(capture, metrics)
        try {
            refreshHistory()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A refresh failure cannot undo a committed transaction. Clear stale rows.
            settingsState = HistorySettingsUiState(deletionFeedback = "History unavailable. Try again.")
        }
        return result
    }

    private suspend fun saveCompletion(
        capture: ActiveTripCapture,
        metrics: TripStopMetrics
    ): TripCompletionUiState {
        val saveResult = repository.stopAndPersist(capture, metrics)
        val saveStatus = when (saveResult) {
            is SaveResult.Saved -> SaveStatusUi.Saved(saveResult.sessionId)
            is SaveResult.Skipped -> SaveStatusUi.Skipped(saveResult.reason)
            is SaveResult.RejectedStaleGeneration -> SaveStatusUi.Rejected(saveResult.reason)
            is SaveResult.StorageFailed -> SaveStatusUi.Failed(saveResult.reason)
        }

        val elapsedMs = ((metrics.stopElapsedNs - capture.startElapsedNs) / 1_000_000L).coerceAtLeast(0L)
        val tracked = metrics.trackedM.coerceAtLeast(0.0)
        val estimated = metrics.estimatedM.coerceIn(0.0, tracked)

        completionState = TripCompletionUiState(
            tripStopped = true,
            mode = capture.mode,
            elapsedMs = elapsedMs,
            trackedM = tracked,
            estimatedM = estimated,
            unknownMs = metrics.unknownMs.coerceAtLeast(0L),
            outageMs = metrics.outageMs.coerceAtLeast(0L),
            maxBoundM = metrics.maxBoundM,
            endReason = metrics.endReason,
            saveStatus = saveStatus
        )
        return completionState
    }

    suspend fun setHistoryEnabled(enabled: Boolean): HistorySettingsUiState {
        val updated = repository.setHistoryEnabled(enabled)
        val feedback = if (enabled) {
            "Trip summary history enabled (30-day retention, no coordinates stored)."
        } else {
            "Trip summary history disabled and stored summaries cleared."
        }
        settingsState = settingsState.copy(
            historyEnabled = updated.historyEnabled,
            consentGeneration = updated.consentGeneration,
            summaries = repository.listSummaries(clockUtcMs()),
            deletionFeedback = feedback
        )
        return settingsState
    }

    suspend fun deleteSummary(sessionId: String): HistorySettingsUiState {
        val removed = repository.deleteSummary(sessionId)
        settingsState = settingsState.copy(
            summaries = repository.listSummaries(clockUtcMs()),
            deletionFeedback = if (removed) {
                "Deleted trip summary."
            } else {
                "Trip summary was already removed."
            }
        )
        return settingsState
    }

    suspend fun deleteAllHistory(): HistorySettingsUiState {
        val updated = repository.deleteAllHistory()
        settingsState = settingsState.copy(
            historyEnabled = updated.historyEnabled,
            consentGeneration = updated.consentGeneration,
            summaries = emptyList(),
            deletionFeedback = "All trip summaries deleted."
        )
        return settingsState
    }

    suspend fun refreshHistory(): HistorySettingsUiState {
        val prefs = repository.getPreferences()
        settingsState = settingsState.copy(
            historyEnabled = prefs.historyEnabled,
            consentGeneration = prefs.consentGeneration,
            summaries = repository.listSummaries(clockUtcMs())
        )
        return settingsState
    }

    fun openNotice(type: NoticeType): NoticeDocument {
        val doc = noticeProvider.loadNotice(type)
        settingsState = settingsState.copy(selectedNotice = doc)
        return doc
    }
}
