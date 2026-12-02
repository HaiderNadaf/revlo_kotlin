package com.revlo.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "revlo_settings")

/** The signed-in user, cached locally so it is known instantly and offline. */
data class LocalUser(val id: String, val email: String?, val name: String?)

/**
 * Small key/value settings. The cached user is the source of truth for "who is
 * signed in" — it survives offline token-refresh failures, so alarms are never
 * re-keyed to the anonymous owner (and cancelled) just because there's no signal.
 */
class SettingsStore(private val context: Context) {
    private val ds get() = context.dataStore

    private val kUserId = stringPreferencesKey("user_id")
    private val kUserEmail = stringPreferencesKey("user_email")
    private val kUserName = stringPreferencesKey("user_name")
    private val kGuest = booleanPreferencesKey("guest")
    private val kLastScheduledOwner = stringPreferencesKey("last_scheduled_owner")
    private val kAutostartConfirmed = booleanPreferencesKey("autostart_confirmed")
    private val kActiveAlarm = stringPreferencesKey("active_alarm")
    private val kActiveAlarmAt = androidx.datastore.preferences.core.longPreferencesKey("active_alarm_at")
    private fun kOnboarding(owner: String) = booleanPreferencesKey("onboarding_seen_$owner")

    /**
     * The alarm whose mission is still unfinished. Set when it rings, cleared only
     * when the mission is completed — while set, the app always opens that mission.
     * Expires after 12h so a stale record (e.g. after a reboot) can't lock the app forever.
     */
    val activeAlarm: Flow<String?> = ds.data.map { p ->
        val id = p[kActiveAlarm]
        val at = p[kActiveAlarmAt] ?: 0L
        if (id != null && System.currentTimeMillis() - at < 12 * 60 * 60 * 1000L) id else null
    }

    suspend fun setActiveAlarm(id: String) = ds.edit {
        it[kActiveAlarm] = id
        it[kActiveAlarmAt] = System.currentTimeMillis()
    }

    suspend fun clearActiveAlarm() = ds.edit { it.remove(kActiveAlarm); it.remove(kActiveAlarmAt) }

    val user: Flow<LocalUser?> = ds.data.map { p ->
        p[kUserId]?.let { LocalUser(it, p[kUserEmail], p[kUserName]) }
    }
    val guest: Flow<Boolean> = ds.data.map { it[kGuest] ?: false }
    val autostartConfirmed: Flow<Boolean> = ds.data.map { it[kAutostartConfirmed] ?: false }
    private val kVivoPowerConfirmed = booleanPreferencesKey("vivo_power_confirmed")
    val vivoPowerConfirmed: Flow<Boolean> = ds.data.map { it[kVivoPowerConfirmed] ?: false }
    suspend fun setVivoPowerConfirmed() = ds.edit { it[kVivoPowerConfirmed] = true }

    fun onboardingSeen(owner: String): Flow<Boolean> = ds.data.map { it[kOnboarding(owner)] ?: false }

    suspend fun saveUser(user: LocalUser) = ds.edit {
        it[kUserId] = user.id
        if (user.email != null) it[kUserEmail] = user.email else it.remove(kUserEmail)
        if (user.name != null) it[kUserName] = user.name else it.remove(kUserName)
    }

    suspend fun clearUser() = ds.edit {
        it.remove(kUserId); it.remove(kUserEmail); it.remove(kUserName)
    }

    suspend fun setGuest(value: Boolean) = ds.edit { it[kGuest] = value }
    suspend fun setOnboardingSeen(owner: String) = ds.edit { it[kOnboarding(owner)] = true }
    suspend fun setAutostartConfirmed() = ds.edit { it[kAutostartConfirmed] = true }

    suspend fun lastScheduledOwner(): String? = ds.data.first()[kLastScheduledOwner]
    suspend fun setLastScheduledOwner(owner: String) = ds.edit { it[kLastScheduledOwner] = owner }
}
