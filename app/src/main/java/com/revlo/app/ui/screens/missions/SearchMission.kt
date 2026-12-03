package com.revlo.app.ui.screens.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.revlo.app.data.AiFacts
import com.revlo.app.data.Alarm
import com.revlo.app.data.Mission
import com.revlo.app.data.aiErrorMessage
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.ButtonVariant
import com.revlo.app.ui.components.ErrorCard
import com.revlo.app.ui.components.Eyebrow
import com.revlo.app.ui.components.FactGrid
import com.revlo.app.ui.components.LockBar
import com.revlo.app.ui.components.MissionHeader
import com.revlo.app.ui.components.OfflineNotice
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.components.RevloCard
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.launch

private val SUGGESTIONS = listOf("Banana", "Chicken breast 200g", "Push-up", "Greek yogurt", "Handful of almonds")

/** Item search: look anything up; one successful AI answer dismisses. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchMission(alarmId: String?, onDone: () -> Unit, onOfflineFallback: () -> Unit = {}) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDismissal = alarmId != null
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) { alarmId?.let { alarm = graph.alarmRepository.get(it) } }
    DismissalGuard(isDismissal)
    val online by graph.network.online.collectAsState(initial = true)
    val searches by graph.history.searches.collectAsState()
    val startedAt = remember { System.currentTimeMillis() }

    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AiFacts?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var dismissed by remember { mutableStateOf(false) }

    fun run(raw: String) {
        val q = raw.trim()
        if (q.isEmpty() || loading) return
        query = q; loading = true; error = null; result = null
        scope.launch {
            val r = graph.ai.searchItem(q)
            val found = r.value
            if (found != null) {
                result = found
                graph.history.addSearch(q, found.title, found.detail, found.facts)
                if (alarmId != null && !dismissed) {
                    dismissed = true
                    silenceAlarm(context)
                    graph.alarmRepository.recordDismissal(alarmId, Mission.SEARCH, 1, ((System.currentTimeMillis() - startedAt) / 1000).toInt())
                }
            } else {
                error = aiErrorMessage(r.error)
            }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding().imePadding()) {
        if (isDismissal && !dismissed) {
            LockBar("Look anything up to turn off ${alarm?.label?.ifBlank { null } ?: "the alarm"}")
        } else {
            MissionHeader("ITEM SEARCH", "Macros and facts")
        }
        if (!online) {
            OfflineNotice()
            // An alarm must always be stoppable: offer an offline mission instead.
            if (isDismissal && !dismissed) {
                Box(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs)) {
                    RevloButton("No internet? Solve math instead", onOfflineFallback, variant = ButtonVariant.Secondary)
                }
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Row(
                Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(Palette.surface)
                    .border(1.dp, Palette.border, CircleShape).padding(horizontal = Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(Icons.Rounded.Search, null, tint = Palette.textMuted, modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search a food, drink or exercise", style = Type.body.copy(color = Palette.textFaint))
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = Type.body, cursorBrush = SolidColor(Palette.ink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { run(query) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(Icons.Rounded.Cancel, "Clear", tint = Palette.textFaint, modifier = Modifier.size(18.dp).clickable { query = "" })
                }
            }

            RevloButton("Look it up", { run(query) }, enabled = query.isNotBlank(), loading = loading, icon = Icons.Rounded.AutoAwesome)

            if (result == null && !loading && error == null) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Eyebrow("Try")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        SUGGESTIONS.forEach { s ->
                            Text(
                                s,
                                style = Type.label.copy(color = Palette.textMuted),
                                modifier = Modifier.clip(CircleShape).background(Palette.surface).border(1.dp, Palette.border, CircleShape)
                                    .clickable { run(s) }.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                            )
                        }
                    }
                }
            }

            error?.let { ErrorCard(it) }

            result?.let { res ->
                RevloCard {
                    Eyebrow("Result")
                    Text(res.title, style = Type.heading)
                    Text(res.detail, style = Type.body.copy(color = Palette.textMuted))
                    FactGrid(res.facts)
                }
            }

            if (isDismissal && dismissed) {
                RevloButton("Alarm off — done", { releaseLockScreen(context); onDone() }, icon = Icons.Rounded.Check)
            }

            if (searches.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Eyebrow("Recent searches")
                    searches.take(6).forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(Palette.surface)
                                .border(1.dp, Palette.border, RoundedCornerShape(Radius.md))
                                .clickable { run(s.query) }.padding(horizontal = Spacing.lg, vertical = Spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            Icon(Icons.Rounded.History, null, tint = Palette.textFaint, modifier = Modifier.size(15.dp))
                            Text(s.query, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.textFaint, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

