package org.aeronavis.storage.regions

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Entity(
    tableName = "region_version", primaryKeys = ["region_id", "version"],
    indices = [Index(value = ["relative_path"], unique = true),
        Index(value = ["region_id", "release_seq"], unique = true)]
)
internal data class Installed(
    val region_id: String,
    val version: String,
    val release_seq: Long,
    val bytes: Long,
    val relative_path: String,
    val coverage_path: String,
    val source_date: String,
    val graph_format: String,
    val manifest_digest: String,
    val state: String,
    val verified_at_ms: Long,
    val created_at_ms: Long,
    val updated_at_ms: Long
)

@Entity(
    tableName = "active_region",
    foreignKeys = [ForeignKey(
        entity = Installed::class, parentColumns = ["region_id", "version"],
        childColumns = ["region_id", "version"], onDelete = ForeignKey.RESTRICT,
        onUpdate = ForeignKey.RESTRICT
    )],
    indices = [Index("region_id", "version")]
)
internal data class Active(
    @PrimaryKey val region_id: String,
    val version: String,
    val max_release_seq: Long,
    val created_at_ms: Long,
    val updated_at_ms: Long
)

// Independent of the pointer so that removal or loss of all local files cannot reset trust.
@Entity(tableName = "region_floor")
internal data class Floor(@PrimaryKey val region_id: String, val max_release_seq: Long)

@Dao
internal interface RegionDao {
    @Query("SELECT * FROM active_region WHERE region_id=:region")
    suspend fun active(region: String): Active?

    @Query("SELECT * FROM region_version ORDER BY release_seq DESC")
    suspend fun versions(): List<Installed>

    @Query("SELECT max_release_seq FROM region_floor WHERE region_id=:region")
    suspend fun floor(region: String): Long?

    @Upsert suspend fun advance(floor: Floor)
    @Insert suspend fun insert(pack: Installed)
    @Upsert suspend fun select(active: Active)
    @Delete suspend fun clear(active: Active)
    @Delete suspend fun forget(pack: Installed)

    @Query("UPDATE region_version SET state='quarantined' WHERE relative_path=:path")
    suspend fun quarantine(path: String)
}

@Database(entities = [Installed::class, Active::class, Floor::class], version = 2)
abstract class RegionDatabase : RoomDatabase() {
    internal abstract fun regions(): RegionDao
}

val REGION_MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE region_floor (region_id TEXT NOT NULL PRIMARY KEY, max_release_seq INTEGER NOT NULL)"
        )
        connection.execSQL("""
            INSERT INTO region_floor SELECT region_id, MAX(seq) FROM (
                SELECT region_id, max_release_seq AS seq FROM active_region
                UNION ALL SELECT region_id, release_seq FROM region_version
            ) GROUP BY region_id
        """.trimIndent())
        installGuards(connection)
    }
}

val REGION_CALLBACK = object : RoomDatabase.Callback() {
    override fun onCreate(connection: SQLiteConnection) = installGuards(connection)
}

private fun installGuards(db: SQLiteConnection) {
    db.execSQL("""
        CREATE TRIGGER floor_guard BEFORE UPDATE ON region_floor
        WHEN NEW.max_release_seq < OLD.max_release_seq OR NEW.region_id != OLD.region_id
        BEGIN SELECT RAISE(ABORT, 'release downgrade'); END
    """.trimIndent())
    db.execSQL("""
        CREATE TRIGGER permanent_floor BEFORE DELETE ON region_floor
        BEGIN SELECT RAISE(ABORT, 'keep release floor'); END
    """.trimIndent())
    for (action in listOf("INSERT", "UPDATE")) {
        db.execSQL("""
            CREATE TRIGGER active_$action BEFORE $action ON active_region
            WHEN NOT EXISTS (
                SELECT 1 FROM region_version v JOIN region_floor f USING(region_id)
                WHERE v.region_id=NEW.region_id AND v.version=NEW.version AND v.state='verified'
                  AND f.max_release_seq=NEW.max_release_seq AND v.release_seq<=f.max_release_seq
            ) BEGIN SELECT RAISE(ABORT, 'invalid region selection'); END
        """.trimIndent())
    }
    db.execSQL("""
        CREATE TRIGGER quarantine_guard BEFORE UPDATE ON region_version
        WHEN NEW.state!='quarantined' OR EXISTS (
            SELECT 1 FROM active_region WHERE region_id=OLD.region_id AND version=OLD.version
        ) BEGIN SELECT RAISE(ABORT, 'invalid quarantine'); END
    """.trimIndent())
    db.execSQL("""
        CREATE TRIGGER immutable_pack BEFORE UPDATE OF region_id,version,release_seq,bytes,
            relative_path,coverage_path,source_date,graph_format,manifest_digest ON region_version
        BEGIN SELECT RAISE(ABORT, 'immutable region'); END
    """.trimIndent())
}
