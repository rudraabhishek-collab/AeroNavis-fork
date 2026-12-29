package org.aeronavis.storage.history

import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(tableName = "navigation_session")
data class NavigationSessionEntity(
    @PrimaryKey val sessionId: String,
    val mode: String,
    val startUtcMs: Long,
    val elapsedMs: Long,
    val trackedM: Double,
    val estimatedM: Double,
    val unknownMs: Long,
    val outageMs: Long,
    val maxBoundM: Double?,
    val endReason: String,
    val expiresAtUtcMs: Long,
    val consentGeneration: Int,
    val endUtcMs: Long? = null,
    val plannedDistanceM: Double? = null,
    val modelVersion: String? = null
)

@Entity(tableName = "privacy_preferences")
data class PrivacyPreferencesEntity(
    @PrimaryKey val id: Int = 1,
    val historyEnabled: Boolean = false,
    val policyVersion: Int = 1,
    val consentGeneration: Int = 0
)

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: NavigationSessionEntity)

    @Query("SELECT * FROM navigation_session WHERE expiresAtUtcMs > :nowUtcMs AND startUtcMs <= :nowUtcMs ORDER BY startUtcMs DESC")
    suspend fun listActiveSessions(nowUtcMs: Long): List<NavigationSessionEntity>

    @Query("DELETE FROM navigation_session WHERE sessionId = :sessionId")
    suspend fun deleteSession(sessionId: String): Int

    @Query("DELETE FROM navigation_session")
    suspend fun deleteAllSessions(): Int

    @Query("DELETE FROM navigation_session WHERE expiresAtUtcMs <= :nowUtcMs")
    suspend fun purgeExpired(nowUtcMs: Long): Int

    @Query("SELECT * FROM privacy_preferences WHERE id = 1")
    suspend fun getPreferences(): PrivacyPreferencesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreferences(prefs: PrivacyPreferencesEntity)

    // Room serializes these operations on the writer connection, across repository instances.
    @Transaction
    suspend fun changeConsent(enabled: Boolean?): PrivacyPreferencesEntity {
        val old = getPreferences() ?: PrivacyPreferencesEntity()
        if (enabled != true) deleteAllSessions()
        val next = old.copy(historyEnabled = enabled ?: old.historyEnabled,
            consentGeneration = Math.addExact(old.consentGeneration, 1))
        upsertPreferences(next)
        return next
    }

    @Transaction
    suspend fun saveIfCurrent(session: NavigationSessionEntity): Boolean {
        val prefs = getPreferences() ?: return false
        if (!prefs.historyEnabled || prefs.consentGeneration != session.consentGeneration) return false
        insertSession(session)
        return true
    }
}

@Database(
    entities = [NavigationSessionEntity::class, PrivacyPreferencesEntity::class],
    version = 2,
    exportSchema = true
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao
}

val HISTORY_MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE navigation_session ADD COLUMN endUtcMs INTEGER")
        connection.execSQL("ALTER TABLE navigation_session ADD COLUMN plannedDistanceM REAL")
        connection.execSQL("ALTER TABLE navigation_session ADD COLUMN modelVersion TEXT")
    }
}
