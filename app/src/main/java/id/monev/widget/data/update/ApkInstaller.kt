package id.monev.widget.data.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/** Hands a verified APK to the system installer; the user still confirms there. */
object ApkInstaller {
    enum class Outcome { OPENED, NEEDS_PERMISSION, FAILED }

    /** Where downloads go; the file provider in the manifest exposes exactly this folder. */
    fun directory(context: Context): File = File(context.cacheDir, "updates")

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Opens the installer, or Android's "install unknown apps" switch for this app when that is still off. */
    fun open(context: Context, apk: File): Outcome {
        if (!canInstall(context)) {
            return launch(context, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                .let { if (it) Outcome.NEEDS_PERMISSION else Outcome.FAILED }
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
            // INSTALL_PACKAGE goes to the system installer only; a plain VIEW of an APK also offers every archive or
            // file manager app on the phone, and the user could pick the wrong one.
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (launch(context, intent)) Outcome.OPENED else Outcome.FAILED
        } catch (_: IllegalArgumentException) {
            Outcome.FAILED
        }
    }

    private fun launch(context: Context, intent: Intent): Boolean {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
