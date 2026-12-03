package com.revlo.app.data

import android.util.Log
import com.revlo.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

const val GUEST_ID = "local-guest"

data class AuthState(
    /** False until the cached user + guest flag have loaded. */
    val ready: Boolean = false,
    val user: LocalUser? = null,
    val guest: Boolean = false,
) {
    val isSignedIn get() = user != null || guest
    val isGuest get() = user == null && guest
    /** Stable owner id for data, available offline. */
    val userId: String? get() = user?.id ?: if (guest) GUEST_ID else null
    val email: String? get() = user?.email
    val displayName: String get() = user?.name ?: user?.email?.substringBefore('@') ?: "there"
}

/**
 * Email + password + OTP auth via Supabase. Also offers an offline "guest" mode.
 * Supabase persists its own session; we additionally cache the user in
 * [SettingsStore] so the app knows who is signed in instantly and offline.
 */
class AuthRepository(
    private val settings: SettingsStore,
    private val network: NetworkMonitor,
    scope: CoroutineScope,
) {
    val hasSupabase = BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_KEY.isNotBlank()

    val supabase: SupabaseClient = createSupabaseClient(
        supabaseUrl = BuildConfig.SUPABASE_URL.ifBlank { "https://localhost" },
        supabaseKey = BuildConfig.SUPABASE_KEY.ifBlank { "anon" },
    ) {
        install(Auth)
        install(Postgrest)
    }

    val state: StateFlow<AuthState> = combine(settings.user, settings.guest) { user, guest ->
        AuthState(ready = true, user = user, guest = guest)
    }.stateIn(scope, SharingStarted.Eagerly, AuthState())

    init {
        // Adopt a real session when Supabase reports one — but NEVER clear the
        // cached user from here. A failed refresh while offline must not sign the
        // user out (that would re-key and cancel their alarms). Only signOut() clears.
        scope.launch {
            supabase.auth.sessionStatus.collect { status ->
                if (status is SessionStatus.Authenticated) {
                    status.session.user?.let { settings.saveUser(it.toLocal()) }
                }
            }
        }
    }

    /** Returns null on success, or a short user-facing error. */
    suspend fun signIn(email: String, password: String): String? = runAuth {
        supabase.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        supabase.auth.currentUserOrNull()?.let { settings.saveUser(it.toLocal()) }
        settings.setGuest(false)
    }

    /** Returns (error, needsConfirmation). */
    suspend fun signUp(email: String, password: String, name: String): Pair<String?, Boolean> {
        var needsConfirmation = false
        val error = runAuth {
            supabase.auth.signUpWith(Email) {
                this.email = email.trim()
                this.password = password
                data = kotlinx.serialization.json.buildJsonObject { put("full_name", name.trim()) }
            }
            // No session back → the project requires email confirmation.
            val session = supabase.auth.currentSessionOrNull()
            needsConfirmation = session == null
            session?.user?.let { settings.saveUser(it.toLocal()) }
            settings.setGuest(false)
        }
        return error to needsConfirmation
    }

    /** Forgot password step 1: email a 6-digit reset code. */
    suspend fun sendResetOtp(email: String): String? = runAuth {
        supabase.auth.resetPasswordForEmail(email.trim())
    }

    /** Step 2: verify the code (opens a short-lived recovery session). */
    suspend fun verifyResetOtp(email: String, code: String): String? = runAuth {
        supabase.auth.verifyEmailOtp(type = OtpType.Email.RECOVERY, email = email.trim(), token = code.trim())
    }

    /** Step 3: set the new password, then treat the user as signed in. */
    suspend fun updatePassword(newPassword: String): String? = runAuth {
        supabase.auth.updateUser { password = newPassword }
        supabase.auth.currentUserOrNull()?.let { settings.saveUser(it.toLocal()) }
        settings.setGuest(false)
    }

    suspend fun continueAsGuest() = settings.setGuest(true)

    suspend fun signOut() {
        settings.setGuest(false)
        runCatching { supabase.auth.signOut() }
        settings.clearUser()
    }

    /**
     * Permanently deletes the signed-in account and its cloud data, via the
     * `delete-account` Edge Function (only a server can delete a login). Returns
     * null on success, or a short user-facing error. The caller wipes the phone's
     * copy and signs out afterwards.
     */
    suspend fun deleteAccount(): String? = withContext(Dispatchers.IO) {
        if (!hasSupabase) return@withContext "Accounts aren't set up in this build."
        val token = runCatching { supabase.auth.currentAccessTokenOrNull() }.getOrNull()
            ?: return@withContext "Your session has expired. Log in again, then delete your account."
        val request = Request.Builder()
            .url("${BuildConfig.SUPABASE_URL}/functions/v1/delete-account")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .header("Authorization", "Bearer $token")
            .header("apikey", BuildConfig.SUPABASE_KEY)
            .build()
        try {
            OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build().newCall(request).execute().use { res ->
                when {
                    res.isSuccessful -> null
                    res.code == 401 -> "Your session has expired. Log in again, then delete your account."
                    res.code == 404 -> "Account deletion isn't available yet. Email us and we'll delete it for you."
                    else -> {
                        Log.w("RevloAuth", "delete-account ${res.code}: ${res.body?.string()?.take(200)}")
                        "Couldn't delete your account. Please try again."
                    }
                }
            }
        } catch (e: IOException) {
            if (!network.isOnline()) "No internet. Connect and try again." else "Can't reach the server right now. Please try again."
        }
    }

    private suspend fun runAuth(block: suspend () -> Unit): String? = try {
        block()
        null
    } catch (e: Exception) {
        Log.w("RevloAuth", "auth call failed", e)
        authMessage(e)
    }

    /** Turns an exception into a short line for the user. */
    private fun authMessage(e: Exception): String {
        if (e is HttpRequestException || e is IOException) {
            // Couldn't connect: either the phone is offline, or it's online but the
            // server is unreachable. Only blame the connection when we know it's down.
            return if (!network.isOnline()) "No internet. Connect and try again."
            else "Can't reach the server right now. Please try again in a moment."
        }
        val m = (e.message ?: "").lowercase()
        return when {
            "invalid login" in m || "invalid_credentials" in m -> "Wrong email or password."
            "already registered" in m || "already been registered" in m || "user_already_exists" in m ->
                "That email already has an account. Log in instead."
            "email not confirmed" in m -> "Confirm your email first — check your inbox."
            "token has expired" in m || "otp" in m || "invalid" in m -> "That code is wrong or expired. Request a new one."
            "rate" in m || "too many" in m || "seconds" in m -> "Too many attempts. Wait a minute and try again."
            "sending" in m || "unexpected" in m || "500" in m ->
                "Couldn't send the email — the email service isn't set up right yet. Try again shortly."
            "password" in m -> "Password must be at least 6 characters."
            else -> e.message?.takeIf { it.length <= 140 } ?: "Something went wrong. Please try again."
        }
    }
}

private fun UserInfo.toLocal(): LocalUser {
    val meta = userMetadata
    val name = meta?.get("full_name")?.jsonPrimitive?.contentOrNull
        ?: meta?.get("name")?.jsonPrimitive?.contentOrNull
    return LocalUser(id = id, email = email, name = name?.takeIf { it.isNotBlank() })
}
