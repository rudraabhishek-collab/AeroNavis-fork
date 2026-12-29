package org.aeronavis.summary

import org.aeronavis.storage.history.HistoryDao
import org.aeronavis.storage.history.NavigationSessionEntity
import org.aeronavis.storage.history.PrivacyPreferencesEntity
import org.aeronavis.storage.history.TripHistoryRepository
import org.aeronavis.storage.history.TripStopMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

private class InMemoryHistoryDao(
    var failNextInsert: Boolean = false
) : HistoryDao {
    val sessions = mutableMapOf<String, NavigationSessionEntity>()
    var prefs: PrivacyPreferencesEntity? = null
    var insertAttempts = 0
    var failReads = false

    override suspend fun insertSession(session: NavigationSessionEntity) {
        insertAttempts += 1
        if (failNextInsert) {
            throw RuntimeException("SQLITE_FULL: disk full")
        }
        sessions[session.sessionId] = session
    }

    override suspend fun listActiveSessions(nowUtcMs: Long): List<NavigationSessionEntity> =
        if (failReads) error("private database path") else sessions.values
            .filter { it.expiresAtUtcMs > nowUtcMs && it.startUtcMs <= nowUtcMs }
            .sortedByDescending { it.startUtcMs }

    override suspend fun deleteSession(sessionId: String): Int =
        if (sessions.remove(sessionId) != null) 1 else 0

    override suspend fun deleteAllSessions(): Int {
        val count = sessions.size
        sessions.clear()
        return count
    }

    override suspend fun purgeExpired(nowUtcMs: Long): Int {
        val expiredIds = sessions.values.filter { it.expiresAtUtcMs <= nowUtcMs }.map { it.sessionId }
        expiredIds.forEach { sessions.remove(it) }
        return expiredIds.size
    }

    override suspend fun getPreferences(): PrivacyPreferencesEntity? = prefs

    override suspend fun upsertPreferences(prefs: PrivacyPreferencesEntity) {
        this.prefs = prefs
    }
}

class SummaryControllerTest {

    @Test
    fun partialTripWithHistoryOffStopsCleanlyWithoutSaving() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao()
        var nowMs = 1_700_000_000_000L
        val repo = TripHistoryRepository(dao)
        val controller = SummaryController.open(repo, clockUtcMs = { nowMs })

        assertFalse(controller.settingsState.historyEnabled)

        val capture = repo.beginTrip(mode = "CAR", startUtcMs = nowMs, startElapsedNs = 10_000_000_000L)
        nowMs += 600_000L
        val completion = controller.completeTrip(
            capture = capture,
            metrics = TripStopMetrics(
                stopUtcMs = nowMs,
                stopElapsedNs = 610_000_000_000L,
                trackedM = 10_000.0,
                estimatedM = 2_000.0,
                unknownMs = 15_000L,
                outageMs = 45_000L,
                maxBoundM = null,
                endReason = "USER_STOPPED"
            )
        )

        assertTrue(completion.tripStopped)
        assertTrue(completion.saveStatus is SaveStatusUi.Skipped)
        assertEquals(0, controller.settingsState.summaries.size)
        assertEquals("Unavailable", SummaryTextFormatter.formatMaxBound(completion.maxBoundM))
    }

    @Test
    fun partialTripWithPersistenceEnabledSavesAndFormatsDistinctMetrics() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao()
        var nowMs = 1_700_000_000_000L
        val repo = TripHistoryRepository(dao)
        val controller = SummaryController.open(repo, clockUtcMs = { nowMs })

        controller.setHistoryEnabled(true)
        assertTrue(controller.settingsState.historyEnabled)

        val capture = repo.beginTrip(mode = "CAR", startUtcMs = nowMs, startElapsedNs = 1_000_000_000L)
        nowMs += 300_000L
        val completion = controller.completeTrip(
            capture = capture,
            metrics = TripStopMetrics(
                stopUtcMs = nowMs,
                stopElapsedNs = 301_000_000_000L,
                trackedM = 10_000.0,
                estimatedM = 2_000.0,
                unknownMs = 10_000L,
                outageMs = 30_000L,
                maxBoundM = null,
                endReason = "USER_STOPPED"
            )
        )

        assertTrue(completion.tripStopped)
        assertTrue(completion.saveStatus is SaveStatusUi.Saved)
        assertEquals("Summary saved", SummaryTextFormatter.formatSaveStatus(completion.saveStatus))
        assertEquals("10.00 km", SummaryTextFormatter.formatDistanceKm(completion.trackedM))
        assertEquals("2.00 km", SummaryTextFormatter.formatDistanceKm(completion.estimatedM))
        assertEquals("10 s", SummaryTextFormatter.formatDurationSeconds(completion.unknownMs))
        assertEquals("30 s", SummaryTextFormatter.formatDurationSeconds(completion.outageMs))
        assertNull(completion.maxBoundM)
        assertEquals(1, controller.settingsState.summaries.size)
    }

    @Test
    fun storageFailureStillStopsTripAndDoesNotRetrySilently() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao(failNextInsert = true)
        var nowMs = 1_700_000_000_000L
        val repo = TripHistoryRepository(dao)
        val controller = SummaryController.open(repo, clockUtcMs = { nowMs })

        controller.setHistoryEnabled(true)
        val capture = repo.beginTrip(mode = "CAR", startUtcMs = nowMs, startElapsedNs = 1_000_000_000L)
        nowMs += 120_000L
        val completion = controller.completeTrip(
            capture = capture,
            metrics = TripStopMetrics(
                stopUtcMs = nowMs,
                stopElapsedNs = 121_000_000_000L,
                trackedM = 4_000.0,
                estimatedM = 500.0,
                unknownMs = 5_000L,
                outageMs = 12_000L,
                maxBoundM = 14.5,
                endReason = "USER_STOPPED"
            )
        )

        assertTrue(completion.tripStopped)
        assertTrue(completion.saveStatus is SaveStatusUi.Failed)
        assertTrue(SummaryTextFormatter.formatSaveStatus(completion.saveStatus).startsWith("Summary save failed:"))
        assertEquals(1, dao.insertAttempts)
        assertEquals(0, controller.settingsState.summaries.size)
    }

    @Test
    fun deleteHistoryClearsSummariesAndBlocksStaleInFlightWrite() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao()
        var nowMs = 1_700_000_000_000L
        val repo = TripHistoryRepository(dao)
        val controller = SummaryController.open(repo, clockUtcMs = { nowMs })

        controller.setHistoryEnabled(true)
        val inFlightCapture = repo.beginTrip(mode = "CAR", startUtcMs = nowMs, startElapsedNs = 1_000_000_000L)

        val deletedState = controller.deleteAllHistory()
        assertEquals(0, deletedState.summaries.size)
        assertEquals("All trip summaries deleted.", deletedState.deletionFeedback)

        nowMs += 60_000L
        val completion = controller.completeTrip(
            capture = inFlightCapture,
            metrics = TripStopMetrics(
                stopUtcMs = nowMs,
                stopElapsedNs = 61_000_000_000L,
                trackedM = 1_000.0,
                estimatedM = 200.0,
                unknownMs = 0L,
                outageMs = 0L,
                maxBoundM = 8.0,
                endReason = "USER_STOPPED"
            )
        )

        assertTrue(completion.tripStopped)
        assertTrue(completion.saveStatus is SaveStatusUi.Rejected)
        assertEquals(0, controller.settingsState.summaries.size)
    }

    @Test
    fun offlineNoticeReaderLoadsBundledAndReplaceableNoticesWithoutNetwork() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao()
        val repo = TripHistoryRepository(dao)
        val controller = SummaryController.open(repo, noticeProvider = BundledNoticeProvider())

        val privacy = controller.openNotice(NoticeType.PRIVACY)
        val terms = controller.openNotice(NoticeType.TERMS)
        val attribution = controller.openNotice(NoticeType.ATTRIBUTION)

        assertTrue(privacy.availableOffline)
        assertTrue(privacy.body.contains("30 days"))
        assertTrue(terms.availableOffline)
        assertTrue(terms.body.contains("offline"))
        assertTrue(attribution.availableOffline)
        assertTrue(attribution.body.contains("OpenStreetMap"))

        val customProvider = BundledNoticeProvider { path ->
            ByteArrayInputStream("Replaced policy for $path".toByteArray(Charsets.UTF_8))
        }
        val replacedDoc = customProvider.loadNotice(NoticeType.PRIVACY)
        assertTrue(replacedDoc.availableOffline)
        assertEquals("Replaced policy for notices/privacy.txt", replacedDoc.body)
    }

    @Test fun readFailureAfterCommitCannotEraseReceiptOrRetryWrite() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao()
        val repository = TripHistoryRepository(dao)
        repository.setHistoryEnabled(true)
        val ui = SummaryController.open(repository, clockUtcMs = { 5000L })
        val capture = repository.beginTrip("CAR", 1000, 0)
        dao.failReads = true
        val result = ui.completeTrip(capture,
            TripStopMetrics(5000, 4_000_000_000L, 100.0, 0.0, 0, 0, null, "Arrived"))
        assertTrue(result.saveStatus is SaveStatusUi.Saved)
        assertEquals("Arrived", result.endReason)
        assertEquals(1, dao.insertAttempts)
        assertTrue(ui.settingsState.summaries.isEmpty())
        dao.failReads = false
        ui.refreshHistory()
        assertEquals(1, ui.settingsState.summaries.size)
        assertEquals(1, dao.insertAttempts)
    }

    @Test fun serviceStopSavesWithoutReadingUnrelatedHistory() = kotlinx.coroutines.runBlocking {
        val dao = InMemoryHistoryDao()
        val repository = TripHistoryRepository(dao)
        repository.setHistoryEnabled(true)
        val capture = repository.beginTrip("CAR", 1000, 0)
        dao.failReads = true
        val receipt = SummaryController.finish(repository, capture,
            TripStopMetrics(5000, 4_000_000_000L, 100.0, 0.0, 0, 0, null, "Arrived", 120.0))
        assertTrue(receipt.saveStatus is SaveStatusUi.Saved)
        assertEquals(120.0, dao.sessions.getValue(capture.sessionId).plannedDistanceM!!, 0.0)
        assertEquals(1, dao.insertAttempts)
    }
}
