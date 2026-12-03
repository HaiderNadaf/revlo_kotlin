package com.revlo.app.ui.screens.missions

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.data.Alarm
import com.revlo.app.data.Difficulty
import com.revlo.app.data.Mission
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.LockBar
import com.revlo.app.ui.components.MissionHeader
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.launch
import kotlin.random.Random

/** One arithmetic problem and its answer. */
data class Sum(val text: String, val answer: Int)

/**
 * Problems hard enough to need a working brain, easy enough to do half-asleep.
 *   Easy   — two-digit addition / subtraction         (34 + 58)
 *   Medium — two-digit × one-digit, then add           (27 × 6 + 13)
 *   Hard   — two-digit × two-digit, then subtract      (47 × 23 − 186)
 */
fun makeSum(difficulty: Difficulty, rng: Random = Random.Default): Sum = when (difficulty) {
    Difficulty.EASY -> {
        val a = rng.nextInt(12, 90); val b = rng.nextInt(12, 90)
        if (rng.nextBoolean()) Sum("$a + $b", a + b)
        else { val (x, y) = if (a >= b) a to b else b to a; Sum("$x − $y", x - y) }
    }
    Difficulty.MEDIUM -> {
        val a = rng.nextInt(12, 60); val b = rng.nextInt(3, 10); val c = rng.nextInt(11, 99)
        Sum("$a × $b + $c", a * b + c)
    }
    Difficulty.HARD -> {
        val a = rng.nextInt(13, 60); val b = rng.nextInt(12, 40); val c = rng.nextInt(101, 400)
        Sum("$a × $b − $c", a * b - c)
    }
}

/**
 * Math: solve [goalArg] problems in a row to turn the alarm off. A wrong answer
 * replaces the problem with a new one (no guessing the same sum). Works offline,
 * no camera — also the fallback when an AI mission has no internet.
 */
@Composable
fun MathMission(alarmId: String?, goalArg: Int, difficultyArg: Difficulty?, onDone: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isDismissal = alarmId != null
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) { alarmId?.let { alarm = graph.alarmRepository.get(it) } }
    DismissalGuard(isDismissal)

    // A fallback launch passes its own difficulty; otherwise use the alarm's.
    val difficulty = difficultyArg ?: alarm?.difficulty ?: Difficulty.MEDIUM
    val goal = if (goalArg > 0) goalArg else difficulty.sums

    var solved by remember { mutableIntStateOf(0) }
    var sum by remember(difficulty) { mutableStateOf(makeSum(difficulty)) }
    var input by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val startedAt = remember { System.currentTimeMillis() }
    var done by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun submit() {
        val value = input.trim().toIntOrNull() ?: return
        if (value == sum.answer) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            solved++
            wrong = false
            input = ""
            if (solved >= goal) {
                done = true
                silenceAlarm(context)
                val elapsed = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                alarmId?.let { id -> scope.launch { graph.alarmRepository.recordDismissal(id, Mission.MATH, solved, elapsed) } }
            } else {
                sum = makeSum(difficulty)
            }
        } else {
            // Wrong: shake, and a fresh problem so the answer can't be guessed by trying.
            wrong = true
            input = ""
            sum = makeSum(difficulty)
            scope.launch {
                for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, tween(45))
            }
        }
    }

    if (done) {
        SuccessScreen(if (isDismissal) "Alarm Turned Off!" else "All solved", "Your brain is awake. Nice work on those $solved sums!", onDone)
        return
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding().imePadding()) {
        if (isDismissal) LockBar("Solve $goal sums to turn off ${alarm?.label?.ifBlank { null } ?: "the alarm"}")
        else MissionHeader("MATH", "${difficulty.label} · $goal sums")

        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
        ) {
            Text("${solved + 1} of $goal", style = Type.caption)
            LinearProgressIndicator(
                progress = { solved / goal.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = Palette.ink,
                trackColor = Palette.track,
                drawStopIndicator = {},
            )
            Text(
                "${sum.text} =",
                style = Type.hero.copy(fontSize = 44.sp, lineHeight = 50.sp, fontFamily = Type.numeric),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Spacing.xl).offset(x = shake.value.dp),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clip(RoundedCornerShape(Radius.lg))
                    .background(Palette.surface)
                    .border(2.dp, if (wrong) Palette.danger else Palette.ink, RoundedCornerShape(Radius.lg)),
                contentAlignment = Alignment.Center,
            ) {
                if (input.isEmpty()) Text("?", style = Type.hero.copy(fontSize = 36.sp, color = Palette.textFaint))
                BasicTextField(
                    value = input,
                    onValueChange = { v -> input = v.filter { it.isDigit() || it == '-' }.take(6); wrong = false },
                    singleLine = true,
                    textStyle = Type.hero.copy(fontSize = 36.sp, fontFamily = Type.numeric, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(Palette.ink),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Text(
                if (wrong) "Not quite — here's a new one." else " ",
                style = Type.label.copy(color = Palette.danger),
            )
        }

        Box(Modifier.padding(Spacing.lg)) {
            RevloButton("Check", ::submit, enabled = input.isNotBlank())
        }
    }
}
