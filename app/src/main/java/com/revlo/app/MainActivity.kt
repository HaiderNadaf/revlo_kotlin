package com.revlo.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.revlo.app.alarm.AlarmRingService
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.nav.RevloNavHost
import com.revlo.app.ui.theme.RevloTheme

class MainActivity : ComponentActivity() {

    private val graph get() = (application as RevloApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleAlarmIntent(intent)
        setContent {
            CompositionLocalProvider(LocalGraph provides graph) {
                RevloTheme { RevloNavHost() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAlarmIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Opened from the launcher while an alarm is still ringing → go to its mission.
        AlarmRingService.ringing.value?.let { id ->
            showOverLockScreen(true)
            graph.pendingAlarm.value = id
        }
    }

    private fun handleAlarmIntent(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_ALARM_ID) ?: return
        showOverLockScreen(true)
        graph.pendingAlarm.value = id
        intent.removeExtra(EXTRA_ALARM_ID)
    }

    /** Lets the mission draw over the keyguard and wake the screen (alarm launches only). */
    fun showOverLockScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(on)
            setTurnScreenOn(on)
        } else {
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (on) window.addFlags(flags) else window.clearFlags(flags)
        }
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarmId"
    }
}
