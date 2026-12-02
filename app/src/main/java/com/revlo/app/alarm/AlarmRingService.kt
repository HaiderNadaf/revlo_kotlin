package com.revlo.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.revlo.app.MainActivity
import com.revlo.app.R
import com.revlo.app.RevloApp
import com.revlo.app.data.Alarm
import com.revlo.app.data.AlarmSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Rings the alarm. A foreground service plays the tone on the ALARM stream in a
 * loop (through silent mode and Do Not Disturb), vibrates, holds a wake lock, and
 * shows a full-screen notification that opens the mission over the lock screen.
 *
 * It keeps ringing until the mission screen calls [stop] — there is no snooze or
 * dismiss button. While a real alarm rings, the alarm volume is pinned to max.
 */
class AlarmRingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeObserver: ContentObserver? = null
    private var previousAlarmVolume: Int? = null
    private val handler = Handler(Looper.getMainLooper())
    /** True from the first start until destroyed (covers test alarms too). */
    private var active = false
    private var current: Notification? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val alarmId = intent?.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID) ?: run {
            stopSelf(); return START_NOT_STICKY
        }
        val test = intent.getBooleanExtra(AlarmScheduler.EXTRA_TEST, false)
        AlarmLog.add(this, "ring service start for $alarmId (test=$test)")

        ensureChannel(this)

        // Another alarm fires while one is already ringing: keep the current one
        // going, but every startForegroundService() must be answered with
        // startForeground(), and the new alarm's next occurrence still needs scheduling.
        if (active) {
            startInForeground(current ?: buildNotification(alarmId, "Wake up", test))
            if (!test) scope.launch(Dispatchers.IO) { (application as RevloApp).graph.alarmRepository.onAlarmFired(alarmId) }
            return START_NOT_STICKY
        }
        active = true

        // Must be in the foreground within seconds of starting — post a basic
        // notification immediately, then enrich it once the alarm is loaded.
        startInForeground(buildNotification(alarmId, title = "Wake up", test = test))
        acquireWakeLock()

        scope.launch {
            val graph = (application as RevloApp).graph
            val alarm: Alarm? = if (test) null else withContext(Dispatchers.IO) { graph.alarmRepository.get(alarmId) }
            if (!test && alarm == null) {
                // Alarm was deleted after it was scheduled — nothing to ring.
                Log.w(TAG, "alarm $alarmId no longer exists")
                stopSelf()
                return@launch
            }

            if (!test) {
                _ringing.value = alarmId
                // Remember the unfinished mission so the app always opens it until done.
                withContext(Dispatchers.IO) { graph.settings.setActiveAlarm(alarmId) }
            }
            val title = if (test) "⏰ Revlo test alarm" else alarm!!.label.ifBlank { "Wake up" }
            val full = buildNotification(alarmId, title, test)
            current = full
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, full)

            startSound(alarm?.sound ?: AlarmSound.DEFAULT, lockVolume = !test)
            if (test || alarm!!.vibrate) startVibration()

            // Backup path: with "Display over other apps", open the mission directly.
            // The full-screen notification alone fails when notifications are off,
            // and some OEMs (Vivo, Xiaomi) block it unless pop-ups are allowed.
            if (!test && Settings.canDrawOverlays(this@AlarmRingService)) {
                try {
                    startActivity(
                        Intent(this@AlarmRingService, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            .putExtra(MainActivity.EXTRA_ALARM_ID, alarmId),
                    )
                    Log.i(TAG, "opened mission directly (overlay permission)")
                } catch (e: Exception) {
                    Log.w(TAG, "direct launch failed; relying on full-screen notification", e)
                }
            }

            if (test) {
                // Never ring forever — the test stops on its own after 60s.
                handler.postDelayed({ stopSelf() }, 60_000)
            } else {
                // Register the next occurrence (repeating) or switch off (one-time).
                withContext(Dispatchers.IO) { graph.alarmRepository.onAlarmFired(alarmId) }
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun buildNotification(alarmId: String, title: String, test: Boolean): Notification {
        // Opens the app (over the lock screen) and routes straight to the mission.
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!test) putExtra(MainActivity.EXTRA_ALARM_ID, alarmId)
        }
        val openPi = PendingIntent.getActivity(
            this, alarmId.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(
                if (test) "If you can hear this, your alarms work! Tap to stop."
                else "Complete your mission to turn off the alarm.",
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(!test)
            .setAutoCancel(test)
            .setColor(0xFF0A0A0B.toInt())

        if (test) {
            // Tapping the test alarm just stops it.
            val stopPi = PendingIntent.getService(
                this, 1, Intent(this, AlarmRingService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.setContentIntent(stopPi).setDeleteIntent(stopPi).setFullScreenIntent(openPi, true)
        } else {
            builder.setContentIntent(openPi).setFullScreenIntent(openPi, true)
        }
        return builder.build()
    }

    private fun startSound(sound: AlarmSound, lockVolume: Boolean) {
        val audio = getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        previousAlarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0) }

        // Try the bundled tone first; if this phone refuses it, fall back to the
        // system's own alarm tone so the alarm is never silent.
        val sources = listOfNotNull(
            Uri.parse("android.resource://$packageName/${sound.res}"),
            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM),
            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
        )
        for (uri in sources) {
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    setDataSource(this@AlarmRingService, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                AlarmLog.add(this@AlarmRingService, "RINGING (sound started, volume $max/$max)")
                break
            } catch (e: Exception) {
                AlarmLog.add(this@AlarmRingService, "sound FAILED for $uri: ${e.message}")
                player?.release()
                player = null
            }
        }

        // Pin the alarm volume at max: any attempt to turn it down is undone.
        if (lockVolume) {
            volumeObserver = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    if (audio.getStreamVolume(AudioManager.STREAM_ALARM) < max) {
                        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0) }
                    }
                }
            }.also { contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, it) }
        }
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = v
        val pattern = longArrayOf(0, 500, 400, 500, 400, 500, 1200)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(pattern, 0), attrs)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "revlo:ring").apply {
            setReferenceCounted(false)
            acquire(30 * 60_000L)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { player?.stop() }
        player?.release()
        player = null
        vibrator?.cancel()
        volumeObserver?.let { contentResolver.unregisterContentObserver(it) }
        volumeObserver = null
        previousAlarmVolume?.let { prev ->
            runCatching { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, prev, 0) }
        }
        wakeLock?.let { if (it.isHeld) it.release() }
        _ringing.value = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RevloRing"
        const val CHANNEL_ID = "alarm_ring"
        private const val NOTIFICATION_ID = 4242
        private const val ACTION_STOP = "com.revlo.app.STOP_RING"

        private val _ringing = MutableStateFlow<String?>(null)
        /** The alarm currently ringing (null when silent). The app routes to its mission. */
        val ringing: StateFlow<String?> = _ringing.asStateFlow()

        fun start(context: Context, alarmId: String, test: Boolean) {
            val intent = Intent(context, AlarmRingService::class.java)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                .putExtra(AlarmScheduler.EXTRA_TEST, test)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Silences the alarm — called only when the mission is complete. */
        fun stop(context: Context) {
            context.stopService(Intent(context, AlarmRingService::class.java))
        }

        /** The service plays the sound itself, so the channel is silent but urgent. */
        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(CHANNEL_ID, "Alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Ringing alarms"
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }
}
