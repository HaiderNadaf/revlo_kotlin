package com.revlo.app.ui.screens.missions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type

/**
 * Push-ups, counted live on the phone. The big number starts at the goal and
 * drops by one for every real push-up (5 → 4 → 3 …); at 0 the alarm turns off.
 * No recording window, no internet, no AI call — see [PushupCounter].
 */
@Composable
fun PushupMission(alarmId: String?, goalArg: Int, onDone: () -> Unit) = RepMission(Mission.PUSHUP, alarmId, goalArg, onDone)

/** Squats: same live countdown as push-ups, counting knee bends while standing. */
@Composable
fun SquatMission(alarmId: String?, goalArg: Int, onDone: () -> Unit) = RepMission(Mission.SQUAT, alarmId, goalArg, onDone)

@Composable
private fun RepMission(kind: Mission, alarmId: String?, goalArg: Int, onDone: () -> Unit) {
    val squats = kind == Mission.SQUAT
    val noun = if (squats) "squat" else "push-up"
    val graph = LocalGraph.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val isDismissal = alarmId != null
    val goal = if (goalArg > 0) goalArg else 10
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) { alarmId?.let { alarm = graph.alarmRepository.get(it) } }

    DismissalGuard(isDismissal)

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }

    val counter: PoseRepCounter = remember { if (squats) SquatCounter() else PushupCounter() }
    var reps by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(PushupCounter.Status.NO_BODY) }
    val startedAt = remember { System.currentTimeMillis() }
    var settled by remember { mutableStateOf(false) }

    // Which way is "down" for the camera image, from the accelerometer — lets the
    // plank check work whether the phone is propped upright or on its side.
    val gravity = remember { FloatArray(2).also { it[1] = 9.8f } }
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { gravity[0] = e.values[0]; gravity[1] = e.values[1] }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sm.unregisterListener(listener) }
    }

    val remaining = (goal - reps).coerceAtLeast(0)
    val done = reps >= goal

    // A small "pop" on the number each time a rep is counted.
    val pop = remember { Animatable(1f) }
    LaunchedEffect(reps) {
        if (reps > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            pop.snapTo(1.25f)
            pop.animateTo(1f, tween(260))
        }
    }

    // Goal reached → stop the alarm and log it (once).
    LaunchedEffect(done) {
        if (!done || settled) return@LaunchedEffect
        settled = true
        silenceAlarm(context)
        val elapsed = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
        if (!squats) graph.history.addPushup(reps, elapsed, null)
        alarmId?.let { graph.alarmRepository.recordDismissal(it, kind, reps, elapsed) }
    }

    if (done) {
        SuccessScreen(if (isDismissal) "Alarm Turned Off!" else "Set complete", "Great job on those $reps ${noun}s!", onDone)
        return
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(Spacing.lg).clip(RoundedCornerShape(Radius.xl)).background(Palette.panel),
        ) {
            if (hasCamera) {
                PoseCameraPreview(Modifier.fillMaxSize()) { pose ->
                    if (!settled) {
                        val r = counter.update(pose, gravity[0], gravity[1])
                        status = r.status
                        reps = r.reps
                    }
                }
            }
            // Darken top and bottom so the text stays readable over the camera.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xB3000000), Color(0x33000000), Color(0x33000000), Color(0xB3000000))),
                ),
            )

            Column(Modifier.fillMaxSize().padding(Spacing.lg), verticalArrangement = Arrangement.SpaceBetween) {
                // Top: what the camera currently sees.
                StatusChip(status, hasCamera)

                // Centre: push-ups left.
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "$remaining",
                        style = Type.hero.copy(fontSize = 120.sp, lineHeight = 124.sp, color = Color.White, fontFamily = Type.numeric),
                        modifier = Modifier.scale(pop.value),
                    )
                    Text(
                        if (remaining == 1) "$noun to go" else "${noun}s to go",
                        style = Type.heading.copy(color = Color.White.copy(alpha = 0.85f)),
                    )
                }

                // Bottom: what to do next.
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        when {
                            !hasCamera -> "Allow the camera to start."
                            status == PushupCounter.Status.NO_BODY -> if (squats) "Prop the phone up about 2 metres away so it sees you from head to feet."
                                else "Prop the phone on the floor to your SIDE so it sees your whole body."
                            status == PushupCounter.Status.NOT_PLANK -> if (squats) "Stand up straight, facing or side-on to the phone."
                                else "Get into push-up position, side-on to the phone."
                            status == PushupCounter.Status.DOWN -> if (squats) "Stand up!" else "Push up!"
                            else -> if (squats) "Squat down" else "Go down"
                        },
                        style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 300.dp),
                    )
                    Text(
                        "$reps of $goal done · turns off ${alarm?.label?.ifBlank { null } ?: "the alarm"}",
                        style = Type.label.copy(fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.6f)),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (!hasCamera) {
            Box(Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl)) {
                RevloButton("Allow camera", { cameraLauncher.launch(Manifest.permission.CAMERA) })
            }
        }
    }
}

/** Small pill showing whether the camera can see a body in push-up position. */
@Composable
private fun StatusChip(status: PushupCounter.Status, hasCamera: Boolean) {
    val (dot, label) = when {
        !hasCamera -> Color(0xFFFF5C5C) to "CAMERA OFF"
        status == PushupCounter.Status.NO_BODY -> Color(0xFFFF5C5C) to "CAN'T SEE YOU"
        status == PushupCounter.Status.NOT_PLANK -> Palette.amber to "NOT IN POSITION"
        else -> Color(0xFF4ADE80) to "COUNTING"
    }
    Row(
        Modifier.clip(CircleShape).background(Color(0x99000000)).padding(horizontal = Spacing.md, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
        Text(label, style = Type.caption.copy(color = Color.White))
    }
}
