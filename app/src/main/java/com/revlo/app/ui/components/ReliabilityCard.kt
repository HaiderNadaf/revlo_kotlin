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
    var showManualAutostart by remember { mutableStateOf(false) }
    val latestOnMet by rememberUpdatedState(onRequiredMet)

    fun refresh() { diag = Reliability.diagnostics(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    LaunchedEffect(diag) { latestOnMet(diag.requiredMet) }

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
            add(ReliabilityRow("autostart", "Autostart (recommended)", "Makes alarms ring after the app is closed or swiped away.", false, false) {
                if (!Reliability.openAutostartSettings(context)) showManualAutostart = true
            })
        }
    }
    val allGood = diag.requiredMet && !diag.hasOemAutostart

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
    if (showManualAutostart) {
        AlertDialog(
            onDismissRequest = { showManualAutostart = false },
            title = { Text("Enable Autostart manually") },
            text = {
                Text(
                    "We couldn't open the Autostart screen directly. Open your ${Reliability.manufacturerLabel()} " +
                        "Settings → Apps → Revlo → Autostart (or the phone's Security / Phone Manager app) and turn Autostart ON for Revlo.",
                )
            },
            confirmButton = { TextButton({ showManualAutostart = false }) { Text("OK") } },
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

