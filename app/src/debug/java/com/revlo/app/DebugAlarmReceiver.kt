package com.revlo.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.revlo.app.alarm.AlarmRingService
import com.revlo.app.data.Alarm
import com.revlo.app.data.AlarmSound
import com.revlo.app.data.Difficulty
import com.revlo.app.data.GUEST_ID
import com.revlo.app.data.Mission
import com.revlo.app.data.db.toEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * DEBUG BUILDS ONLY (src/debug) — lets a developer fire a real alarm from adb:
 *
 *   adb shell am broadcast -a com.revlo.app.DEBUG_RING -p com.haidernadaf.revlo --es mission pushup
 *
 * Creates (or reuses) a test alarm with that mission and starts the real ring
 * service, exactly as AlarmManager would at the alarm time.
 */
class DebugAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val mission = Mission.from(intent.getStringExtra("mission"))
        val id = "debug-${mission.key}"
        val pending = goAsync()
        val graph = (context.applicationContext as RevloApp).graph
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.getBooleanExtra("demo", false)) {
                    seedDemo(graph)
                    return@launch
                }
                // Ring an existing alarm by id (e.g. a demo alarm), as AlarmManager would.
                intent.getStringExtra("id")?.let { existing ->
                    if (graph.alarmRepository.get(existing) != null) {
                        AlarmRingService.start(context, existing, test = false)
                        return@launch
                    }
                }
                if (intent.getBooleanExtra("stop", false)) {
                    // Clean up after a test: silence, release the app, delete the test alarm.
                    AlarmRingService.stop(context)
                    graph.settings.clearActiveAlarm()
                    Mission.entries.forEach { graph.alarmRepository.delete("debug-${it.key}") }
                    Log.i("RevloDebug", "debug alarms stopped and removed")
                    return@launch
                }
                val alarm = Alarm(
                    id = id, hour = 6, minute = 0, days = setOf(1, 2, 3, 4, 5), enabled = true,
                    label = "Debug ${mission.label}", mission = mission, difficulty = Difficulty.EASY,
                    sound = AlarmSound.DEFAULT, snoozeMinutes = 0, vibrate = true, createdAt = System.currentTimeMillis(),
                )
                if (intent.getBooleanExtra("schedule", false)) {
                    // Real path: a one-time alarm at the next minute, through AlarmManager.
                    val at = java.time.LocalDateTime.now().plusSeconds(70)
                    val real = alarm.copy(hour = at.hour, minute = at.minute, days = emptySet())
                    graph.db.alarms().upsert(real.toEntity(GUEST_ID))
                    val exact = graph.scheduler.schedule(real)
                    Log.i("RevloDebug", "scheduled $id for ${at.hour}:${at.minute} exact=$exact")
                } else {
                    graph.db.alarms().upsert(alarm.toEntity(GUEST_ID))
                    Log.i("RevloDebug", "firing debug alarm $id")
                    AlarmRingService.start(context, id, test = false)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * DEBUG ONLY — fills the app with realistic sample data for store screenshots:
 *   adb shell am broadcast -a com.revlo.app.DEBUG_RING -p com.haidernadaf.revlo --ez demo true
 * Uses guest mode (local only), so nothing is written to the real backend.
 */
private suspend fun seedDemo(graph: AppGraph) {
    val s = graph.settings
    s.setGuest(true)
    s.setOnboardingSeen(GUEST_ID)
    s.setAutostartConfirmed()
    s.setVivoPowerConfirmed()

    val now = System.currentTimeMillis()
    fun alarm(id: String, h: Int, m: Int, days: Set<Int>, label: String, mission: Mission, diff: Difficulty, on: Boolean = true) =
        Alarm(id, h, m, days, on, label, mission, diff, AlarmSound.DEFAULT, 0, true, now)

    val alarms = listOf(
        alarm("demo-1", 6, 0, setOf(1, 2, 3, 4, 5), "Gym day", Mission.PUSHUP, Difficulty.MEDIUM),
        alarm("demo-2", 6, 30, setOf(1, 3, 5), "Leg day", Mission.SQUAT, Difficulty.MEDIUM),
        alarm("demo-3", 7, 15, setOf(1, 2, 3, 4, 5), "Study", Mission.MATH, Difficulty.HARD),
        alarm("demo-4", 8, 0, setOf(0, 6), "Weekend walk", Mission.WALK, Difficulty.EASY),
        alarm("demo-5", 5, 30, setOf(2, 4), "Early run", Mission.WALK, Difficulty.HARD, on = false),
    )
    alarms.forEach { graph.db.alarms().upsert(it.toEntity(GUEST_ID)) }
    graph.alarmRepository.rescheduleAll(GUEST_ID)

    // A 12-day wake-up streak with believable, improving dismiss times.
    val day = 24L * 60 * 60 * 1000
    val h = graph.db.history()
    val missions = listOf("pushup", "squat", "math", "pushup", "walk", "pushup")
    for (i in 1..12) {
        val at = now - i * day
        val mission = missions[i % missions.size]
        h.insertDismissal(
            com.revlo.app.data.db.DismissalEntity(
                ownerId = GUEST_ID, alarmId = "demo-1", date = at, mission = mission,
                score = if (mission == "math") 5 else 10, secondsToDismiss = 40 + i * 7,
            ),
        )
        if (mission == "pushup") h.insertPushup(com.revlo.app.data.db.PushupEntity(ownerId = GUEST_ID, date = at, reps = 10 + i % 4, durationSec = 50, formScore = null))
        if (mission == "walk") h.insertWalk(com.revlo.app.data.db.WalkEntity(ownerId = GUEST_ID, date = at, steps = 640 + i * 40, distanceKm = 0.5, durationSec = 420, calories = 24))
    }
    Log.i("RevloDebug", "demo data seeded")
}
