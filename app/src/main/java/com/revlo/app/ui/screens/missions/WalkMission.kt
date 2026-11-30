package com.revlo.app.ui.screens.missions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.revlo.app.data.Alarm
import com.revlo.app.data.Mission
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.ButtonVariant
import com.revlo.app.ui.components.LockBar
import com.revlo.app.ui.components.MissionHeader
import com.revlo.app.ui.components.NoticeCard
import com.revlo.app.ui.components.ProgressRing
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.components.StatTile
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Stride ≈ 0.415 × height; no profile in an alarm app, so assume 175 cm / 75 kg. */
private const val STRIDE_M = 1.75 * 0.415

/** Walk: take N steps (step-detector sensor) to dismiss. */
@Composable
fun WalkMission(alarmId: String?, goalArg: Int, onDone: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val isDismissal = alarmId != null
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) { alarmId?.let { alarm = graph.alarmRepository.get(it) } }
    DismissalGuard(isDismissal)

    // Standalone practice uses a default target; an alarm supplies its own.
    val target = if (isDismissal) maxOf(goalArg, 1) else 8000
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val detector = remember { sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) }
    val counter = remember { sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) }
    val available = detector != null || counter != null

    fun hasPermission() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(hasPermission()) }
    var running by remember { mutableStateOf(false) }
    var steps by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    val startedAt = remember { System.currentTimeMillis() }

    val distanceKm = steps * STRIDE_M / 1000.0
    // ~0.5 kcal per kg per km walked.
    val calories = distanceKm * 75 * 0.5

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        // Still start the timer — the walk is real even if steps can't count.
        running = true
    }

    // Timer
    LaunchedEffect(running) { while (running) { delay(1000); seconds++ } }

    // Step sensor: detector gives one event per step; counter gives a running total.
    DisposableEffect(running, granted) {
        if (!running || !granted || !available) return@DisposableEffect onDispose {}
        var counterBase = -1f
        val stepsAtStart = steps
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (e.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
                    steps += 1
                } else if (detector == null) {
                    if (counterBase < 0) counterBase = e.values[0]
                    steps = stepsAtStart + (e.values[0] - counterBase).toInt()
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val sensor = detector ?: counter
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_FASTEST)
        onDispose { sensorManager.unregisterListener(listener) }
    }

    // Step goal reached → release the alarm.
    LaunchedEffect(steps) {
        if (!isDismissal || done || steps < target) return@LaunchedEffect
        done = true
        running = false
        silenceAlarm(context)
        val elapsed = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
        graph.history.addWalk(steps, (distanceKm * 100).roundToInt() / 100.0, elapsed, calories.roundToInt())
        graph.alarmRepository.recordDismissal(alarmId!!, Mission.WALK, steps, elapsed)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    if (done) {
        SuccessScreen("Alarm turned off!", "Great job on those $steps steps. You're up.", onDone)
        return
    }

    fun toggle() {
        if (running) { running = false; return }
        if (!hasPermission()) {
            permissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            return
        }
        granted = true
        running = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun finish() {
        running = false
        if (steps > 0 || seconds > 30) {
            scope.launch {
                graph.history.addWalk(steps, (distanceKm * 100).roundToInt() / 100.0, seconds, calories.roundToInt())
                onDone()
            }
        } else onDone()
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
        if (isDismissal) {
            LockBar("${maxOf(target - steps, 0)} more steps to turn off ${alarm?.label?.ifBlank { null } ?: "the alarm"}")
        } else {
            MissionHeader("WALK", "Target %,d steps".format(target))
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.xl, Alignment.CenterVertically),
        ) {
            ProgressRing(steps / target.toFloat(), 230.dp, 16.dp) {
                Text("%,d".format(steps), style = Type.hero.copy(fontSize = 56.sp, lineHeight = 60.sp, fontFamily = Type.numeric))
                Text("steps", style = Type.label.copy(color = Palette.textMuted))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                StatTile(Icons.Rounded.Navigation, "Distance", "%.2f".format(distanceKm), Modifier.weight(1f), unit = "km")
                StatTile(Icons.Rounded.Timer, "Time", "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", Modifier.weight(1f))
                StatTile(Icons.Rounded.LocalFireDepartment, "Burned", "${calories.roundToInt()}", Modifier.weight(1f), unit = "kcal")
            }
            when {
                !available -> NoticeCard(Icons.Rounded.Info, "No step sensor on this device. The timer still runs, so you can log the walk manually.")
                running && !granted -> NoticeCard(Icons.Rounded.ErrorOutline, "Physical-activity permission denied — steps will not count. Enable it in system settings to track this walk.")
                else -> Text(
                    "Keep the phone in your pocket or hand while you walk.",
                    style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textFaint),
                    textAlign = TextAlign.Center,
                )
            }
        }

        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            RevloButton(
                if (running) "Pause" else if (steps > 0 || seconds > 0) "Resume" else "Start walk",
                ::toggle,
                icon = if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            )
            if (!isDismissal) {
                RevloButton("Finish walk", ::finish, variant = ButtonVariant.Secondary, enabled = steps > 0 || seconds > 0)
            }
        }
    }
}

