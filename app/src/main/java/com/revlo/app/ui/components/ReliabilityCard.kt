package com.revlo.app.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.revlo.app.alarm.Reliability
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type

private data class ReliabilityRow(
    val key: String,
    val label: String,
    val help: String,
    val ok: Boolean,
    val required: Boolean,
    val fix: () -> Unit,
)

/**
 * "Alarm reliability": the on-device settings an alarm needs to ring when the
 * app is closed, with live status and a one-tap fix each. Re-checks whenever the
 * user comes back from a settings screen.
 */
@Composable
fun ReliabilityCard(hideTest: Boolean = false, onRequiredMet: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    var diag by remember { mutableStateOf(Reliability.diagnostics(context)) }
    var showTest by remember { mutableStateOf(false) }
    // Settings no app can read (OEM-only). The user confirms them by hand.
    val autostartConfirmed by graph.settings.autostartConfirmed.collectAsState(initial = false)
    val vivoPowerConfirmed by graph.settings.vivoPowerConfirmed.collectAsState(initial = false)
    var confirmKey by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val latestOnMet by rememberUpdatedState(onRequiredMet)

    fun refresh() { diag = Reliability.diagnostics(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    val allMet = diag.requiredMet &&
        (!diag.hasOemAutostart || autostartConfirmed) && (!Reliability.needsBackgroundPower() || vivoPowerConfirmed)
    LaunchedEffect(allMet) { latestOnMet(allMet) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Reliability.openNotificationSettings(context)
        refresh()
    }

    val rows = buildList {
        add(ReliabilityRow("notifications", "Notifications", "Lets the alarm show and make sound.", diag.notificationsAllowed, true) {
            if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else Reliability.openNotificationSettings(context)
        })
        add(ReliabilityRow("exact", "Alarms & reminders", "Lets alarms ring at the exact time you set.", diag.exactAlarmAllowed, true) {
            Reliability.openExactAlarmSettings(context)
        })
        if (Build.VERSION.SDK_INT >= 34) {
            add(ReliabilityRow("fullscreen", "Full-screen alarm", "Shows the alarm over the lock screen.", diag.fullScreenAllowed, true) {
                Reliability.openFullScreenSettings(context)
            })
        }
        add(ReliabilityRow("overlay", "Display over other apps", "Opens your mission the moment the alarm rings.", diag.overlayAllowed, true) {
            Reliability.openOverlaySettings(context)
        })
        add(ReliabilityRow("battery", "Unrestricted battery", "Stops the phone from killing alarms in the background.", !diag.batteryOptimized, true) {
            Reliability.openBatterySettings(context)
        })
        if (diag.hasOemAutostart) {
            add(ReliabilityRow("autostart", "Autostart", "Makes alarms ring after the app is closed or swiped away.", autostartConfirmed, true) {
                confirmKey = "autostart"
            })
        }
        if (Reliability.needsBackgroundPower()) {
            add(ReliabilityRow("vivopower", "Background power", "${Reliability.manufacturerLabel()} phones stop Revlo a few minutes after you close it unless this is allowed. Without it alarms will NOT ring.", vivoPowerConfirmed, true) {
                confirmKey = "vivopower"
            })
        }
    }
    val allGood = allMet

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Eyebrow("Alarm reliability")
        RevloCard(padding = Spacing.lg) {
            if (allGood) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Palette.ink, modifier = Modifier.size(18.dp))
                    Text("Your alarms are set to ring reliably.", style = Type.label)
                }
            } else {
                Text(
                    "To make sure alarms ring even when the app is closed or swiped away, turn these on for Revlo:",
                    style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted),
                )
            }
            rows.forEachIndexed { i, row ->
                if (i > 0 || !allGood) HorizontalDivider(color = Palette.border)
                StatusRow(
                    icon = when {
                        row.ok -> Icons.Rounded.CheckCircle
                        row.required -> Icons.Rounded.Error
                        else -> Icons.Rounded.Info
                    },
                    tint = when {
                        row.ok -> Palette.ink
                        row.required -> Palette.amber
                        else -> Palette.textMuted
                    },
                    label = row.label,
                    help = row.help,
                    action = if (row.ok) null else if (row.required) "Fix" else "Open",
                    onAction = row.fix,
                )
            }
            if (!hideTest) {
                HorizontalDivider(color = Palette.border)
                Row(
                    Modifier.fillMaxWidth().clickable { showTest = true }.padding(vertical = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Icon(Icons.Rounded.NotificationsActive, null, tint = Palette.text, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Test your alarm", style = Type.body.copy(fontWeight = FontWeight.Bold))
                        Text("Ring a test alarm in 10 seconds to make sure it works.", style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.textMuted)
                }
            }
        }
    }

    if (showTest) {
        AlertDialog(
            onDismissRequest = { showTest = false },
            title = { Text("Test your alarm") },
            text = { Text("A test alarm will ring in about 10 seconds. Lock your phone now (or wait) to make sure it rings — tap the alarm to stop it.") },
            confirmButton = { TextButton({ showTest = false; graph.scheduler.scheduleTest(10) }) { Text("Start test") } },
            dismissButton = { TextButton({ showTest = false }) { Text("Cancel") } },
        )
    }
    // Autostart / Vivo background power: the phone will not tell us their state, so
    // the user opens the screen, turns it on, and confirms here.
    confirmKey?.let { key ->
        val vivo = key == "vivopower"
        AlertDialog(
            onDismissRequest = { confirmKey = null },
            title = { Text(if (vivo) "Allow background power" else "Turn on Autostart") },
            text = {
                Text(
                    // Steps come from the per-brand table in Reliability (Xiaomi, Oppo,
                    // Samsung, Vivo, …) so every phone gets its own path.
                    if (vivo) "On your ${Reliability.manufacturerLabel()} phone:\n\n" +
                        "${Reliability.backgroundPowerSteps()}\n\n" +
                        "Tap Open settings to go there, then come back and tap \"I've turned it on\".\n\n" +
                        "Without this your phone stops Revlo a few minutes after you close it and the alarm will not ring."
                    else "On your ${Reliability.manufacturerLabel()} phone:\n\n" +
                        "${Reliability.autostartSteps()}\n\n" +
                        "Tap Open settings to go there, then come back and tap \"I've turned it on\".",
                )
            },
            confirmButton = {
                TextButton({
                    confirmKey = null
                    scope.launch { if (vivo) graph.settings.setVivoPowerConfirmed() else graph.settings.setAutostartConfirmed() }
                }) { Text("I've turned it on") }
            },
            dismissButton = {
                TextButton({ if (vivo) Reliability.openBackgroundPowerSettings(context) else Reliability.openAutostartSettings(context) }) { Text("Open settings") }
            },
        )
    }
}

@Composable
private fun StatusRow(icon: ImageVector, tint: androidx.compose.ui.graphics.Color, label: String, help: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.body.copy(fontWeight = FontWeight.Bold))
            Text(help, style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
        }
        if (action == null) {
            Text("On", style = Type.label.copy(color = Palette.textMuted))
        } else {
            Row(
                Modifier
                    .background(Palette.ink, CircleShape)
                    .clickable(onClick = onAction)
                    .padding(start = Spacing.md, end = Spacing.sm, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(action, style = Type.label.copy(color = Palette.onAccent))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.onAccent, modifier = Modifier.size(14.dp))
            }
        }
    }
}


/**
 * True only when EVERY Alarm reliability item is done: the permissions Android
 * can report, plus the OEM settings the user has confirmed by hand. Alarms can't
 * be saved or switched on until this is true.
 */
suspend fun allReliabilityMet(context: android.content.Context, settings: com.revlo.app.data.SettingsStore): Boolean {
    val d = Reliability.diagnostics(context)
    return d.requiredMet &&
        (!d.hasOemAutostart || settings.autostartConfirmed.first()) &&
        (!Reliability.needsBackgroundPower() || settings.vivoPowerConfirmed.first())
}
