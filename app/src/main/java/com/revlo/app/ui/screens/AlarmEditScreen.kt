package com.revlo.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.revlo.app.alarm.Reliability
import com.revlo.app.data.AlarmDraft
import com.revlo.app.data.WEEKDAYS
import com.revlo.app.data.goalLabel
import com.revlo.app.data.toDraft
import com.revlo.app.data.todayIndex
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.Eyebrow
import com.revlo.app.ui.components.MissionSheet
import com.revlo.app.ui.components.ReliabilityCard
import com.revlo.app.ui.components.allReliabilityMet
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.components.Segmented
import com.revlo.app.ui.components.SoundSheet
import com.revlo.app.ui.components.WheelTimePicker
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.launch

/** Dialogs that can appear around saving. */
private enum class SaveDialog { NONE, PICK_DAY, NOTIF_OFF, MAY_NOT_RING, AUTOSTART, DELETE }

@Composable
fun AlarmEditScreen(alarmId: String?, onClose: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val alarms by graph.alarmRepository.alarms.collectAsState()
    val autostartConfirmed by graph.settings.autostartConfirmed.collectAsState(initial = true)

    // Load the alarm being edited (null = new alarm).
    var loaded by remember { mutableStateOf(alarmId == null) }
    var isExisting by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(AlarmDraft(label = "", days = setOf(todayIndex()))) }
    var scheduled by remember { mutableStateOf(true) }
    // Until the user opens the picker the row reads "Add Mission".
    var missionSet by remember { mutableStateOf(false) }

    LaunchedEffect(alarmId) {
        if (alarmId == null) return@LaunchedEffect
        graph.alarmRepository.get(alarmId)?.let {
            draft = it.toDraft()
            scheduled = it.days.isNotEmpty()
            missionSet = true
            isExisting = true
        }
        loaded = true
    }

    var showMissions by remember { mutableStateOf(false) }
    var showSounds by remember { mutableStateOf(false) }
    var showGate by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(SaveDialog.NONE) }
    var exactBlocked by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    /** After a save: warn if the alarm can't ring exactly, nudge OEM autostart, else close. */
    fun afterSave(exactOk: Boolean) {
        val diag = Reliability.diagnostics(context)
        when {
            !exactOk || !diag.exactAlarmAllowed -> { exactBlocked = true; dialog = SaveDialog.MAY_NOT_RING }
            diag.batteryOptimized -> { Reliability.openBatterySettings(context); onClose() }
            diag.hasOemAutostart && !autostartConfirmed -> dialog = SaveDialog.AUTOSTART
            else -> onClose()
        }
    }

    fun persist() {
        val payload = draft.copy(days = if (scheduled) draft.days else emptySet())
        if (scheduled && payload.days.isEmpty()) { dialog = SaveDialog.PICK_DAY; return }
        saving = true
        scope.launch {
            val exactOk = if (isExisting && alarmId != null) graph.alarmRepository.update(alarmId, payload)
            else graph.alarmRepository.add(payload)
            saving = false
            afterSave(exactOk)
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) persist() else dialog = SaveDialog.NOTIF_OFF
    }

    fun runSave() {
        val needsAsk = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else persist()
    }

    fun save() {
        // No alarm can be saved until EVERY Alarm reliability item is done —
        // otherwise it may silently not ring (see allReliabilityMet).
        scope.launch {
            if (allReliabilityMet(context, graph.settings)) runSave() else showGate = true
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Cancel",
                style = Type.body.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clip(CircleShape).background(Palette.surface).clickable(onClick = onClose)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
            Text(
                if (isExisting) "Edit Alarm" else "New Alarm",
                style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.size(width = 78.dp, height = 1.dp))
        }

        if (!loaded) return@Column

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Segmented(listOf(true to "Scheduled", false to "One time"), scheduled, { scheduled = it })

            // Alarm name
            Box(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(Radius.md)).background(Palette.surface)
                    .padding(horizontal = Spacing.lg),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.label.isEmpty()) Text("Alarm name", style = Type.body.copy(fontSize = 16.sp, color = Palette.textFaint))
                BasicTextField(
                    value = draft.label,
                    onValueChange = { draft = draft.copy(label = it.take(40)) },
                    singleLine = true,
                    textStyle = Type.body.copy(fontSize = 16.sp),
                    cursorBrush = SolidColor(Palette.ink),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Time
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).border(1.dp, Palette.border, RoundedCornerShape(Radius.lg))
                    .padding(vertical = Spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Eyebrow("Alarm time")
                WheelTimePicker(draft.hour, draft.minute) { h, m -> draft = draft.copy(hour = h, minute = m) }
            }

            // Days
            if (scheduled) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(Palette.surface).padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    Text("On these days:", style = Type.body)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        WEEKDAYS.forEach { d ->
                            val on = d.value in draft.days
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (on) Palette.ink else Palette.surfaceHigh)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        draft = draft.copy(days = if (on) draft.days - d.value else draft.days + d.value)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(d.short, style = Type.label.copy(fontWeight = FontWeight.ExtraBold, color = if (on) Palette.onAccent else Palette.textMuted))
                            }
                        }
                    }
                }
            }

            // Mission
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(Palette.surface)
                    .clickable { showMissions = true }.padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Icon(
                    if (missionSet) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, null,
                    tint = if (missionSet) Palette.ink else Palette.textMuted, modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(if (missionSet) draft.mission.label else "Add Mission", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text(
                        if (missionSet) "${draft.difficulty.label} · ${goalLabel(draft.mission, draft.difficulty)}"
                        else "Complete this mission to turn off your alarm",
                        style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted),
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.textFaint)
            }

            // Sound
            Row(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(Radius.md)).background(Palette.surface)
                    .clickable { showSounds = true }.padding(horizontal = Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Alarm Sound", style = Type.body.copy(fontSize = 16.sp), modifier = Modifier.weight(1f))
                Text(draft.sound.label, style = Type.body.copy(fontSize = 16.sp, color = Palette.textMuted))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.textFaint)
            }

            if (isExisting) {
                Text(
                    "Delete Alarm",
                    style = Type.body.copy(fontWeight = FontWeight.Bold, color = Palette.danger),
                    modifier = Modifier.align(Alignment.CenterHorizontally).clickable { dialog = SaveDialog.DELETE }.padding(Spacing.lg),
                )
            }
            Spacer(Modifier.height(Spacing.lg))
        }

        Box(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            RevloButton(if (saving) "Saving…" else "Save Alarm", ::save, enabled = !saving)
        }
    }

    if (showMissions) {
        MissionSheet(draft.mission, draft.difficulty, onChange = { m, d -> draft = draft.copy(mission = m, difficulty = d); missionSet = true }, onClose = { showMissions = false })
    }
    if (showSounds) {
        SoundSheet(draft.sound, onSelect = { draft = draft.copy(sound = it) }, onClose = { showSounds = false })
    }
    if (showGate) {
        SetupGate(onContinue = { showGate = false; runSave() }, onClose = { showGate = false })
    }

    when (dialog) {
        SaveDialog.NONE -> {}
        SaveDialog.PICK_DAY -> InfoDialog("Pick at least one day", "Or switch to \"One time\" for a single alarm.") { dialog = SaveDialog.NONE }
        SaveDialog.NOTIF_OFF -> AlertDialog(
            onDismissRequest = { dialog = SaveDialog.NONE },
            title = { Text("Notifications are off") },
            text = { Text("Without notification permission this alarm cannot ring when the app is closed.") },
            confirmButton = { TextButton({ dialog = SaveDialog.NONE; persist() }) { Text("Save anyway") } },
            dismissButton = { TextButton({ dialog = SaveDialog.NONE }) { Text("Cancel") } },
        )
        SaveDialog.MAY_NOT_RING -> AlertDialog(
            onDismissRequest = { dialog = SaveDialog.NONE; onClose() },
            title = { Text("This alarm may not ring on time") },
            text = {
                Text(
                    if (exactBlocked) "Android is blocking exact alarms for Revlo. Turn on \"Alarms & reminders\" for Revlo, then save the alarm again."
                    else "The alarm could not be registered with the system.",
                )
            },
            confirmButton = { TextButton({ dialog = SaveDialog.NONE; Reliability.openExactAlarmSettings(context) }) { Text("Open settings") } },
            dismissButton = { TextButton({ dialog = SaveDialog.NONE; onClose() }) { Text("Later") } },
        )
        SaveDialog.AUTOSTART -> AlertDialog(
            onDismissRequest = { dialog = SaveDialog.NONE; onClose() },
            title = { Text("One step so alarms always ring") },
            text = {
                Text(
                    "Your phone (${Reliability.manufacturerLabel()}) stops apps when you swipe them away — which cancels alarms. " +
                        "Turn ON \"Autostart\" for Revlo and it will ring every time, even after the app is closed.",
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton({ dialog = SaveDialog.NONE; Reliability.openAutostartSettings(context); onClose() }) { Text("Enable now") }
                    TextButton({ dialog = SaveDialog.NONE; scope.launch { graph.settings.setAutostartConfirmed() }; onClose() }) { Text("I've enabled it") }
                    TextButton({ dialog = SaveDialog.NONE; onClose() }) { Text("Later") }
                }
            },
        )
        SaveDialog.DELETE -> AlertDialog(
            onDismissRequest = { dialog = SaveDialog.NONE },
            title = { Text("Delete alarm?") },
            text = { Text("This alarm and its schedule will be removed.") },
            confirmButton = {
                TextButton({
                    dialog = SaveDialog.NONE
                    scope.launch { alarmId?.let { graph.alarmRepository.delete(it) }; onClose() }
                }) { Text("Delete", color = Palette.danger) }
            },
            dismissButton = { TextButton({ dialog = SaveDialog.NONE }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun InfoDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
    )
}

/**
 * Shown before the FIRST alarm when required permissions are missing. Blocks
 * alarm creation only, until notifications / exact alarms / battery / full-screen
 * are granted. Autostart is recommended inside but never blocks.
 */
@Composable
private fun SetupGate(onContinue: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text("⏰", fontSize = 44.sp)
                Text("Let's make sure your alarm rings", style = Type.title)
                Text(
                    "Turn these on so Revlo can wake you even when the app is closed. An alarm can't be saved until every item below is done.",
                    style = Type.body.copy(color = Palette.textMuted),
                )
                ReliabilityCard(hideTest = true, onRequiredMet = { ready = it })
            }
            Box(Modifier.padding(Spacing.lg)) {
                RevloButton(if (ready) "Continue" else "Finish every item above", onContinue, enabled = ready)
            }
        }
    }
}
