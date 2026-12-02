package com.revlo.app.ui.screens.missions

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.revlo.app.data.aiErrorMessage
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Recording window per round. */
private const val RECORD_SECONDS = 15
/** Dense sampling (~0.8s) so several frames land inside each rep's down-and-up. */
private const val FRAME_INTERVAL_MS = 800L
private val FRAME_COUNT = ((RECORD_SECONDS * 1000) / FRAME_INTERVAL_MS).toInt() + 1

private enum class Stage { INTRO, RECORDING, ANALYZING, RESULT }

/** Frame pairs that must show real change before a round is even sent to the AI. */
private const val MIN_MOVING_PAIRS = 3
/** Mean per-pixel brightness change (0-255) that counts as movement, above camera noise. */
private const val MOTION_THRESHOLD = 10

/** A tiny 24×24 brightness grid of a frame, for cheap on-phone motion checks. */
private fun lumaSignature(bitmap: android.graphics.Bitmap): IntArray {
    val small = android.graphics.Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    val px = IntArray(24 * 24)
    small.getPixels(px, 0, 24, 0, 0, 24, 24)
    return IntArray(px.size) { i ->
        val c = px[i]
        (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
    }
}

/** How many consecutive frame pairs changed noticeably (a still scene scores ~0). */
private fun movingPairs(signatures: List<IntArray>): Int =
    signatures.zipWithNext().count { (a, b) ->
        a.indices.sumOf { kotlin.math.abs(a[it] - b[it]) } / a.size >= MOTION_THRESHOLD
    }

/**
 * Push-ups, verified by AI: record 15s from the front camera, send the frame
 * sequence to OpenAI (via the Supabase proxy), add the counted reps, repeat
 * until the goal. Needs internet; offline, the alarm keeps ringing.
 */
@Composable
fun PushupMission(alarmId: String?, goalArg: Int, onDone: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val isDismissal = alarmId != null
    val goal = if (goalArg > 0) goalArg else 10
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) { alarmId?.let { alarm = graph.alarmRepository.get(it) } }

    DismissalGuard(isDismissal)
    val online by graph.network.online.collectAsState(initial = true)

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    val imageCapture = remember { newImageCapture() }

    var stage by remember { mutableStateOf(Stage.INTRO) }
    var remaining by remember { mutableIntStateOf(RECORD_SECONDS) }
    var total by remember { mutableIntStateOf(0) }
    var lastGained by remember { mutableStateOf<Int?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val startedAt = remember { System.currentTimeMillis() }
    var settled by remember { mutableStateOf(false) }

    val done = total >= goal

    fun runRound() {
        scope.launch {
            error = null; feedback = null; lastGained = null
            remaining = RECORD_SECONDS
            stage = Stage.RECORDING
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)

            val frames = mutableListOf<String>()
            val signatures = mutableListOf<IntArray>()
            for (i in 0 until FRAME_COUNT) {
                delay(FRAME_INTERVAL_MS)
                remaining = maxOf(RECORD_SECONDS - (((i + 1) * FRAME_INTERVAL_MS) / 1000).toInt(), 0)
                imageCapture.captureShot()?.let {
                    frames += it.base64
                    signatures += lumaSignature(it.bitmap)
                }
            }
            val moving = movingPairs(signatures)
            Log.i("RevloPushup", "captured ${frames.size}/$FRAME_COUNT frames, moving pairs=$moving")

            // Anti-cheat, on the phone: if the picture barely changes, nobody is doing
            // push-ups — score 0 without asking the AI (which can't then invent reps).
            if (frames.size < FRAME_COUNT / 2 || moving < MIN_MOVING_PAIRS) {
                error = if (frames.size < FRAME_COUNT / 2) "The camera didn't capture enough. Try again."
                else "No movement seen. Put the phone to your SIDE so it sees you go down and up."
                lastGained = 0
                stage = Stage.RESULT
                return@launch
            }
            stage = Stage.ANALYZING

            val result = graph.ai.analysePushupFrames(frames)
            val value = result.value
            when {
                value == null -> {
                    // The analysis never ran or failed — not about the user's form.
                    error = aiErrorMessage(result.error)
                }
                !value.valid || !value.personVisible -> {
                    feedback = value.feedback.ifBlank { null }
                    error = "We could not see you. Put the phone to your SIDE so your whole body is in frame."
                    lastGained = 0
                }
                else -> {
                    feedback = value.feedback.ifBlank { null }
                    lastGained = value.reps
                    if (value.reps > 0) total += value.reps
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
            stage = Stage.RESULT
        }
    }

    // Goal reached → stop the alarm and log it (once).
    LaunchedEffect(stage, done) {
        if (stage != Stage.RESULT || !done || settled) return@LaunchedEffect
        settled = true
        silenceAlarm(context)
        val elapsed = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
        graph.history.addPushup(total, elapsed, null)
        alarmId?.let { graph.alarmRepository.recordDismissal(it, Mission.PUSHUP, total, elapsed) }
    }

    when {
        stage == Stage.ANALYZING -> { Analyzing(); return }
        stage == Stage.RESULT && done -> {
            SuccessScreen(if (isDismissal) "Alarm Turned Off!" else "Set complete", "Great job on those $total push-ups!", onDone)
            return
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(Spacing.lg).clip(RoundedCornerShape(Radius.xl)).background(Palette.panel),
        ) {
            if (hasCamera) CameraPreview(front = true, imageCapture = imageCapture, modifier = Modifier.fillMaxSize())

            if (stage == Stage.RECORDING) {
                RecordingOverlay(remaining)
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0x9E000000), Color(0x66000000), Color(0xB8000000))),
                    ),
                )
                Column(
                    Modifier.fillMaxSize().padding(Spacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
                ) {
                    Text("🧎", fontSize = 46.sp)
                    Text("Push-ups", style = Type.title.copy(color = Color.White))
                    Text(
                        "Put the phone on the floor to your SIDE, propped up, so it sees your whole body rise and fall.",
                        style = Type.body.copy(color = Color.White.copy(alpha = 0.8f)),
                        textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 290.dp),
                    )
                    Text("Record for ${RECORD_SECONDS}s", style = Type.label.copy(fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.45f)))

                    if (!online) {
                        Row(
                            Modifier.padding(top = Spacing.md).widthIn(max = 300.dp).clip(RoundedCornerShape(Radius.md))
                                .background(Palette.danger.copy(alpha = 0.16f)).padding(Spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.CloudOff, null, tint = Color(0xFFFF8A8A), modifier = Modifier.size(14.dp))
                            Text(
                                "Turn on your Wi-Fi or internet to analyse your push-ups. The alarm keeps ringing until you do.",
                                style = Type.label.copy(fontWeight = FontWeight.Bold, color = Color(0xFFFF8A8A)),
                            )
                        }
                    }

                    if (stage == Stage.RESULT) {
                        Spacer(Modifier.height(Spacing.lg))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("$total", style = Type.hero.copy(fontSize = 52.sp, lineHeight = 56.sp, color = Color.White, fontFamily = Type.numeric))
                            Text(" / $goal", style = Type.heading.copy(color = Color.White.copy(alpha = 0.5f)), modifier = Modifier.padding(bottom = 8.dp))
                        }
                        Text(
                            error ?: if ((lastGained ?: 0) > 0) "+$lastGained counted. ${goal - total} to go — record again."
                            else "No reps counted. Put the phone to your SIDE so it sees you rise and fall.",
                            style = Type.label.copy(fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.8f)),
                            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 280.dp),
                        )
                        if (feedback != null && error == null) {
                            Text("Coach: $feedback", style = Type.label.copy(color = Color.White.copy(alpha = 0.6f)), textAlign = TextAlign.Center)
                        }
                    } else {
                        Text("🔔", fontSize = 26.sp, modifier = Modifier.padding(top = Spacing.lg))
                        Text(
                            "$goal push-ups to turn off ${alarm?.label?.ifBlank { null } ?: "the alarm"}",
                            style = Type.label.copy(color = Color.White.copy(alpha = 0.75f)), textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Box(Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl)) {
            when {
                !hasCamera -> RevloButton("Allow camera", { cameraLauncher.launch(Manifest.permission.CAMERA) })
                !online -> RevloButton("Waiting for internet…", {}, enabled = false, icon = Icons.Rounded.CloudOff)
                else -> RevloButton(
                    if (stage == Stage.RESULT) "Record again" else "Start",
                    ::runRound,
                    enabled = stage != Stage.RECORDING,
                    icon = if (stage == Stage.RESULT) null else Icons.Rounded.PlayArrow,
                )
            }
        }
    }
}

@Composable
private fun RecordingOverlay(remaining: Int) {
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot")
    Column(Modifier.fillMaxSize().padding(Spacing.lg), verticalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier.clip(CircleShape).background(Color(0x99000000)).padding(horizontal = Spacing.md, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Box(Modifier.size(9.dp).alpha(pulse).clip(CircleShape).background(Color(0xFFFF5C5C)))
            Text("RECORDING", style = Type.caption.copy(color = Color.White))
        }
        Column(Modifier.fillMaxWidth().padding(bottom = Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$remaining", style = Type.hero.copy(fontSize = 78.sp, lineHeight = 82.sp, color = Color.White, fontFamily = Type.numeric))
            Text("Keep going", style = Type.label.copy(color = Color.White.copy(alpha = 0.72f)))
        }
    }
}

@Composable
private fun Analyzing() {
    val t = rememberInfiniteTransition(label = "dots")
    Column(
        Modifier.fillMaxSize().background(Palette.bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(bottom = Spacing.xl)) {
            repeat(4) { i ->
                val a by t.animateFloat(
                    0.2f, 1f,
                    infiniteRepeatable(tween(520, delayMillis = i * 150), RepeatMode.Reverse),
                    label = "dot$i",
                )
                Box(Modifier.size(7.dp).alpha(a).clip(CircleShape).background(Palette.ink))
            }
        }
        Text("Analyzing Push-ups", style = Type.title.copy(fontSize = 24.sp))
        Text("Hang tight…", style = Type.body.copy(color = Palette.textMuted))
    }
}
