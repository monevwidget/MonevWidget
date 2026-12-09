package id.monev.widget.ui.setup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.util.Locale

/** System screens the setup steps open. Each tries the best target and falls back to the app's own settings page. */
internal object SetupActions {

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        launchFirstThatWorks(context, listOf(intent))
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        } else {
            appDetails(context)
        }
        launchFirstThatWorks(context, listOf(intent))
    }

    /** One-tap system dialog "always allow in background"; the settings list is the fallback. */
    fun requestIgnoreBatteryOptimizations(context: Context) {
        launchFirstThatWorks(
            context,
            listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            ),
        )
    }

    /**
     * Known vendor autostart screens, tried in order. These component names are not part of Android and change
     * between OS versions, so a failure is normal and the app's own settings page is always the final fallback.
     * Transsion (Tecno/Infinix/itel) has no verified screen yet, so it goes straight to the fallback.
     */
    fun openAutostartSettings(context: Context, manufacturer: String) {
        val lower = manufacturer.lowercase(Locale.ROOT)
        val candidates = when {
            "xiaomi" in lower || "redmi" in lower || "poco" in lower -> listOf(
                component("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            )
            "oppo" in lower || "realme" in lower -> listOf(
                component("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                component("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            )
            "oneplus" in lower -> listOf(
                component("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
            )
            "vivo" in lower || "iqoo" in lower -> listOf(
                component("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                component("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            )
            "huawei" in lower || "honor" in lower -> listOf(
                component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            )
            "samsung" in lower -> listOf(
                component("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            )
            else -> emptyList()
        }
        launchFirstThatWorks(context, candidates + appDetails(context))
    }

    private fun component(pkg: String, cls: String): Intent = Intent().setComponent(ComponentName(pkg, cls))

    private fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    private fun launchFirstThatWorks(context: Context, intents: List<Intent>) {
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
                // Not present or not allowed on this device: try the next candidate.
            }
        }
        try {
            context.startActivity(appDetails(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // No settings handler at all; nothing more can be done.
        }
    }
}
