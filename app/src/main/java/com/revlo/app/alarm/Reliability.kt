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
        for ((pkg, cls) in oem()?.autostartTargets.orEmpty()) {
            if (launch(context, Intent().setComponent(ComponentName(pkg, cls)))) return true
        }
        openAppSettings(context)
        return false
    }

    /**
     * Opens this brand's background-power / battery screen for Revlo. Returns true
     * only when a brand-specific screen opened; otherwise it opens the closest
     * system page (Battery, then the app's own settings) and returns false.
     */
    fun openBackgroundPowerSettings(context: Context): Boolean {
        for ((pkg, cls) in oem()?.powerTargets.orEmpty()) {
            val intent = Intent().setComponent(ComponentName(pkg, cls))
                // MIUI's per-app battery page needs to be told which app.
                .putExtra("package_name", context.packageName)
                .putExtra("package_label", "Revlo")
            if (launch(context, intent)) return true
        }
        if (!launch(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))) openAppSettings(context)
        return false
    }

    // --- OEM detection -------------------------------------------------------

    /**
     * One phone maker's background restrictions. Android itself delivers alarms
     * reliably; these makers add their own power managers that stop or freeze an
     * app after it is closed, which silently drops its alarms. No API reports or
     * changes these settings, so the app can only guide the user to them.
     *
     * Adding a maker = one entry in [OEM_FAMILIES]. Nothing else changes.
     */
    private data class Oem(
        val family: String,
        /** Lowercase manufacturer/brand substrings. */
        val brands: List<String>,
        /** Autostart screens to try, in order (names vary by OS version). */
        val autostartTargets: List<Pair<String, String>> = emptyList(),
        /** Where the user finds Autostart by hand; null = this maker has no such setting. */
        val autostartSteps: String? = null,
        /** Background-power screens to try, in order. */
        val powerTargets: List<Pair<String, String>> = emptyList(),
        /** Where the user allows background running by hand; null = stock behaviour is enough. */
        val powerSteps: String? = null,
    )

    private val OEM_FAMILIES = listOf(
        Oem(
            "Xiaomi", listOf("xiaomi", "redmi", "poco"),
            autostartTargets = listOf(
                "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
            autostartSteps = "Settings → Apps → Manage apps → Revlo → turn on Autostart (or Security app → Manage apps → Permissions → Autostart).",
            powerTargets = listOf(
                "com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
            ),
            powerSteps = "Settings → Apps → Manage apps → Revlo → Battery saver → choose \"No restrictions\". Then open recent apps, long-press the Revlo card and tap the lock icon.",
        ),
        Oem(
            "Vivo", listOf("vivo", "iqoo"),
            autostartTargets = listOf(
                "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
                "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            ),
            autostartSteps = "Settings → Apps → Revlo → Permissions → turn on Autostart (or iManager → App manager → Autostart).",
            powerSteps = "Settings → Battery → Background power consumption management → Revlo → choose \"Don't restrict background power usage\". Then open recent apps, tap ▾ next to Revlo and choose Lock.",
        ),
        Oem(
            "Oppo", listOf("oppo", "realme"),
            autostartTargets = listOf(
                "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
                "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.StartupAppListActivity",
                "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            ),
            autostartSteps = "Settings → Apps → Auto launch (or App management → Revlo → Auto launch) → turn it on for Revlo.",
            powerTargets = listOf(
                "com.oplus.battery" to "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity",
                "com.coloros.oppoguardelf" to "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity",
                "com.coloros.oppoguardelf" to "com.coloros.powermanager.fuelgaue.PowerConsumptionActivity",
            ),
            powerSteps = "Settings → Apps → App management → Revlo → Battery usage → turn on \"Allow background activity\" (and \"Allow auto launch\"). Then open recent apps, tap ⋮ on the Revlo card and choose Lock.",
        ),
        Oem(
            "OnePlus", listOf("oneplus"),
            autostartTargets = listOf(
                "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
                "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.StartupAppListActivity",
            ),
            autostartSteps = "Settings → Apps → Auto launch → turn it on for Revlo.",
            powerTargets = listOf(
                "com.oplus.battery" to "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity",
            ),
            powerSteps = "Settings → Apps → App management → Revlo → Battery usage → turn on \"Allow background activity\". Then open recent apps, tap ⋮ on the Revlo card and choose Lock.",
        ),
        Oem(
            "Huawei", listOf("huawei", "honor"),
            autostartTargets = listOf(
                "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            ),
            autostartSteps = "Settings → Battery → App launch → Revlo → switch to \"Manage manually\" and turn on Auto-launch, Secondary launch and Run in background.",
            powerSteps = "Settings → Battery → App launch → Revlo → \"Manage manually\" → keep \"Run in background\" on. Then open recent apps and swipe the Revlo card down to lock it.",
        ),
        Oem(
            "Samsung", listOf("samsung"),
            powerTargets = listOf(
                "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
                "com.samsung.android.sm" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            ),
            powerSteps = "Settings → Apps → Revlo → Battery → choose \"Unrestricted\". Then Settings → Battery → Background usage limits → Never sleeping apps → add Revlo.",
        ),
        Oem(
            "Tecno / Infinix / itel", listOf("tecno", "infinix", "itel", "transsion"),
            autostartTargets = listOf(
                "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
            ),
            autostartSteps = "Phone Master → App management → Auto-start → turn it on for Revlo.",
            powerSteps = "Settings → Battery → App battery usage (or Power Marathon / app freezer) → Revlo → choose \"Unrestricted\" and remove it from any frozen list. Then lock Revlo in recent apps.",
        ),
        Oem(
            "Asus", listOf("asus"),
            autostartTargets = listOf(
                "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
                "com.asus.mobilemanager" to "com.asus.mobilemanager.powersaver.PowerSaverSettings",
            ),
            autostartSteps = "Mobile Manager → PowerMaster → Auto-start manager → allow Revlo.",
            powerSteps = "Mobile Manager → PowerMaster → Battery-saving options → turn off \"Clean up in suspend\" for Revlo.",
        ),
        Oem(
            "Meizu", listOf("meizu"),
            autostartTargets = listOf(
                "com.meizu.safe" to "com.meizu.safe.permission.SmartBGActivity",
            ),
            autostartSteps = "Security app → Permissions → Background management → Revlo → \"Keep running in background\".",
            powerSteps = "Settings → Battery → Power saving → Standby management → allow Revlo.",
        ),
        Oem(
            "Nokia", listOf("hmd global", "nokia"),
            powerTargets = listOf(
                "com.evenwell.powersaving.g3" to "com.evenwell.powersaving.g3.exception.PowerSaverExceptionActivity",
            ),
            powerSteps = "Settings → Battery → Background activity manager (or Battery optimisation) → Revlo → don't restrict.",
        ),
        Oem(
            "Lenovo", listOf("lenovo", "zuk"),
            autostartTargets = listOf(
                "com.lenovo.security" to "com.lenovo.security.purebackground.PureBackgroundActivity",
            ),
            autostartSteps = "Security app → Background app management → allow Revlo.",
            powerSteps = "Settings → Battery → Battery optimisation → Revlo → don't optimise.",
        ),
    )

    private fun vendor() = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
    private fun oem() = OEM_FAMILIES.firstOrNull { o -> o.brands.any { vendor().contains(it) } }

    /** True on makers that have an Autostart setting; clean-Android phones return false. */
    fun needsAutostart(): Boolean = oem()?.autostartSteps != null

    /**
     * True on makers whose own power manager stops closed apps (beyond Android's
     * standard battery optimisation). Pixel, Motorola, Nothing and Sony return false.
     */
    fun needsBackgroundPower(): Boolean = oem()?.powerSteps != null

    /** Where to find Autostart on this phone, for the confirmation dialog. */
    fun autostartSteps(): String = oem()?.autostartSteps ?: "Settings → Apps → Revlo → turn on Autostart."

    /** Where to allow background running on this phone, for the confirmation dialog. */
    fun backgroundPowerSteps(): String = oem()?.powerSteps ?: "Settings → Apps → Revlo → Battery → Unrestricted."

    /** "Vivo", "Xiaomi", … for UI copy. */
    fun manufacturerLabel(): String =
        Build.MANUFACTURER.trim().replaceFirstChar { it.uppercase() }.ifBlank { "your phone" }
}
