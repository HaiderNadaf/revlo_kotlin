package com.revlo.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.ui.LocalGraph
import com.revlo.app.ui.components.ButtonVariant
import com.revlo.app.ui.components.ErrorCard
import com.revlo.app.ui.components.InkBadge
import com.revlo.app.ui.components.NoticeCard
import com.revlo.app.ui.components.OTP_LENGTH
import com.revlo.app.ui.components.OtpInput
import com.revlo.app.ui.components.RevloButton
import com.revlo.app.ui.components.RevloTextField
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Spacing
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.launch

// --- Validation (deliberately loose; Supabase is the real check) ------------

private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

fun emailError(v: String): String? = when {
    v.isBlank() -> "Enter your email address."
    !EMAIL.matches(v.trim()) -> "That email address does not look right."
    else -> null
}

fun nameError(v: String): String? = when {
    v.isBlank() -> "Enter your name."
    v.trim().length < 2 -> "That name is too short."
    else -> null
}

// --- Splash -------------------------------------------------------------------

@Composable
fun SplashScreen() {
    val pulse by rememberInfiniteTransition(label = "splash").animateFloat(
        0.94f, 1.04f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "pulse",
    )
    Box(Modifier.fillMaxSize().background(Palette.bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(Modifier.scale(pulse)) { InkBadge(Icons.Rounded.Alarm, 84.dp, 40.dp, shapeRadius = Radius.xl) }
            Text("Revlo", style = Type.title.copy(letterSpacing = 1.sp))
        }
    }
}

// --- Shared layout ------------------------------------------------------------

@Composable
private fun AuthLayout(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.bg)
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.xl, vertical = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl, Alignment.CenterVertically),
    ) { content() }
}

@Composable
private fun AuthHeader(icon: androidx.compose.ui.graphics.vector.ImageVector?, title: String, sub: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (icon != null) {
            InkBadge(icon, 58.dp, 26.dp, shapeRadius = Radius.lg)
            Spacer(Modifier.height(Spacing.sm))
        }
        Text(title, style = Type.title, textAlign = TextAlign.Center)
        Text(sub, style = Type.body.copy(color = Palette.textMuted), textAlign = TextAlign.Center)
    }
}

@Composable
private fun FooterLink(prompt: String, link: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        Text("$prompt ", style = Type.label.copy(fontWeight = FontWeight.Medium, color = Palette.textMuted))
        Text(link, style = Type.label.copy(fontWeight = FontWeight.Bold), modifier = Modifier.clickable(onClick = onClick))
    }
}

// --- Welcome ------------------------------------------------------------------

@Composable
fun WelcomeScreen(onSignUp: () -> Unit, onLogIn: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Palette.bg).systemBarsPadding().padding(Spacing.lg)) {
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
        ) {
            InkBadge(Icons.Rounded.Alarm, 76.dp, 34.dp, shapeRadius = Radius.xl)
            Spacer(Modifier.height(Spacing.sm))
            Text("Revlo", style = Type.hero)
            Text(
                "The alarm you can't snooze your way out of. Do the mission to turn it off.",
                style = Type.body.copy(color = Palette.textMuted),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            RevloButton("Sign up", onSignUp)
            RevloButton("Log in", onLogIn, variant = ButtonVariant.Secondary)
        }
    }
}

// --- Sign in ------------------------------------------------------------------

@Composable
fun SignInScreen(onForgot: () -> Unit, onSignUp: () -> Unit) {
    val auth = LocalGraph.current.auth
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var emailErr by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    fun submit() {
        emailErr = emailError(email)
        formError = null
        if (emailErr != null) return
        if (password.isEmpty()) { formError = "Enter your password."; return }
        loading = true
        scope.launch {
            formError = auth.signIn(email, password)
            loading = false
            // On success the root gate routes to the app.
        }
    }

    AuthLayout {
        AuthHeader(Icons.Rounded.Alarm, "Welcome back", "Log in with your email and password.")
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            RevloTextField(
                "Email", email, { email = it; emailErr = null }, Icons.Rounded.Mail,
                placeholder = "you@example.com", error = emailErr, keyboardType = KeyboardType.Email,
            )
            RevloTextField(
                "Password", password, { password = it; formError = null }, Icons.Rounded.Lock,
                placeholder = "Your password", secure = true, imeAction = ImeAction.Go, onIme = ::submit,
            )
            Text(
                "Forgot password?",
                style = Type.label.copy(color = Palette.textMuted),
                modifier = Modifier.align(Alignment.End).clickable(onClick = onForgot),
            )
            AnimatedVisibility(formError != null, enter = fadeIn()) { formError?.let { ErrorCard(it) } }
            RevloButton("Log in", ::submit, loading = loading, icon = Icons.AutoMirrored.Rounded.Login)
        }
        FooterLink("New here?", "Create an account", onSignUp)
    }
}

// --- Sign up ------------------------------------------------------------------

@Composable
fun SignUpScreen(onLogIn: () -> Unit) {
    val auth = LocalGraph.current.auth
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nameErr by remember { mutableStateOf<String?>(null) }
    var emailErr by remember { mutableStateOf<String?>(null) }
    var passErr by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    fun submit() {
        nameErr = nameError(name)
        emailErr = emailError(email)
        passErr = if (password.length < 6) "Use at least 6 characters." else null
        formError = null; notice = null
        if (nameErr != null || emailErr != null || passErr != null) return
        loading = true
        scope.launch {
            val (error, needsConfirmation) = auth.signUp(email, password, name)
            loading = false
            when {
                error != null -> formError = error
                needsConfirmation -> notice = "Account created. Check your email to confirm it, then log in."
                // Auto-confirmed → signed in; the gate routes to the app.
            }
        }
    }

    AuthLayout {
        AuthHeader(null, "Create your account", "Pick an email and password to get started.")
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            RevloTextField("Name", name, { name = it; nameErr = null }, Icons.Rounded.Person, placeholder = "Your name", error = nameErr)
            RevloTextField(
                "Email", email, { email = it; emailErr = null }, Icons.Rounded.Mail,
                placeholder = "you@example.com", error = emailErr, keyboardType = KeyboardType.Email,
            )
            RevloTextField(
                "Password", password, { password = it; passErr = null }, Icons.Rounded.Lock,
                placeholder = "At least 6 characters", error = passErr, secure = true, imeAction = ImeAction.Go, onIme = ::submit,
            )
            AnimatedVisibility(formError != null, enter = fadeIn()) { formError?.let { ErrorCard(it) } }
            AnimatedVisibility(notice != null, enter = fadeIn()) { notice?.let { NoticeCard(Icons.Rounded.MarkEmailUnread, it) } }
            RevloButton("Create account", ::submit, loading = loading, icon = Icons.Rounded.PersonAdd)
        }
        FooterLink("Already have an account?", "Log in", onLogIn)
    }
}

// --- Forgot password ----------------------------------------------------------

private enum class ForgotStep { EMAIL, OTP, PASSWORD }

@Composable
fun ForgotScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val auth = LocalGraph.current.auth
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(ForgotStep.EMAIL) }
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    fun sendCode() {
        error = emailError(email)
        if (error != null) return
        loading = true
        scope.launch {
            error = auth.sendResetOtp(email)
            loading = false
            if (error == null) { code = ""; step = ForgotStep.OTP }
        }
    }

    fun verify(value: String) {
        error = null
        loading = true
        scope.launch {
            error = auth.verifyResetOtp(email, value)
            loading = false
            if (error == null) { password = ""; step = ForgotStep.PASSWORD }
        }
    }

    fun save() {
        if (password.length < 6) { error = "Use at least 6 characters."; return }
        error = null
        loading = true
        scope.launch {
            error = auth.updatePassword(password)
            loading = false
            if (error == null) onDone()
        }
    }

    AuthLayout {
        AuthHeader(
            icon = when (step) {
                ForgotStep.EMAIL -> Icons.Rounded.LockOpen
                ForgotStep.OTP -> Icons.Rounded.VerifiedUser
                ForgotStep.PASSWORD -> Icons.Rounded.Key
            },
            title = when (step) {
                ForgotStep.EMAIL -> "Reset password"
                ForgotStep.OTP -> "Enter the code"
                ForgotStep.PASSWORD -> "New password"
            },
            sub = when (step) {
                ForgotStep.EMAIL -> "Enter your email and we'll send a 6-digit code."
                ForgotStep.OTP -> "We sent a $OTP_LENGTH-digit code to $email."
                ForgotStep.PASSWORD -> "Choose a new password for your account."
            },
        )
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            when (step) {
                ForgotStep.EMAIL -> {
                    RevloTextField(
                        "Email", email, { email = it; error = null }, Icons.Rounded.Mail,
                        placeholder = "you@example.com", keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Go, onIme = ::sendCode,
                    )
                    error?.let { ErrorCard(it) }
                    RevloButton("Send code", ::sendCode, loading = loading, icon = Icons.Rounded.Mail)
                }
                ForgotStep.OTP -> {
                    OtpInput(code, { code = it; error = null }, ::verify, error = error != null, enabled = !loading)
                    error?.let { ErrorCard(it) }
                    RevloButton("Verify", { verify(code) }, loading = loading, enabled = code.length == OTP_LENGTH)
                    Text(
                        "Resend code",
                        style = Type.label.copy(color = Palette.textMuted),
                        modifier = Modifier.align(Alignment.CenterHorizontally).clickable(enabled = !loading, onClick = ::sendCode),
                    )
                }
                ForgotStep.PASSWORD -> {
                    RevloTextField(
                        "New password", password, { password = it; error = null }, Icons.Rounded.Lock,
                        placeholder = "At least 6 characters", secure = true, imeAction = ImeAction.Go, onIme = ::save,
                    )
                    error?.let { ErrorCard(it) }
                    RevloButton("Save password", ::save, loading = loading, icon = Icons.Rounded.Check)
                }
            }
        }
        Text(
            "Back to log in",
            style = Type.label.copy(color = Palette.textMuted),
            modifier = Modifier.align(Alignment.CenterHorizontally).clickable(onClick = onBack),
        )
    }
}
