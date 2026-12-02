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
 *   adb shell am broadcast -a com.revlo.app.DEBUG_RING -p com.haider_oneroot.PushUpAI --es mission pushup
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
