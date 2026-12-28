package org.aeronavis.storage.history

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
    val consentGeneration: Int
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
    fun insertSession(session: NavigationSessionEntity)

    @Query("SELECT * FROM navigation_session WHERE expiresAtUtcMs > :nowUtcMs AND startUtcMs <= :nowUtcMs ORDER BY startUtcMs DESC")
    fun listActiveSessions(nowUtcMs: Long): List<NavigationSessionEntity>

    @Query("DELETE FROM navigation_session WHERE sessionId = :sessionId")
    fun deleteSession(sessionId: String): Int

    @Query("DELETE FROM navigation_session")
    fun deleteAllSessions(): Int

    @Query("DELETE FROM navigation_session WHERE expiresAtUtcMs <= :nowUtcMs")
    fun purgeExpired(nowUtcMs: Long): Int

    @Query("SELECT * FROM privacy_preferences WHERE id = 1")
    fun getPreferences(): PrivacyPreferencesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertPreferences(prefs: PrivacyPreferencesEntity)
}

@Database(
    entities = [NavigationSessionEntity::class, PrivacyPreferencesEntity::class],
    version = 1,
    exportSchema = true
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao
}
