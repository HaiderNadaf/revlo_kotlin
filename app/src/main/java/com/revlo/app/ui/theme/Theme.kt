package com.revlo.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Strict black & white. White canvas, greyscale surfaces, near-black ink for every
 * primary action. The only hue is `danger`, kept red as a functional signal.
 */
object Palette {
    val bg = Color(0xFFFFFFFF)
    val bgElevated = Color(0xFFFAFAFA)
    val surface = Color(0xFFF4F4F5)
    val surfaceHigh = Color(0xFFE7E7E9)
    val surfacePress = Color(0xFFDBDBDE)
    val border = Color(0x14000000)
    val borderStrong = Color(0x2E000000)
    val text = Color(0xFF0A0A0B)
    val textMuted = Color(0xFF6C6C70)
    val textFaint = Color(0xFFA6A6AB)
    val onAccent = Color(0xFFFFFFFF)
    val ink = Color(0xFF0A0A0B)
    val accentSoft = Color(0x0F000000)
    val danger = Color(0xFFE5484D)
    val amber = Color(0xFFE8A13A)
    val track = Color(0x14000000)
    val panel = Color(0xFF0A0A0B)
}

object Spacing {
    val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val xl = 24.dp; val xxl = 32.dp; val xxxl = 48.dp
}

object Radius {
    val sm = 10.dp; val md = 14.dp; val lg = 18.dp; val xl = 26.dp
}

object Type {
    val hero = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, color = Palette.text)
    val title = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp, color = Palette.text)
    val heading = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, color = Palette.text)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = Palette.text)
    val label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Palette.text)
    val caption = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, color = Palette.textFaint)
    /** Numeric readouts: medium sans keeps digits steady while counting. */
    val numeric = FontFamily.SansSerif
}

@Composable
fun RevloTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Palette.ink,
            onPrimary = Palette.onAccent,
            secondary = Palette.ink,
            background = Palette.bg,
            onBackground = Palette.text,
            surface = Palette.bg,
            onSurface = Palette.text,
            surfaceVariant = Palette.surface,
            onSurfaceVariant = Palette.textMuted,
            outline = Palette.borderStrong,
            error = Palette.danger,
        ),
        typography = Typography(bodyLarge = Type.body, bodyMedium = Type.body, labelLarge = Type.label),
        content = content,
    )
}
