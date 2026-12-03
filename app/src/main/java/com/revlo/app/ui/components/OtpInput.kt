package com.revlo.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type

/**
 * Supabase's email-code length is a dashboard setting (6–10, default often 8),
 * so the app accepts any length in this range instead of assuming one.
 */
const val OTP_MIN = 6
const val OTP_MAX = 8

/**
 * Digit boxes backed by one hidden text field. Shows 6 boxes and grows to 8 as
 * digits are typed. Calls onComplete automatically only at the maximum length;
 * shorter codes are submitted with the Verify button.
 */
@Composable
fun OtpInput(value: String, onChange: (String) -> Unit, onComplete: (String) -> Unit, error: Boolean, enabled: Boolean) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BasicTextField(
        value = value,
        onValueChange = { raw ->
            val digits = raw.filter(Char::isDigit).take(OTP_MAX)
            onChange(digits)
            if (digits.length == OTP_MAX) onComplete(digits)
        },
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        decorationBox = { inner ->
          Box {
            // The real input is composed but invisible; the boxes draw the digits.
            Box(Modifier.size(1.dp).alpha(0f)) { inner() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                repeat((value.length + 1).coerceIn(OTP_MIN, OTP_MAX)) { i ->
                    val ch = value.getOrNull(i)?.toString().orEmpty()
                    val active = i == value.length
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(0.85f)
                            .background(Palette.surface, RoundedCornerShape(Radius.md))
                            .border(
                                if (active) 2.dp else 1.dp,
                                when {
                                    error -> Palette.danger
                                    active -> Palette.ink
                                    else -> Palette.border
                                },
                                RoundedCornerShape(Radius.md),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(ch, style = Type.heading.copy(fontSize = 24.sp, fontFamily = Type.numeric))
                    }
                }
            }
          }
        },
    )
}
