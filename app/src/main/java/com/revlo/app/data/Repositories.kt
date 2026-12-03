package com.revlo.app.data

import android.util.Log
import com.revlo.app.alarm.AlarmScheduler
import com.revlo.app.data.db.AlarmDao
import com.revlo.app.data.db.DismissalEntity
import com.revlo.app.data.db.HistoryDao
import com.revlo.app.data.db.PushupEntity
import com.revlo.app.data.db.ScanEntity
import com.revlo.app.data.db.SearchEntity
import com.revlo.app.data.db.WalkEntity
import com.revlo.app.data.db.factsToJson
import com.revlo.app.data.db.toEntity
import com.revlo.app.data.db.toModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * Alarms, persisted in Room. Scheduling is a side effect of every mutation, so no
 * screen can leave the OS holding a stale alarm.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlarmRepository(
    private val dao: AlarmDao,
    private val historyDao: HistoryDao,
    private val scheduler: AlarmScheduler,
    private val settings: SettingsStore,
    owner: Flow<String?>,
    private val scope: CoroutineScope,
) {
    private val ownerState: StateFlow<String?> = owner.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    val alarms: StateFlow<List<Alarm>> = ownerState
        .flatMapLatest { o -> if (o == null) flowOf(emptyList()) else dao.observe(o).map { l -> l.map { it.toModel() } } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val dismissals: StateFlow<List<DismissRecord>> = ownerState
        .flatMapLatest { o -> if (o == null) flowOf(emptyList()) else historyDao.dismissals(o).map { l -> l.map { it.toModel() } } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Soonest upcoming alarm, or null if all are off. */
    val nextAlarm: Flow<Pair<Alarm, LocalDateTime>?> = alarms.map { list ->
        val now = LocalDateTime.now()
        list.mapNotNull { a -> a.nextOccurrence(now)?.let { a to it } }.minByOrNull { it.second }
    }

    init {
        // When the owner settles (launch / sign-in / sign-out), make the OS
        // schedule match that owner's alarms. Only cancel everything when the
        // owner actually CHANGED since the last launch — never on a plain reopen.
        scope.launch {
            ownerState.collect { o -> if (o != null) syncScheduleFor(o) }
        }
    }

    private suspend fun syncScheduleFor(owner: String) {
        val last = settings.lastScheduledOwner()
        if (last != null && last != owner) {
            dao.all(last).forEach { scheduler.cancel(it.id) }
            Log.i(TAG, "owner changed $last → $owner: cancelled previous owner's alarms")
        }
        settings.setLastScheduledOwner(owner)

        // Diagnostic: before re-registering, note which alarms Android had LOST since
        // we scheduled them. A lost alarm means the app was force-stopped (typically
        // by an OEM power manager) — the reason an alarm "didn't ring".
        if (last == owner) {
            val enabled = dao.all(owner).filter { it.enabled }
            val lost = enabled.filterNot { scheduler.isScheduled(it.id) }
            scheduler.log(
                if (lost.isEmpty()) "app start: Android still held all ${enabled.size} alarms"
                else "app start: Android had LOST ${lost.size}/${enabled.size} alarms (app was force-stopped) → re-registering",
            )
        }
        rescheduleAll(owner)
    }

    /** True while this owner has at least one enabled alarm (drives the guard service). */
    val hasEnabledAlarm: Flow<Boolean> = ownerState
        .flatMapLatest { o -> if (o == null) kotlinx.coroutines.flow.emptyFlow() else dao.observe(o).map { l -> l.any { it.enabled } } }
        .distinctUntilChanged()

    /** Re-registers every enabled alarm for an owner (stable ids → no duplicates). */
    suspend fun rescheduleAll(owner: String) {
        val list = dao.all(owner).map { it.toModel() }
        list.forEach { if (it.enabled) scheduler.schedule(it) else scheduler.cancel(it.id) }
        Log.i(TAG, "rescheduled ${list.count { it.enabled }}/${list.size} alarms for $owner")
    }

    private fun requireOwner(): String = ownerState.value ?: GUEST_ID

    suspend fun get(id: String): Alarm? = dao.byId(id)?.toModel()

    /** Returns true if the OS accepted an EXACT alarm (false = exact access is off). */
    suspend fun add(draft: AlarmDraft): Boolean {
        val alarm = Alarm(
            id = "${System.currentTimeMillis().toString(36)}-${(0..9999).random().toString(36)}",
            hour = draft.hour, minute = draft.minute, days = draft.days, enabled = draft.enabled,
            label = draft.label, mission = draft.mission, difficulty = draft.difficulty, sound = draft.sound,
            snoozeMinutes = draft.snoozeMinutes, vibrate = draft.vibrate, createdAt = System.currentTimeMillis(),
        )
        dao.upsert(alarm.toEntity(requireOwner()))
        return scheduler.schedule(alarm)
    }

    suspend fun update(id: String, draft: AlarmDraft): Boolean {
        val existing = get(id) ?: return false
        val updated = existing.copy(
            hour = draft.hour, minute = draft.minute, days = draft.days, enabled = draft.enabled,
            label = draft.label, mission = draft.mission, difficulty = draft.difficulty, sound = draft.sound,
            snoozeMinutes = draft.snoozeMinutes, vibrate = draft.vibrate,
        )
        dao.upsert(updated.toEntity(requireOwner()))
        return if (updated.enabled) scheduler.schedule(updated) else { scheduler.cancel(id); true }
    }

    suspend fun toggle(id: String) {
        val a = get(id) ?: return
        val next = a.copy(enabled = !a.enabled)
        dao.upsert(next.toEntity(requireOwner()))
        if (next.enabled) scheduler.schedule(next) else scheduler.cancel(id)
    }

    suspend fun delete(id: String) {
        scheduler.cancel(id)
        dao.delete(id)
    }

    /**
     * Called by the ring service after an alarm fires: repeating alarms get their
     * next occurrence registered; one-time alarms switch off.
     */
    suspend fun onAlarmFired(id: String) {
        val entity = dao.byId(id) ?: return
        val alarm = entity.toModel()
        if (alarm.days.isEmpty()) {
            dao.upsert(entity.copy(enabled = false))
            scheduler.cancel(id)
        } else {
            // Schedule from one minute ahead so we don't re-pick the minute that just fired.
            scheduler.schedule(alarm, from = LocalDateTime.now().plusMinutes(1))
        }
    }

    suspend fun recordDismissal(alarmId: String, mission: Mission, score: Int, secondsToDismiss: Int) {
        historyDao.insertDismissal(
            DismissalEntity(
                ownerId = requireOwner(), alarmId = alarmId, date = System.currentTimeMillis(),
                mission = mission.key, score = score, secondsToDismiss = secondsToDismiss,
            ),
        )
    }

    suspend fun clearDismissals() = historyDao.clearDismissals(requireOwner())

    /** Account deletion: cancel every alarm this owner has with Android and erase them locally. */
    suspend fun eraseOwner(owner: String) {
        dao.all(owner).forEach { scheduler.cancel(it.id) }
        dao.deleteAll(owner)
        historyDao.clearDismissals(owner)
    }

    /** Restores alarms from a cloud backup (only used when this owner has none locally). */
    suspend fun importAlarms(owner: String, list: List<Alarm>) {
        list.forEach { dao.upsert(it.toEntity(owner)) }
        rescheduleAll(owner)
    }

    suspend fun importDismissals(owner: String, list: List<DismissRecord>) {
        list.forEach {
            historyDao.insertDismissal(
                DismissalEntity(ownerId = owner, alarmId = it.alarmId, date = it.date, mission = it.mission,
                    score = it.score, secondsToDismiss = it.secondsToDismiss),
            )
        }
    }

    suspend fun localAlarmCount(owner: String): Int = dao.count(owner)

    companion object { const val TAG = "RevloAlarms" }
}

/** Logs of completed mission activity. */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryRepository(
    private val dao: HistoryDao,
    owner: Flow<String?>,
    private val scope: CoroutineScope,
) {
    private val ownerState = owner.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)
    private fun <T> perOwner(block: (String) -> Flow<List<T>>): StateFlow<List<T>> = ownerState
        .flatMapLatest { o -> if (o == null) flowOf(emptyList()) else block(o) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val pushups = perOwner { o -> dao.pushups(o).map { l -> l.map { it.toModel() } } }
    val walks = perOwner { o -> dao.walks(o).map { l -> l.map { it.toModel() } } }
    val scans = perOwner { o -> dao.scans(o).map { l -> l.map { it.toModel() } } }
    val searches = perOwner { o -> dao.searches(o).map { l -> l.map { it.toModel() } } }

    private fun owner() = ownerState.value ?: GUEST_ID

    suspend fun addPushup(reps: Int, durationSec: Int, formScore: Int?, date: Long = System.currentTimeMillis()) =
        dao.insertPushup(PushupEntity(ownerId = owner(), date = date, reps = reps, durationSec = durationSec, formScore = formScore))

    suspend fun addWalk(steps: Int, distanceKm: Double, durationSec: Int, calories: Int, date: Long = System.currentTimeMillis()) =
        dao.insertWalk(WalkEntity(ownerId = owner(), date = date, steps = steps, distanceKm = distanceKm, durationSec = durationSec, calories = calories))

    suspend fun addScan(imageUri: String?, title: String, detail: String, facts: List<Fact>, date: Long = System.currentTimeMillis()) =
        dao.insertScan(ScanEntity(ownerId = owner(), date = date, imageUri = imageUri, title = title, detail = detail, factsJson = factsToJson(facts)))

    suspend fun addSearch(query: String, title: String, detail: String, facts: List<Fact>, date: Long = System.currentTimeMillis()) =
        dao.insertSearch(SearchEntity(ownerId = owner(), date = date, query = query, title = title, detail = detail, factsJson = factsToJson(facts)))

    /** Wipes logged missions (not alarms). */
    suspend fun reset() = eraseOwner(owner())

    /** Wipes one owner's logged missions (used by Clear history and account deletion). */
    suspend fun eraseOwner(o: String) {
        dao.clearPushups(o); dao.clearWalks(o); dao.clearScans(o); dao.clearSearches(o)
    }

    /** Summary used by the Settings screen and the cloud backup. */
    fun stats(dismissals: Flow<List<DismissRecord>>): Flow<Stats> =
        combine(pushups, walks, scans, searches, dismissals) { p, w, sc, se, d ->
            val times = d.map { it.secondsToDismiss }.filter { it > 0 }
            Stats(
                wakeUps = d.size,
                fastest = times.minOrNull() ?: 0,
                avg = if (times.isEmpty()) 0 else times.average().toInt(),
                totalReps = p.sumOf { it.reps },
                totalSteps = w.sumOf { it.steps },
                scans = sc.size,
                searches = se.size,
                missionsDone = p.size + w.size + sc.size + se.size,
                streak = wakeStreak(d),
            )
        }
}

data class Stats(
    val wakeUps: Int = 0,
    val fastest: Int = 0,
    val avg: Int = 0,
    val totalReps: Int = 0,
    val totalSteps: Int = 0,
    val scans: Int = 0,
    val searches: Int = 0,
    val missionsDone: Int = 0,
    val streak: Int = 0,
)
