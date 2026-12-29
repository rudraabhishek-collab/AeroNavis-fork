package org.aeronavis.storage.history

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HistoryDatabaseTest {
    @get:Rule val temp = TemporaryFolder()

    private fun open(path: String) = Room.databaseBuilder<HistoryDatabase>(path)
        .setDriver(BundledSQLiteDriver()).addMigrations(HISTORY_MIGRATION_1_2).build()

    private val stop = TripStopMetrics(2000, 1000000000L, 10.0, 0.0, 0, 0, null, "stop", 25.0)

    @Test fun migrateAndReopen() = runBlocking {
        val path = temp.newFile().absolutePath
        BundledSQLiteDriver().open(path).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `navigation_session` (`sessionId` TEXT NOT NULL, `mode` TEXT NOT NULL, `startUtcMs` INTEGER NOT NULL, `elapsedMs` INTEGER NOT NULL, `trackedM` REAL NOT NULL, `estimatedM` REAL NOT NULL, `unknownMs` INTEGER NOT NULL, `outageMs` INTEGER NOT NULL, `maxBoundM` REAL, `endReason` TEXT NOT NULL, `expiresAtUtcMs` INTEGER NOT NULL, `consentGeneration` INTEGER NOT NULL, PRIMARY KEY(`sessionId`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `privacy_preferences` (`id` INTEGER NOT NULL, `historyEnabled` INTEGER NOT NULL, `policyVersion` INTEGER NOT NULL, `consentGeneration` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("INSERT INTO privacy_preferences VALUES (1,1,1,2)")
            db.execSQL("INSERT INTO navigation_session VALUES ('old','CAR',1,1,2,0,0,0,NULL,'stop',5000,2)")
            db.execSQL("PRAGMA user_version=1")
        }
        val db = open(path)
        try {
            val repo = TripHistoryRepository(db.historyDao())
            assertNull(repo.listSummaries(2000).single().plannedDistanceM)
            assertTrue(repo.stopAndPersist(repo.beginTrip("CAR", 1000, 0), stop) is SaveResult.Saved)
        } finally { db.close() }
        val next = open(path)
        try {
            val repo = TripHistoryRepository(next.historyDao())
            val rows = repo.listSummaries(3000)
            assertEquals(2, rows.size)
            assertEquals(25.0, rows.first().plannedDistanceM!!, 0.0)
            assertTrue(repo.deleteSummary("old"))
            assertTrue(repo.listSummaries(2000 + TripHistoryRepository.THIRTY_DAYS_MS).isEmpty())
        } finally { next.close() }
    }

    @Test fun racingWithdrawalCannotResurrectHistory() = runBlocking {
        val db = open(temp.newFile().absolutePath)
        try {
            val repo = TripHistoryRepository(db.historyDao())
            val other = TripHistoryRepository(db.historyDao())
            repeat(10) {
                repo.setHistoryEnabled(true)
                val capture = repo.beginTrip("CAR", 1000, 0)
                coroutineScope {
                    launch(Dispatchers.IO) { repo.stopAndPersist(capture, stop) }
                    launch(Dispatchers.IO) { other.setHistoryEnabled(false) }
                }
                assertTrue(repo.listSummaries(3000).isEmpty())
            }
        } finally { db.close() }
    }
}
