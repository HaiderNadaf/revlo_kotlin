package com.revlo.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.revlo.app.data.Alarm
import com.revlo.app.data.AlarmSound
import com.revlo.app.data.Difficulty
import com.revlo.app.data.DismissRecord
import com.revlo.app.data.Fact
import com.revlo.app.data.Mission
import com.revlo.app.data.PushupSession
import com.revlo.app.data.ScanResult
import com.revlo.app.data.SearchResult
import com.revlo.app.data.WalkSession
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/*
 * Every row carries `ownerId` (the signed-in user's id, or "local-guest") so one
 * account never sees another's alarms or history on a shared phone.
 */

@Entity(tableName = "alarms", indices = [Index("ownerId")])
data class AlarmEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val hour: Int,
    val minute: Int,
    /** Comma-separated 0..6 (0 = Sunday); empty = one-time. */
    val days: String,
    val enabled: Boolean,
    val label: String,
    val mission: String,
    val difficulty: String,
    val sound: String,
    val snoozeMinutes: Int,
    val vibrate: Boolean,
    val createdAt: Long,
)

fun AlarmEntity.toModel() = Alarm(
    id = id,
    hour = hour,
    minute = minute,
    days = days.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..6 }.toSet(),
    enabled = enabled,
    label = label,
    mission = Mission.from(mission),
    difficulty = Difficulty.from(difficulty),
    sound = AlarmSound.from(sound),
    snoozeMinutes = snoozeMinutes,
    vibrate = vibrate,
    createdAt = createdAt,
)

fun Alarm.toEntity(ownerId: String) = AlarmEntity(
    id = id,
    ownerId = ownerId,
    hour = hour,
    minute = minute,
    days = days.sorted().joinToString(","),
    enabled = enabled,
    label = label,
    mission = mission.key,
    difficulty = difficulty.key,
    sound = sound.key,
    snoozeMinutes = snoozeMinutes,
    vibrate = vibrate,
    createdAt = createdAt,
)

@Entity(tableName = "dismissals", indices = [Index("ownerId")])
data class DismissalEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val ownerId: String,
    val alarmId: String,
    val date: Long,
    val mission: String,
    val score: Int,
    val secondsToDismiss: Int,
)

fun DismissalEntity.toModel() = DismissRecord(alarmId, date, mission, score, secondsToDismiss)

@Entity(tableName = "pushup_sessions", indices = [Index("ownerId")])
data class PushupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerId: String,
    val date: Long,
    val reps: Int,
    val durationSec: Int,
    val formScore: Int?,
)

@Entity(tableName = "walk_sessions", indices = [Index("ownerId")])
data class WalkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerId: String,
    val date: Long,
    val steps: Int,
    val distanceKm: Double,
    val durationSec: Int,
    val calories: Int,
)

@Entity(tableName = "scans", indices = [Index("ownerId")])
data class ScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerId: String,
    val date: Long,
    val imageUri: String?,
    val title: String,
    val detail: String,
    /** JSON list of {label, value}. */
    val factsJson: String,
)

@Entity(tableName = "searches", indices = [Index("ownerId")])
data class SearchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerId: String,
    val date: Long,
    val query: String,
    val title: String,
    val detail: String,
    val factsJson: String,
)

@Serializable
private data class FactJson(val label: String, val value: String)

private val json = Json { ignoreUnknownKeys = true }

fun factsToJson(facts: List<Fact>): String = json.encodeToString(facts.map { FactJson(it.label, it.value) })
fun factsFromJson(raw: String): List<Fact> =
    runCatching { json.decodeFromString<List<FactJson>>(raw).map { Fact(it.label, it.value) } }.getOrDefault(emptyList())

fun PushupEntity.toModel() = PushupSession(id, date, reps, durationSec, formScore)
fun WalkEntity.toModel() = WalkSession(id, date, steps, distanceKm, durationSec, calories)
fun ScanEntity.toModel() = ScanResult(id, date, imageUri, title, detail, factsFromJson(factsJson))
fun SearchEntity.toModel() = SearchResult(id, date, query, title, detail, factsFromJson(factsJson))

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms WHERE ownerId = :owner ORDER BY hour * 60 + minute")
    fun observe(owner: String): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms WHERE ownerId = :owner")
    suspend fun all(owner: String): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): AlarmEntity?

    @Upsert
    suspend fun upsert(alarm: AlarmEntity)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM alarms WHERE ownerId = :owner")
    suspend fun count(owner: String): Int

    @Query("DELETE FROM alarms WHERE ownerId = :owner")
    suspend fun deleteAll(owner: String)
}

@Dao
interface HistoryDao {
    // Dismissals (wake-up records) — capped at 200 by the repository.
    @Query("SELECT * FROM dismissals WHERE ownerId = :owner ORDER BY date DESC LIMIT 200")
    fun dismissals(owner: String): Flow<List<DismissalEntity>>

    @Insert
    suspend fun insertDismissal(d: DismissalEntity)

    @Query("DELETE FROM dismissals WHERE ownerId = :owner")
    suspend fun clearDismissals(owner: String)

    @Query("SELECT * FROM pushup_sessions WHERE ownerId = :owner ORDER BY date DESC LIMIT 100")
    fun pushups(owner: String): Flow<List<PushupEntity>>

    @Query("SELECT * FROM walk_sessions WHERE ownerId = :owner ORDER BY date DESC LIMIT 100")
    fun walks(owner: String): Flow<List<WalkEntity>>

    @Query("SELECT * FROM scans WHERE ownerId = :owner ORDER BY date DESC LIMIT 50")
    fun scans(owner: String): Flow<List<ScanEntity>>

    @Query("SELECT * FROM searches WHERE ownerId = :owner ORDER BY date DESC LIMIT 50")
    fun searches(owner: String): Flow<List<SearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPushup(e: PushupEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWalk(e: WalkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScan(e: ScanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearch(e: SearchEntity)

    @Query("DELETE FROM pushup_sessions WHERE ownerId = :owner")
    suspend fun clearPushups(owner: String)

    @Query("DELETE FROM walk_sessions WHERE ownerId = :owner")
    suspend fun clearWalks(owner: String)

    @Query("DELETE FROM scans WHERE ownerId = :owner")
    suspend fun clearScans(owner: String)

    @Query("DELETE FROM searches WHERE ownerId = :owner")
    suspend fun clearSearches(owner: String)
}

@Database(
    entities = [
        AlarmEntity::class, DismissalEntity::class, PushupEntity::class,
        WalkEntity::class, ScanEntity::class, SearchEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class RevloDatabase : RoomDatabase() {
    abstract fun alarms(): AlarmDao
    abstract fun history(): HistoryDao

    companion object {
        fun build(context: Context): RevloDatabase =
            Room.databaseBuilder(context, RevloDatabase::class.java, "revlo.db").build()
    }
}
