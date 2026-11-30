package com.revlo.app.data

import android.util.Log
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

/**
 * Mirrors the signed-in user's whole state to the Supabase `user_data` table
 * (one JSON blob per user, same shape the Expo app wrote), debounced so a burst
 * of changes writes once. Guests are never synced.
 *
 * On first sign-in on this phone (no local alarms yet), it restores alarms and
 * wake-up history from that backup — so moving from the old app keeps your data.
 */
@OptIn(FlowPreview::class)
class CloudSync(
    private val auth: AuthRepository,
    private val alarms: AlarmRepository,
    private val history: HistoryRepository,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    fun start() {
        // Restore once per signed-in user, if this phone has nothing for them yet.
        scope.launch {
            auth.state.map { it.user?.id }.distinctUntilChanged().filterNotNull().collect { id ->
                runCatching { restoreIfEmpty(id) }.onFailure { Log.w(TAG, "restore failed", it) }
            }
        }

        scope.launch {
            combine(
                auth.state,
                alarms.alarms,
                alarms.dismissals,
                history.stats(alarms.dismissals),
                combine(history.pushups, history.walks, history.scans, history.searches) { p, w, sc, se ->
                    listOf(p, w, sc, se)
                },
            ) { a, alarmList, dismissals, stats, logs ->
                val user = a.user ?: return@combine null
                @Suppress("UNCHECKED_CAST")
                user to buildPayload(
                    user, alarmList, dismissals, stats,
                    logs[0] as List<PushupSession>, logs[1] as List<WalkSession>,
                    logs[2] as List<ScanResult>, logs[3] as List<SearchResult>,
                )
            }
                .filterNotNull()
                .distinctUntilChanged()
                .debounce(1200)
                .collect { (user, payload) -> save(user.id, payload) }
        }
    }

    private suspend fun buildPayload(
        user: LocalUser,
        alarmList: List<Alarm>,
        dismissals: List<DismissRecord>,
        stats: Stats,
        pushups: List<PushupSession>,
        walks: List<WalkSession>,
        scans: List<ScanResult>,
        searches: List<SearchResult>,
    ): JsonObject {
        val onboardingSeen = settings.onboardingSeen(user.id).first()
        return buildJsonObject {
            put("email", user.email)
            put("name", user.name)
            put("onboardingSeen", onboardingSeen)
            putJsonArray("alarms") {
                alarmList.forEach { a ->
                    addJsonObject {
                        put("id", a.id); put("hour", a.hour); put("minute", a.minute)
                        putJsonArray("days") { a.days.sorted().forEach { add(it) } }
                        put("enabled", a.enabled); put("label", a.label)
                        put("mission", a.mission.key); put("difficulty", a.difficulty.key)
                        put("sound", a.sound.key); put("snoozeMinutes", a.snoozeMinutes)
                        put("vibrate", a.vibrate)
                        putJsonArray("notificationIds") {}
                        put("createdAt", iso(a.createdAt))
                    }
                }
            }
            putJsonArray("pushupSessions") {
                pushups.forEach { s ->
                    addJsonObject {
                        put("id", s.id.toString()); put("date", iso(s.date)); put("reps", s.reps)
                        put("durationSec", s.durationSec); put("formScore", s.formScore)
                    }
                }
            }
            putJsonArray("walkSessions") {
                walks.forEach { s ->
                    addJsonObject {
                        put("id", s.id.toString()); put("date", iso(s.date)); put("steps", s.steps)
                        put("distanceKm", s.distanceKm); put("durationSec", s.durationSec); put("calories", s.calories)
                    }
                }
            }
            putJsonArray("scans") {
                scans.forEach { s ->
                    addJsonObject {
                        put("id", s.id.toString()); put("date", iso(s.date)); put("imageUri", s.imageUri)
                        put("title", s.title); put("detail", s.detail); putFacts(s.facts)
                    }
                }
            }
            putJsonArray("searches") {
                searches.forEach { s ->
                    addJsonObject {
                        put("id", s.id.toString()); put("date", iso(s.date)); put("query", s.query)
                        put("title", s.title); put("detail", s.detail); putFacts(s.facts)
                    }
                }
            }
            putJsonArray("dismissals") {
                dismissals.forEach { d ->
                    addJsonObject {
                        put("alarmId", d.alarmId); put("date", iso(d.date)); put("mission", d.mission)
                        put("score", d.score); put("secondsToDismiss", d.secondsToDismiss)
                    }
                }
            }
            putJsonObject("stats") {
                put("missionsCompleted", stats.missionsDone)
                put("pushups", pushups.size); put("walks", walks.size)
                put("scans", stats.scans); put("searches", stats.searches)
                put("totalReps", stats.totalReps); put("totalSteps", stats.totalSteps)
                put("wakeUps", stats.wakeUps); put("streak", stats.streak)
                if (stats.fastest > 0) put("fastestDismissSec", stats.fastest) else put("fastestDismissSec", JsonNull)
                if (stats.avg > 0) put("avgDismissSec", stats.avg) else put("avgDismissSec", JsonNull)
            }
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putFacts(facts: List<Fact>) =
        putJsonArray("facts") { facts.forEach { f -> addJsonObject { put("label", f.label); put("value", f.value) } } }

    private suspend fun save(userId: String, payload: JsonObject) {
        if (!auth.hasSupabase) return
        try {
            auth.supabase.from(TABLE).upsert(
                buildJsonObject {
                    put("clerk_id", userId)
                    put("data", payload)
                    put("updated_at", Instant.now().toString())
                },
            ) { onConflict = "clerk_id" }
            Log.d(TAG, "saved user data to Supabase")
        } catch (e: Exception) {
            Log.w(TAG, "failed to save user data: ${e.message}")
        }
    }

    private suspend fun restoreIfEmpty(userId: String) {
        if (!auth.hasSupabase || alarms.localAlarmCount(userId) > 0) return
        val row = auth.supabase.from(TABLE)
            .select(Columns.list("data")) { filter { eq("clerk_id", userId) } }
            .decodeSingleOrNull<JsonObject>() ?: return
        val data = row["data"] as? JsonObject ?: return

        val restored = (data["alarms"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            runCatching {
                Alarm(
                    id = o.str("id") ?: return@mapNotNull null,
                    hour = o.int("hour") ?: 6,
                    minute = o.int("minute") ?: 0,
                    days = (o["days"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.intOrNull }.toSet(),
                    enabled = o["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                    label = o.str("label").orEmpty(),
                    mission = Mission.from(o.str("mission")),
                    difficulty = Difficulty.from(o.str("difficulty")),
                    sound = AlarmSound.from(o.str("sound")),
                    snoozeMinutes = o.int("snoozeMinutes") ?: 5,
                    vibrate = o["vibrate"]?.jsonPrimitive?.booleanOrNull ?: true,
                    createdAt = o.str("createdAt")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                        ?: System.currentTimeMillis(),
                )
            }.getOrNull()
        }
        if (restored.isNotEmpty()) alarms.importAlarms(userId, restored)

        val dismissals = (data["dismissals"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            DismissRecord(
                alarmId = o.str("alarmId") ?: return@mapNotNull null,
                date = o.str("date")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return@mapNotNull null,
                mission = o.str("mission") ?: "pushup",
                score = o.int("score") ?: 0,
                secondsToDismiss = o.int("secondsToDismiss") ?: 0,
            )
        }
        if (dismissals.isNotEmpty()) alarms.importDismissals(userId, dismissals)
        if (data["onboardingSeen"]?.jsonPrimitive?.booleanOrNull == true) settings.setOnboardingSeen(userId)
        Log.d(TAG, "restored ${restored.size} alarms and ${dismissals.size} wake-ups from cloud")
    }

    private fun JsonObject.str(k: String) = this[k]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
    private fun JsonObject.int(k: String) = this[k]?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull }

    /** Epoch millis → ISO-8601 string, matching the Expo app's `new Date().toISOString()`. */
    private fun iso(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    companion object {
        private const val TAG = "RevloSync"
        private const val TABLE = "user_data"
    }
}
