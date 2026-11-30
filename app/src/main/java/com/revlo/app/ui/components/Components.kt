package com.revlo.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.data.Fact
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type

enum class ButtonVariant { Primary, Secondary, Ghost }

/** Pill button. Primary = ink, Secondary = grey surface, Ghost = text only. */
@Composable
fun RevloButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, label = "press")
    val (bg, fg) = when (variant) {
        ButtonVariant.Primary -> Palette.ink to Palette.onAccent
        ButtonVariant.Secondary -> Palette.surface to Palette.text
        ButtonVariant.Ghost -> Color.Transparent to Palette.textMuted
    }
    val active = enabled && !loading
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(bg)
            .then(if (variant == ButtonVariant.Secondary) Modifier.border(1.dp, Palette.border, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = active, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(color = fg, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(Spacing.sm))
            }
            Text(label, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = fg))
        }
    }
}

/** Grey rounded container. */
@Composable
fun RevloCard(
    modifier: Modifier = Modifier,
    padding: Dp = Spacing.lg,
    bg: Color = Palette.surface,
    border: Color = Palette.border,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.lg))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(Radius.lg))
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        content = content,
    )
}

/** Small all-caps section label. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Palette.textFaint) {
    Text(text.uppercase(), style = Type.caption.copy(color = color), modifier = modifier)
}

/** Labelled text input with an icon, optional password toggle and inline error. */
@Composable
fun RevloTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    error: String? = null,
    secure: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onIme: () -> Unit = {},
) {
    var hidden by remember { mutableStateOf(true) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Eyebrow(label)
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(Radius.md))
                .background(Palette.surface)
                .border(1.dp, if (error != null) Palette.danger else Palette.border, RoundedCornerShape(Radius.md))
                .padding(horizontal = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Icon(icon, null, tint = Palette.textMuted, modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Palette.textFaint))
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = Type.body,
                    cursorBrush = SolidColor(Palette.ink),
                    visualTransformation = if (secure && hidden) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (secure) KeyboardType.Password else keyboardType,
                        imeAction = imeAction,
                    ),
                    keyboardActions = KeyboardActions(onAny = { onIme() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (secure) {
                Icon(
                    if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (hidden) "Show password" else "Hide password",
                    tint = Palette.textMuted,
                    modifier = Modifier.size(18.dp).clickable { hidden = !hidden },
                )
            }
        }
        if (error != null) Text(error, style = Type.label.copy(color = Palette.danger, fontWeight = FontWeight.Medium))
    }
}

/** Red-tinted inline error. */
@Composable
fun ErrorCard(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(Palette.danger.copy(alpha = 0.07f))
            .border(1.dp, Palette.danger.copy(alpha = 0.3f), RoundedCornerShape(Radius.md))
            .padding(Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.danger, modifier = Modifier.size(16.dp))
        Text(message, style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted), modifier = Modifier.weight(1f))
    }
}

/** Neutral notice row (icon + text). */
@Composable
fun NoticeCard(icon: ImageVector, message: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(Palette.surface)
            .border(1.dp, Palette.border, RoundedCornerShape(Radius.md))
            .padding(Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(icon, null, tint = Palette.text, modifier = Modifier.size(16.dp))
        Text(message, style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted), modifier = Modifier.weight(1f))
    }
}

/** "Turn on your internet" banner for AI-backed missions. */
@Composable
fun OfflineNotice(modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            .clip(RoundedCornerShape(Radius.md))
            .background(Palette.danger.copy(alpha = 0.08f))
            .padding(Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CloudOff, null, tint = Palette.danger, modifier = Modifier.size(16.dp))
        Text(
            "You're offline. Turn on Wi-Fi or mobile data to finish this mission — the alarm keeps ringing until you do.",
            style = Type.label.copy(color = Palette.danger),
            modifier = Modifier.weight(1f),
        )
    }
}

/** "N more steps to turn off …" bar shown during an alarm dismissal. */
@Composable
fun LockBar(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            .clip(CircleShape)
            .background(Palette.surface)
            .border(1.dp, Palette.border, CircleShape)
            .padding(vertical = Spacing.md, horizontal = Spacing.lg),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Lock, null, tint = Palette.text, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(Spacing.sm))
        Text(text, style = Type.label, textAlign = TextAlign.Center)
    }
}

/** Title + subtitle header for standalone missions. */
@Composable
fun MissionHeader(title: String, subtitle: String, modifier: Modifier = Modifier, right: @Composable (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.caption.copy(color = Palette.text))
            Text(subtitle, style = Type.heading)
        }
        right?.invoke()
    }
}

/** Small stat box: icon, value (+unit), label. */
@Composable
fun StatTile(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier, unit: String? = null) {
    Column(
        modifier
            .clip(RoundedCornerShape(Radius.md))
            .background(Palette.surface)
            .border(1.dp, Palette.border, RoundedCornerShape(Radius.md))
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = Palette.text, modifier = Modifier.size(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = Type.heading.copy(fontFamily = Type.numeric))
            if (unit != null) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = Type.label.copy(color = Palette.textMuted), modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        Text(label, style = Type.caption)
    }
}

/** Circular progress ring with content in the middle. */
@Composable
fun ProgressRing(progress: Float, size: Dp, stroke: Dp, content: @Composable () -> Unit) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(400), label = "ring")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = stroke.toPx()
            val arcSize = Size(this.size.width - s, this.size.height - s)
            val topLeft = Offset(s / 2, s / 2)
            drawArc(Palette.track, 0f, 360f, false, topLeft, arcSize, style = Stroke(s))
            drawArc(Palette.ink, -90f, 360f * animated, false, topLeft, arcSize, style = Stroke(s, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** Grid of label/value facts returned by the AI. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FactGrid(facts: List<Fact>) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        maxItemsInEachRow = 3,
    ) {
        facts.forEach { f ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(Palette.surfaceHigh)
                    .padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(f.value, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold))
                Text(f.label.uppercase(), style = Type.caption)
            }
        }
    }
}

/** Two-option (or more) pill segmented control. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Palette.surface)
            .padding(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (on) Palette.bg else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = Spacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (on) Palette.text else Palette.textMuted))
            }
        }
    }
}

/** Round icon badge used for the brand mark and success checks. */
@Composable
fun InkBadge(icon: ImageVector, size: Dp, iconSize: Dp, shapeRadius: Dp? = null) {
    Box(
        Modifier
            .size(size)
            .clip(if (shapeRadius != null) RoundedCornerShape(shapeRadius) else CircleShape)
            .background(Palette.ink),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Palette.onAccent, modifier = Modifier.size(iconSize))
    }
}

