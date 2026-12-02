package com.revlo.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.revlo.app.MainActivity
import com.revlo.app.R

/**
 * A quiet, always-on foreground service that runs while at least one alarm is
 * enabled. Its only job is to keep Revlo's process alive.
 *
 * Why: aggressive OEMs (Vivo, Oppo, Xiaomi…) stop an app once it is swiped from
 * recents and the screen goes off, and a stopped app's AlarmManager alarms are
 * never delivered. A foreground service with a visible notification is the one
 * thing those power managers respect. It plays no sound and does no work.
 */
class AlarmGuardService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
            AlarmLog.add(this, "guard service running")
        } catch (e: Exception) {
            AlarmLog.add(this, "guard service could NOT go foreground: ${e.message}")
            stopSelf()
        }
        // If the system kills it, bring it back.
        return START_STICKY
    }

    /** Swiping the app from recents must not take the guard down with it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        AlarmLog.add(this, "app swiped from recents (guard stays)")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        AlarmLog.add(this, "guard service destroyed")
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Revlo alarm active")
            .setContentText("Keeping your alarm ready to ring.")
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .setColor(0xFF0A0A0B.toInt())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "alarm_guard"
        private const val NOTIFICATION_ID = 4243

        /** Runs the guard while any alarm is enabled; stops it when none are. */
        fun sync(context: Context, hasEnabledAlarm: Boolean) {
            val intent = Intent(context, AlarmGuardService::class.java)
            if (hasEnabledAlarm) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: Exception) {
                    // Android blocks starting it from the background in some states;
                    // it starts the next time the app is opened or an alarm fires.
                    AlarmLog.add(context, "guard start blocked: ${e.javaClass.simpleName}")
                }
            } else {
                context.stopService(intent)
            }
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Alarm service", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps your alarms ready to ring."
                    setShowBadge(false)
                },
            )
        }
    }
}
