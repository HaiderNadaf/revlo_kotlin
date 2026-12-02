package com.revlo.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.revlo.app.MainActivity
import com.revlo.app.data.Alarm
import com.revlo.app.data.nextOccurrence
import com.revlo.app.data.toEpochMillis
import java.time.LocalDateTime

/**
 * Registers alarms with AlarmManager.setAlarmClock() — the strongest alarm
 * Android has: exact, wakes the device from Doze, and shown as the system's
 * "next alarm". One PendingIntent per alarm (keyed by its id) holds the NEXT
 * occurrence; when it fires, the ring service schedules the following one.
 */
class AlarmScheduler(private val context: Context) {
    private val am get() = context.getSystemService(AlarmManager::class.java)

    /** Appends a line to the on-device alarm log. */
    fun log(message: String) = AlarmLog.add(context, message)

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    /**
     * Schedules the alarm's next occurrence. Returns true when an EXACT alarm was
     * registered; false means exact access is off and a best-effort inexact alarm
     * was set instead (the UI warns the user).
     */
    fun schedule(alarm: Alarm, from: LocalDateTime = LocalDateTime.now()): Boolean {
        val next = alarm.nextOccurrence(from)
        if (next == null) {
            cancel(alarm.id)
            return true
        }
        return scheduleAt(alarm.id, next.toEpochMillis(), test = false)
    }

    /** A real alarm `seconds` from now, to prove alarms ring on this phone. */
    fun scheduleTest(seconds: Int = 10): Boolean =
        scheduleAt(TEST_ID, System.currentTimeMillis() + maxOf(seconds, 5) * 1000L, test = true)

    private fun scheduleAt(id: String, atMillis: Long, test: Boolean): Boolean {
        val operation = firePendingIntent(id, test)
        return if (canScheduleExact()) {
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(atMillis, showPendingIntent()), operation)
                AlarmLog.add(context, "scheduled $id for ${java.text.SimpleDateFormat("EEE d MMM HH:mm:ss", java.util.Locale.US).format(java.util.Date(atMillis))}")
                true
            } catch (e: SecurityException) {
                AlarmLog.add(context, "EXACT ALARM REFUSED for $id: ${e.message}")
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, operation)
                false
            }
        } else {
            AlarmLog.add(context, "exact alarms NOT allowed, inexact fallback for $id")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, operation)
            false
        }
    }

    /**
     * True while Android still holds this alarm. A force-stopped app loses its
     * PendingIntents, so false here (for an alarm we scheduled) means the OS or the
     * OEM power manager wiped it.
     */
    fun isScheduled(id: String): Boolean = PendingIntent.getBroadcast(
        context, id.hashCode(), fireIntent(id, test = false),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) != null

    fun cancel(id: String) {
        AlarmLog.add(context, "cancelled $id")
        am.cancel(firePendingIntent(id, test = false))
    }

    private fun fireIntent(id: String, test: Boolean) = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            // Unique data per alarm so PendingIntents never collide.
            data = android.net.Uri.parse("revlo://alarm/$id")
            putExtra(EXTRA_ALARM_ID, id)
            putExtra(EXTRA_TEST, test)
    }

    private fun firePendingIntent(id: String, test: Boolean): PendingIntent {
        return PendingIntent.getBroadcast(
            context, id.hashCode(), fireIntent(id, test),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** What opens when the user taps the alarm icon in the system clock/status bar. */
    private fun showPendingIntent(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val TAG = "RevloScheduler"
        const val ACTION_FIRE = "com.revlo.app.ALARM_FIRE"
        const val EXTRA_ALARM_ID = "alarmId"
        const val EXTRA_TEST = "test"
        const val TEST_ID = "revlo-test-alarm"
    }
}
