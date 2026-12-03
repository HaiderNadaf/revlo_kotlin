package com.revlo.app.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.alarm.Reliability
import com.revlo.app.data.Alarm
import com.revlo.app.data.Stats
import com.revlo.app.data.WEEKDAYS
import com.revlo.app.data.describeDays
import com.revlo.app.data.describeUntil
import com.revlo.app.data.fmtDuration
import com.revlo.app.data.formatTime
import com.revlo.app.data.nextOccurrence
import com.revlo.app.data.todayIndex
import com.revlo.app.data.wakeStreak
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.ButtonVariant
import com.revlo.app.ui.components.Eyebrow
import com.revlo.app.ui.components.ReliabilityCard
import com.revlo.app.ui.components.allReliabilityMet
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.components.RevloCard
import com.revlo.app.ui.components.StatTile
import com.revlo.app.ui.components.icon
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private enum class Tab(val label: String, val on: ImageVector, val off: ImageVector) {
    TODAY("Today", Icons.Rounded.Bolt, Icons.Outlined.Bolt),
    ALARMS("Alarms", Icons.Rounded.Alarm, Icons.Outlined.Alarm),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
}

@Composable
fun MainScreen(onEdit: (String?) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    Scaffold(
        containerColor = Palette.bg,
        bottomBar = {
            Column {
                HorizontalDivider(color = Palette.border)
                NavigationBar(containerColor = Palette.bg, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(if (tab == t) t.on else t.off, contentDescription = t.label) },
                            label = { Text(t.label, style = Type.caption.copy(letterSpacing = 0.2.sp)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Palette.ink,
                                selectedTextColor = Palette.ink,
                                unselectedIconColor = Palette.textFaint,
                                unselectedTextColor = Palette.textFaint,
                                indicatorColor = Palette.surface,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab != Tab.SETTINGS) {
                FloatingActionButton(
                    onClick = { onEdit(null) },
                    containerColor = Palette.ink,
                    contentColor = Palette.onAccent,
                    shape = CircleShape,
                ) { Icon(Icons.Rounded.Add, "New alarm", modifier = Modifier.size(30.dp)) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.TODAY -> TodayTab(onEdit)
                Tab.ALARMS -> AlarmsTab(onEdit)
                Tab.SETTINGS -> SettingsTab()
            }
        }
    }
}

// --- Today ----------------------------------------------------------------------

@Composable
private fun TodayTab(onEdit: (String?) -> Unit) {
    val graph = LocalGraph.current
    val alarms by graph.alarmRepository.alarms.collectAsState()
    val dismissals by graph.alarmRepository.dismissals.collectAsState()
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalDateTime.now() } }

    val next = remember(alarms, now) {
        alarms.mapNotNull { a -> a.nextOccurrence(now)?.let { a to it } }.minByOrNull { it.second }
    }
    val streak = remember(dismissals) { wakeStreak(dismissals) }
    val zone = ZoneId.systemDefault()
    val doneDays = remember(dismissals) { dismissals.map { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }.toSet() }
    val today = todayIndex()

    val glow by rememberInfiniteTransition(label = "orb").animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "glow",
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Revlo", style = Type.heading.copy(fontSize = 19.sp, letterSpacing = 1.sp), modifier = Modifier.weight(1f))
            Pill(Icons.Rounded.LocalFireDepartment, "$streak")
            Spacer(Modifier.width(Spacing.sm))
            Pill(Icons.Rounded.EmojiEvents, "${dismissals.size}")
        }

        // Days strip: which of this week's days already have a completed mission.
        Row(Modifier.fillMaxWidth()) {
            WEEKDAYS.forEach { d ->
                val date = LocalDate.now().minusDays(((today - d.value + 7) % 7).toLong())
                val done = date in doneDays
                val isToday = d.value == today
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (done) Palette.ink else Palette.surface)
                            .border(1.dp, if (done || isToday) Palette.ink else Palette.border, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) Icon(Icons.Rounded.Check, null, tint = Palette.onAccent, modifier = Modifier.size(13.dp))
                        else Box(Modifier.width(10.dp).height(1.5.dp).background(Palette.textFaint))
                    }
                    Text(d.short, style = Type.caption.copy(color = if (isToday) Palette.text else Palette.textFaint))
                }
            }
        }

        if (next != null) {
            val (alarm, at) = next
            val clock = formatTime(alarm.hour, alarm.minute)
            Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(190.dp).scale(0.94f + glow * 0.1f).alpha(glow)) {
                    drawCircle(Brush.radialGradient(listOf(Color(0x440A0A0B), Color(0x140A0A0B), Color.Transparent)))
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.lg))
                    .background(Palette.surface)
                    .border(1.dp, Palette.border, RoundedCornerShape(Radius.lg))
                    .clickable { onEdit(alarm.id) }
                    .padding(Spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Eyebrow("Next alarm", Modifier.padding(bottom = Spacing.sm))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(clock.time, style = Type.hero.copy(fontSize = 46.sp, lineHeight = 50.sp, fontFamily = Type.numeric))
                    Text(clock.period, style = Type.heading, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text("${describeUntil(at, now)} · ${describeDays(alarm.days)}", style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
                HorizontalDivider(color = Palette.border, modifier = Modifier.padding(top = Spacing.lg, bottom = Spacing.md))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    InfoCol(alarm.mission.icon(), alarm.mission.label, "Mission", Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(40.dp).background(Palette.border))
                    InfoCol(Icons.Rounded.FitnessCenter, alarm.difficulty.label, "Difficulty", Modifier.weight(1f))
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(top = Spacing.xxl), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No alarms yet", style = Type.heading)
                Text("Tap the + button to add your first alarm.", style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
            }
        }
        Spacer(Modifier.height(80.dp))
    }
}

@Composable
private fun Pill(icon: ImageVector, text: String) {
    Row(
        Modifier.clip(CircleShape).background(Palette.surface).padding(horizontal = Spacing.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(icon, null, tint = Palette.text, modifier = Modifier.size(14.dp))
        Text(text, style = Type.label.copy(fontWeight = FontWeight.ExtraBold))
    }
}

@Composable
private fun InfoCol(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, tint = Palette.text, modifier = Modifier.size(18.dp))
        Text(value, style = Type.label.copy(fontWeight = FontWeight.Bold))
        Text(label.uppercase(), style = Type.caption)
    }
}

// --- Alarms ----------------------------------------------------------------------

@Composable
private fun AlarmsTab(onEdit: (String?) -> Unit) {
    val graph = LocalGraph.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var needOverlay by remember { mutableStateOf(false) }
    if (needOverlay) {
        AlertDialog(
            onDismissRequest = { needOverlay = false },
            title = { Text("Finish Alarm reliability first") },
            text = { Text("Open the Settings tab and complete every item under Alarm reliability. An alarm can't be switched on until they are all done, or it may not ring.") },
            confirmButton = { TextButton({ needOverlay = false }) { Text("OK") } },
        )
    }
    val scope = rememberCoroutineScope()
    val alarms by graph.alarmRepository.alarms.collectAsState()

    Column(Modifier.fillMaxSize()) {
        Text("Alarms", style = Type.title, modifier = Modifier.padding(start = Spacing.lg, top = Spacing.md, bottom = Spacing.lg))
        if (alarms.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(bottom = 60.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
            ) {
                Icon(Icons.Rounded.Alarm, null, tint = Palette.textFaint, modifier = Modifier.size(64.dp))
                Text("No alarms set", style = Type.body.copy(fontSize = 16.sp, color = Palette.textMuted))
                Text("Tap + to create your first alarm", style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textFaint))
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items(alarms, key = { it.id }) { alarm ->
                    AlarmRow(alarm, onClick = { onEdit(alarm.id) }, onToggle = {
                        // Switching an alarm ON needs every Alarm reliability item done.
                        scope.launch {
                            if (!alarm.enabled && !allReliabilityMet(context, graph.settings)) needOverlay = true
                            else graph.alarmRepository.toggle(alarm.id)
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun AlarmRow(alarm: Alarm, onClick: () -> Unit, onToggle: () -> Unit) {
    val clock = formatTime(alarm.hour, alarm.minute)
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (alarm.enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(Radius.lg))
            .background(Palette.surface)
            .clickable(onClick = onClick)
            .padding(Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(clock.time, style = Type.hero.copy(fontSize = 34.sp, lineHeight = 38.sp, fontFamily = Type.numeric))
                Text(clock.period, style = Type.label.copy(color = Palette.textMuted), modifier = Modifier.padding(bottom = 5.dp))
            }
            Text(
                describeDays(alarm.days) + if (alarm.label.isNotBlank()) " · ${alarm.label}" else "",
                style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Icon(alarm.mission.icon(), null, tint = Palette.text, modifier = Modifier.size(12.dp))
                Text(alarm.mission.label.uppercase(), style = Type.caption.copy(color = Palette.text))
            }
        }
        Switch(
            checked = alarm.enabled,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedTrackColor = Palette.ink, checkedThumbColor = Palette.bg,
                uncheckedTrackColor = Palette.surfaceHigh, uncheckedThumbColor = Palette.bg, uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

// --- Settings ----------------------------------------------------------------------

@Composable
private fun SettingsTab() {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val auth by graph.auth.state.collectAsState()
    val stats by remember { graph.history.stats(graph.alarmRepository.dismissals) }.collectAsState(initial = Stats())
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text("Settings", style = Type.title)

        RevloCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Palette.ink), contentAlignment = Alignment.Center) {
                    Text(auth.displayName.take(1).uppercase(), style = Type.heading.copy(color = Palette.onAccent))
                }
                Column(Modifier.weight(1f)) {
                    Text(auth.displayName, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text(
                        auth.email ?: if (auth.isGuest) "Guest — data stays on this phone" else "Signed in",
                        style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textFaint),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.Logout, "Sign out", tint = Palette.textMuted, modifier = Modifier.clickable { confirmSignOut = true })
            }
        }

        Eyebrow("Your stats")
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            StatTile(Icons.Rounded.LocalFireDepartment, "Day streak", "${stats.streak}", Modifier.weight(1f))
            StatTile(Icons.Rounded.Alarm, "Wake-ups", "${stats.wakeUps}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            StatTile(Icons.Rounded.DoneAll, "Missions", "${stats.missionsDone}", Modifier.weight(1f))
            StatTile(Icons.Rounded.Bolt, "Fastest", fmtDuration(stats.fastest), Modifier.weight(1f))
        }
        StatTile(Icons.Rounded.Timer, "Average", fmtDuration(stats.avg), Modifier.fillMaxWidth())

        Eyebrow("Activity")
        RevloCard(padding = Spacing.lg) {
            val rows = listOf(
                Triple(Icons.Rounded.FitnessCenter, "Push-ups", "${stats.totalReps} reps"),
                Triple(Icons.AutoMirrored.Rounded.DirectionsWalk, "Walks", "%,d steps".format(stats.totalSteps)),
                Triple(Icons.Rounded.CenterFocusStrong, "Object scans", "${stats.scans}"),
                Triple(Icons.Rounded.Search, "Item searches", "${stats.searches}"),
            )
            rows.forEachIndexed { i, (icon, label, value) ->
                if (i > 0) HorizontalDivider(color = Palette.border)
                Row(Modifier.padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(Radius.md)).background(Palette.accentSoft), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = Palette.text, modifier = Modifier.size(16.dp))
                    }
                    Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    Text(value, style = Type.body.copy(fontWeight = FontWeight.Bold, color = Palette.textMuted))
                }
            }
        }

        ReliabilityCard()

        Spacer(Modifier.height(Spacing.sm))
        RevloButton("Sign out", { confirmSignOut = true }, variant = ButtonVariant.Secondary)
        RevloButton("Clear history", { confirmReset = true }, variant = ButtonVariant.Ghost)
        if (auth.user != null) {
            Text(
                if (deleting) "Deleting account…" else "Delete account",
                style = Type.body.copy(fontWeight = FontWeight.Bold, color = Palette.danger),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable(enabled = !deleting) { confirmDelete = true }.padding(Spacing.md),
            )
        }
        // Which build is on this phone.
        Text(
            "Revlo v${com.revlo.app.BuildConfig.VERSION_NAME} · built ${com.revlo.app.BuildConfig.BUILD_TIME}",
            style = Type.caption,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.xl))
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("Your alarms and history stay on this device.") },
            confirmButton = { TextButton({ confirmSignOut = false; scope.launch { graph.auth.signOut() } }) { Text("Sign out", color = Palette.danger) } },
            dismissButton = { TextButton({ confirmSignOut = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete your account?") },
            text = {
                Text(
                    "This permanently deletes your Revlo account, your alarms, your wake-up and mission history, " +
                        "and your cloud backup. It can't be undone.",
                )
            },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    deleting = true
                    scope.launch {
                        val owner = auth.userId
                        val error = graph.auth.deleteAccount()
                        if (error == null && owner != null) {
                            // Server side is gone — now remove this phone's copy and sign out.
                            graph.alarmRepository.eraseOwner(owner)
                            graph.history.eraseOwner(owner)
                            graph.settings.clearActiveAlarm()
                            graph.auth.signOut()
                        }
                        deleteError = error
                        deleting = false
                    }
                }) { Text("Delete", color = Palette.danger) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
        )
    }
    deleteError?.let { msg ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text("Account not deleted") },
            text = { Text(msg) },
            confirmButton = { TextButton({ deleteError = null }) { Text("OK") } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Clear history?") },
            text = { Text("Deletes your logged missions and wake-up records on this device. Your alarms are not affected.") },
            confirmButton = {
                TextButton({
                    confirmReset = false
                    scope.launch { graph.history.reset(); graph.alarmRepository.clearDismissals() }
                }) { Text("Clear", color = Palette.danger) }
            },
            dismissButton = { TextButton({ confirmReset = false }) { Text("Cancel") } },
        )
    }
}
