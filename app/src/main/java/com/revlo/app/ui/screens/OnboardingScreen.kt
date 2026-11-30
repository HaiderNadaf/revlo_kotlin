package com.revlo.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.ReliabilityCard
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface Step {
    data object Welcome : Step
    data class Question(val title: String, val options: List<String>) : Step
    data class Insight(val emoji: String, val title: String, val body: String) : Step
    data object Setup : Step
    data object Reliability : Step
}

private val STEPS = listOf(
    Step.Welcome,
    Step.Question("Do you consider yourself a morning person?", listOf("Yes", "No")),
    Step.Question("How many alarms do you usually set?", listOf("Just one", "2 or 3", "4 or more")),
    Step.Question("Do you turn off your alarm and go back to sleep?", listOf("Yes, it happens often", "Sometimes", "No, never")),
    Step.Insight(
        "🧠", "It's not a discipline problem",
        "You aren't lazy — you're fighting biology. When the alarm rings, your brain's self-control is still offline. That sleep inertia makes snoozing feel like the only option.",
    ),
    Step.Question("What is your biggest obstacle to getting up?", listOf("I scroll on my phone", "I hit snooze", "I sleep through alarms", "None of the above")),
    Step.Insight(
        "💪", "Wake the body to wake the mind",
        "Physical movement spikes cortisol — the wake-up hormone — and clears sleep inertia instantly. By the time the push-ups are done, you are fully awake.",
    ),
    Step.Setup,
    Step.Reliability,
)

/**
 * Intro quiz shown once to new users. Answers are for engagement only — not
 * stored. Finishing marks onboarding seen for this user; the gate then opens the app.
 */
@Composable
fun OnboardingScreen() {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var index by remember { mutableIntStateOf(0) }
    val answers = remember { mutableStateMapOf<Int, String>() }
    val step = STEPS[index]
    val progress by animateFloatAsState(index / (STEPS.size - 1f), label = "progress")

    fun finish() {
        scope.launch { graph.auth.state.value.userId?.let { graph.settings.setOnboardingSeen(it) } }
    }
    fun next() {
        if (index >= STEPS.lastIndex) { finish(); return }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        index++
    }
    BackHandler(enabled = index > 0) { index-- }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
        when (step) {
            Step.Welcome -> {
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(Spacing.xl),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("Welcome!", style = Type.hero)
                    Spacer(Modifier.height(Spacing.md))
                    Text("Let's start by understanding your wake-up habits and routines.", style = Type.body.copy(fontSize = 17.sp, color = Palette.textMuted))
                    Spacer(Modifier.height(Spacing.xl))
                    Text("🏅", fontSize = 56.sp)
                }
                Footer { RevloButton("Get started", ::next) }
            }
            Step.Setup -> SetupStep(onDone = ::next)
            Step.Reliability -> {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text("⏰", fontSize = 44.sp)
                    Text("Make sure your alarm rings", style = Type.title)
                    Text(
                        "Turn these on so Revlo can wake you even when the app is closed. You can also do this later in Settings.",
                        style = Type.body.copy(color = Palette.textMuted),
                    )
                    ReliabilityCard(hideTest = true)
                }
                Footer { RevloButton("Continue", ::finish) }
            }
            is Step.Question, is Step.Insight -> {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Palette.text, modifier = Modifier.clickable { if (index > 0) index-- })
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                        color = Palette.ink,
                        trackColor = Palette.track,
                        drawStopIndicator = {},
                    )
                }
                AnimatedContent(
                    targetState = index,
                    transitionSpec = { (slideInHorizontally { it / 4 } + fadeIn()) togetherWith fadeOut() },
                    modifier = Modifier.weight(1f),
                    label = "step",
                ) { i ->
                    val s = STEPS[i]
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xl),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        if (s is Step.Question) {
                            Text(s.title, style = Type.title)
                            Spacer(Modifier.height(Spacing.md))
                            s.options.forEachIndexed { n, option ->
                                OptionRow(n + 1, option, answers[i] == option) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    answers[i] = option
                                }
                            }
                        } else if (s is Step.Insight) {
                            Spacer(Modifier.height(Spacing.xl))
                            Text(s.emoji, fontSize = 56.sp)
                            Text(s.title, style = Type.title)
                            Text(s.body, style = Type.body.copy(fontSize = 17.sp, lineHeight = 26.sp, color = Palette.textMuted))
                        }
                    }
                }
                Footer {
                    RevloButton("Continue", ::next, enabled = step !is Step.Question || answers[index] != null)
                }
            }
        }
    }
}

@Composable
private fun Footer(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.lg)) { content() }
}

@Composable
private fun OptionRow(number: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(if (selected) Palette.accentSoft else Palette.surface)
            .border(1.5.dp, if (selected) Palette.ink else Palette.border, RoundedCornerShape(Radius.md))
            .clickable(onClick = onClick)
            .padding(Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (selected) Palette.ink else Palette.bg),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = Palette.onAccent, modifier = Modifier.size(15.dp))
            else Text("$number", style = Type.label.copy(color = Palette.textMuted))
        }
        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** "Building your wake-up protocol" — short progress that flows into the reliability step. */
@Composable
private fun SetupStep(onDone: () -> Unit) {
    var progress by remember { mutableStateOf(0f) }
    val animated by animateFloatAsState(progress, label = "setup")
    LaunchedEffect(Unit) {
        for (i in 1..20) { delay(110); progress = i / 20f }
        delay(300)
        onDone()
    }
    Column(
        Modifier.fillMaxSize().padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
    ) {
        Text("${(animated * 100).toInt()}%", style = Type.hero.copy(fontSize = 56.sp, fontFamily = Type.numeric))
        Text("Building your wake-up protocol…", style = Type.heading, textAlign = TextAlign.Center)
        LinearProgressIndicator(
            progress = { animated },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            color = Palette.ink,
            trackColor = Palette.track,
            drawStopIndicator = {},
        )
        Text("Movement-based missions · AI verification · Alarm that won't quit", style = Type.label.copy(color = Palette.textMuted), textAlign = TextAlign.Center)
    }
}
