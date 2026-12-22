package de.networkxxiii.fernseher.core.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/*
 * The offline cache: whole broadcast days as the API delivers them. It is only a cache: a schema change
 * drops it (fallbackToDestructiveMigration) and the next sync fills it again.
 */

/** A programme. [day] is the broadcast day it starts in (epoch day); times are epoch seconds. */
@Entity(tableName = "programme", indices = [Index("day"), Index("start_s"), Index("channel", "start_s")])
data class ProgrammeRow(
    @PrimaryKey val id: Long,
    val day: Long,
    val channel: String,
    @ColumnInfo(name = "start_s") val start: Long,
    @ColumnInfo(name = "end_s") val end: Long,
    val title: String,
    val subtitle: String,
    val description: String,
    val genre: String?,
    /** Comma-separated. */
    val flags: String,
    @ColumnInfo(name = "min_age") val minAge: Int?,
    val mediathek: Boolean,
    @ColumnInfo(name = "rerun_group") val group: Long?,
)

/** A synced broadcast day: its ETag, when it last changed and when it was last checked. */
@Entity(tableName = "day")
data class DayRow(
    @PrimaryKey val day: Long,
    val etag: String?,
    @ColumnInfo(name = "fetched_s") val fetched: Long,
    @ColumnInfo(name = "checked_s") val checked: Long,
)

@Entity(tableName = "channel")
data class ChannelRow(@PrimaryKey val key: String, val number: Int, val name: String)

@Entity(tableName = "variant", indices = [Index("channel_key")])
data class VariantRow(
    @PrimaryKey val slug: String,
    @ColumnInfo(name = "channel_key") val channelKey: String,
    val name: String,
    val position: Int,
)

@Entity(tableName = "genre", primaryKeys = ["lang", "code"])
data class GenreRow(
    val lang: String,
    val code: String,
    val label: String,
    val colour: String?,
    val filter: Boolean,
    val position: Int,
)

/** The state of the last complete sync; one row. Days are a comma-separated list of ISO dates. */
@Entity(tableName = "sync")
data class SyncRow(
    @PrimaryKey val id: Int = 0,
    @ColumnInfo(name = "info_etag") val infoEtag: String? = null,
    @ColumnInfo(name = "channels_etag") val channelsEtag: String? = null,
    @ColumnInfo(name = "genres_etag_de") val genresEtagDe: String? = null,
    @ColumnInfo(name = "genres_etag_en") val genresEtagEn: String? = null,
    @ColumnInfo(name = "epg_updated_s") val epgUpdated: Long? = null,
    @ColumnInfo(name = "archive_first") val archiveFirst: Long? = null,
    val days: String = "",
    @ColumnInfo(name = "last_sync_s") val lastSync: Long? = null,
)

@Dao
interface CacheDao {
    @Query("SELECT * FROM sync WHERE id = 0")
    fun observeSync(): Flow<SyncRow?>

    @Query("SELECT * FROM sync WHERE id = 0")
    suspend fun sync(): SyncRow?

    @Upsert
    suspend fun putSync(row: SyncRow)

    @Query("SELECT * FROM channel ORDER BY number")
    fun observeChannels(): Flow<List<ChannelRow>>

    @Query("SELECT * FROM variant ORDER BY channel_key, position")
    fun observeVariants(): Flow<List<VariantRow>>

    @Query("DELETE FROM channel")
    suspend fun deleteChannels()

    @Query("DELETE FROM variant")
    suspend fun deleteVariants()

    @Insert
    suspend fun insertChannels(rows: List<ChannelRow>)

    @Insert
    suspend fun insertVariants(rows: List<VariantRow>)

    @Transaction
    suspend fun replaceChannels(channels: List<ChannelRow>, variants: List<VariantRow>) {
        deleteChannels()
        deleteVariants()
        insertChannels(channels)
        insertVariants(variants)
    }

    @Query("SELECT * FROM genre WHERE lang = :lang ORDER BY position")
    fun observeGenres(lang: String): Flow<List<GenreRow>>

    @Query("DELETE FROM genre WHERE lang = :lang")
    suspend fun deleteGenres(lang: String)

    @Insert
    suspend fun insertGenres(rows: List<GenreRow>)

    @Transaction
    suspend fun replaceGenres(lang: String, rows: List<GenreRow>) {
        deleteGenres(lang)
        insertGenres(rows)
    }

    @Query("SELECT * FROM day")
    suspend fun days(): List<DayRow>

    @Query("DELETE FROM programme WHERE day = :day")
    suspend fun deleteProgrammesOfDay(day: Long)

    /** REPLACE: a programme running past 05:00 comes with both days and is stored once. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgrammes(rows: List<ProgrammeRow>)

    @Upsert
    suspend fun putDay(row: DayRow)

    @Transaction
    suspend fun replaceDay(day: DayRow, rows: List<ProgrammeRow>) {
        deleteProgrammesOfDay(day.day)
        insertProgrammes(rows)
        putDay(day)
    }

    @Query("UPDATE day SET checked_s = :at WHERE day = :day")
    suspend fun touchDay(day: Long, at: Long)

    /** The next sync reads every day in full (descriptions withheld or shown again since). */
    @Query("UPDATE day SET etag = NULL")
    suspend fun forgetDayEtags()

    /** Drops what lies outside the synced range; a programme still running into it stays. */
    @Query("DELETE FROM programme WHERE end_s <= :fromS OR day > :lastDay")
    suspend fun pruneProgrammes(fromS: Long, lastDay: Long)

    @Query("DELETE FROM day WHERE day < :firstDay OR day > :lastDay")
    suspend fun pruneDays(firstDay: Long, lastDay: Long)

    @Query("SELECT * FROM programme WHERE end_s > :fromS AND start_s < :toS ORDER BY channel, start_s")
    fun observeProgrammes(fromS: Long, toS: Long): Flow<List<ProgrammeRow>>

    /** Programmes running at or after [fromS], by start, without their descriptions (search reads ~30 days). */
    @Query(
        "SELECT id, day, channel, start_s, end_s, title, subtitle, '' AS description, genre, flags, min_age, " +
            "mediathek, rerun_group FROM programme WHERE end_s > :fromS ORDER BY start_s",
    )
    fun observeProgrammesFrom(fromS: Long): Flow<List<ProgrammeRow>>

    @Query("SELECT * FROM programme WHERE id = :id")
    suspend fun programme(id: Long): ProgrammeRow?
}

@Database(
    entities = [ProgrammeRow::class, DayRow::class, ChannelRow::class, VariantRow::class, GenreRow::class, SyncRow::class],
    version = 1,
    exportSchema = true,
)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun cache(): CacheDao
}
