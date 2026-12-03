package com.revlo.app.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsGymnastics
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.revlo.app.data.AlarmSound
import com.revlo.app.data.Difficulty
import com.revlo.app.data.Mission
import com.revlo.app.data.goalLabel
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type

fun Mission.icon(): ImageVector = when (this) {
    Mission.PUSHUP -> Icons.Rounded.FitnessCenter
    Mission.WALK -> Icons.AutoMirrored.Rounded.DirectionsWalk
    Mission.SCAN -> Icons.Rounded.CenterFocusStrong
    Mission.SEARCH -> Icons.Rounded.Search
    Mission.SQUAT -> Icons.Rounded.SportsGymnastics
    Mission.MATH -> Icons.Rounded.Calculate
}

private fun AlarmSound.icon(): ImageVector = when (this) {
    AlarmSound.DEFAULT -> Icons.AutoMirrored.Rounded.VolumeUp
    AlarmSound.BIRDS -> Icons.Rounded.Eco
    AlarmSound.PEACEFUL -> Icons.Rounded.WbTwilight
    AlarmSound.PIANO -> Icons.Rounded.MusicNote
}

@Composable
private fun SheetHeader(title: String, sub: String) {
    Column(Modifier.padding(bottom = Spacing.lg), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.heading)
        Text(sub, style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
    }
}

@Composable
private fun SelectRow(icon: ImageVector, label: String, copy: String?, selected: Boolean, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Palette.accentSoft else Palette.surface, RoundedCornerShape(Radius.md))
            .border(1.5.dp, if (selected) Palette.ink else Color.Transparent, RoundedCornerShape(Radius.md))
            .clickable(onClick = onClick)
            .padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(36.dp).background(Palette.bg, RoundedCornerShape(Radius.sm)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Palette.text, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.body.copy(fontWeight = FontWeight.Bold))
            if (copy != null) Text(copy, style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
        }
        if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = Palette.ink, modifier = Modifier.size(22.dp)) else trailing()
    }
}

/** Bottom sheet for picking the dismissal mission and its difficulty. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionSheet(
    mission: Mission,
    difficulty: Difficulty,
    onChange: (Mission, Difficulty) -> Unit,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.bg) {
        Column(
            Modifier
                .padding(horizontal = Spacing.lg)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            SheetHeader("Add Mission", "Complete this mission to turn off your alarm")
            Mission.entries.forEach { m ->
                SelectRow(m.icon(), m.label, m.copy, m == mission, onClick = { onChange(m, difficulty) })
            }
            Spacer(Modifier.height(Spacing.md))
            Eyebrow("Difficulty")
            Segmented(Difficulty.entries.map { it to it.label }, difficulty, { onChange(mission, it) })
            Text(
                "${goalLabel(mission, difficulty)} to dismiss",
                style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(Spacing.sm))
            RevloButton("Done", onClose)
            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

/** Bottom sheet for picking an alarm tone, with previews. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundSheet(selected: AlarmSound, onSelect: (AlarmSound) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    // One preview player, retargeted per tap; released when the sheet closes.
    val holder = remember { arrayOfNulls<MediaPlayer>(1) }
    fun preview(sound: AlarmSound) {
        holder[0]?.release()
        holder[0] = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                setDataSource(context, Uri.parse("android.resource://${context.packageName}/${sound.res}"))
                prepare()
                start()
            }
        }.getOrNull()
    }
    DisposableEffect(Unit) { onDispose { holder[0]?.release(); holder[0] = null } }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.bg) {
        Column(
            Modifier.padding(horizontal = Spacing.lg).navigationBarsPadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            SheetHeader("Choose a Sound", "Select the sound your alarm will play")
            listOf("Default", "Peaceful").forEach { group ->
                if (group != "Default") Eyebrow(group, Modifier.padding(top = Spacing.md))
                AlarmSound.entries.filter { it.group == group }.forEach { s ->
                    SelectRow(s.icon(), s.label, null, s == selected, onClick = { onSelect(s); preview(s) }) {
                        Icon(
                            Icons.Rounded.PlayCircle, "Preview ${s.label}", tint = Palette.ink,
                            modifier = Modifier.size(26.dp).clickable { preview(s) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            RevloButton("Done", onClose)
            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

