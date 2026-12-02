package com.revlo.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.revlo.app.RevloApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** AlarmManager fires this at the alarm time → start the ringing service. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID) ?: return
        val test = intent.getBooleanExtra(AlarmScheduler.EXTRA_TEST, false)
        AlarmLog.add(context, "RECEIVED alarm $id (test=$test)")
        // Exact-alarm broadcasts are allowed to start a foreground service from the background.
        AlarmRingService.start(context, id, test)
    }

    companion object { const val TAG = "RevloReceiver" }
}

/**
 * AlarmManager forgets everything on reboot (and exact alarms can shift on a
 * time/zone change), so re-register the last signed-in owner's alarms.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmLog.add(context, "reschedule trigger: ${intent.action}")
        val pending = goAsync()
        val graph = (context.applicationContext as RevloApp).graph
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                graph.settings.lastScheduledOwner()?.let { graph.alarmRepository.rescheduleAll(it) }
            } finally {
                pending.finish()
            }
        }
    }
}
