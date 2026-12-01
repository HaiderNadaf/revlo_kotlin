package com.revlo.app.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** The true on-device state of everything an alarm needs to ring. All local. */
data class AlarmDiagnostics(
    /** Notifications permitted (Android 13+ blocks them otherwise). */
    val notificationsAllowed: Boolean,
    /** Exact alarms allowed — required, or alarms can be late. */
    val exactAlarmAllowed: Boolean,
    /** True while the app is still battery-optimised (bad — OEMs may kill alarms). */
    val batteryOptimized: Boolean,
    /** Android 14+: allowed to show the alarm full-screen over the lock screen. */
    val fullScreenAllowed: Boolean,
    /** This OEM has an Autostart / background-start page (Vivo, Oppo, Xiaomi…). */
    val hasOemAutostart: Boolean,
    /** "Display over other apps": lets the ringing alarm open the mission directly. */
    val overlayAllowed: Boolean,
) {
    /** The ones the pre-first-alarm gate requires. Autostart can't be read, so it never blocks. */
    val requiredMet get() =
        notificationsAllowed && exactAlarmAllowed && !batteryOptimized && fullScreenAllowed && overlayAllowed
}

/**
 * Permission checks and deep links for alarm reliability, plus the per-brand
 * Autostart screens. Adding a new OEM = one entry in [OEM_FAMILIES].
 */
object Reliability {

    fun diagnostics(context: Context): AlarmDiagnostics {
        val am = context.getSystemService(AlarmManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        return AlarmDiagnostics(
            notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            exactAlarmAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms(),
            batteryOptimized = !pm.isIgnoringBatteryOptimizations(context.packageName),
            fullScreenAllowed = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent(),
            hasOemAutostart = needsAutostart(),
            overlayAllowed = Settings.canDrawOverlays(context),
        )
    }

    /** "Display over other apps" toggle for Revlo. */
    fun openOverlaySettings(context: Context) {
        if (!launch(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri(context)))) openAppSettings(context)
    }

    private fun pkgUri(context: Context) = Uri.parse("package:${context.packageName}")

    private fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    fun openAppSettings(context: Context) {
        launch(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(context)))
    }

    fun openNotificationSettings(context: Context) {
        val ok = launch(
            context,
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
        if (!ok) openAppSettings(context)
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!launch(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri(context)))) openAppSettings(context)
    }

    /** One-tap "Allow to run in background?" dialog, falling back to the settings list. */
    fun openBatterySettings(context: Context) {
        val ok = launch(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri(context)))
        if (!ok) launch(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    fun openFullScreenSettings(context: Context) {
        if (Build.VERSION.SDK_INT < 34) return
        if (!launch(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkgUri(context)))) openAppSettings(context)
    }

    /**
     * Opens this brand's Autostart screen. Returns true only when the real screen
     * opened, so the caller can show manual "where to find it" steps otherwise.
     */
    fun openAutostartSettings(context: Context): Boolean {
        for ((pkg, cls) in autostartTargets()) {
            val intent = Intent().setComponent(ComponentName(pkg, cls))
            if (launch(context, intent)) return true
        }
        openAppSettings(context)
        return false
    }

    // --- OEM detection -------------------------------------------------------

    private data class Oem(val family: String, val brands: List<String>, val targets: List<Pair<String, String>>)

    private val OEM_FAMILIES = listOf(
        Oem("Xiaomi", listOf("xiaomi", "redmi", "poco"), listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )),
        Oem("Vivo", listOf("vivo", "iqoo"), listOf(
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        )),
        Oem("Oppo", listOf("oppo", "realme"), listOf(
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        )),
        Oem("Huawei", listOf("huawei", "honor"), listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        )),
        Oem("OnePlus", listOf("oneplus"), listOf(
            "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        )),
    )

    private fun vendor() = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
    private fun oem() = OEM_FAMILIES.firstOrNull { o -> o.brands.any { vendor().contains(it) } }

    /** True only on brands with an Autostart setting; clean-Android phones return false. */
    fun needsAutostart(): Boolean = oem() != null
    private fun autostartTargets() = oem()?.targets.orEmpty()

    /** "Vivo", "Xiaomi", … for UI copy. */
    fun manufacturerLabel(): String =
        Build.MANUFACTURER.trim().replaceFirstChar { it.uppercase() }.ifBlank { "your phone" }
}
