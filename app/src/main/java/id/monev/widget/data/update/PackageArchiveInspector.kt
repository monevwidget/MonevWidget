package id.monev.widget.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import id.monev.widget.domain.update.ApkFacts
import id.monev.widget.domain.update.ApkInspector
import id.monev.widget.domain.update.InstalledApp
import id.monev.widget.ui.about.AppSignatureHelper
import java.io.File

/** Lets the system read the downloaded APK, so its package, version and signer come from Android and not from the file name. */
class PackageArchiveInspector(private val context: Context) : ApkInspector {
    override fun inspect(apk: File): ApkFacts? = try {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        @Suppress("DEPRECATION")
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = context.packageManager.getPackageArchiveInfo(apk.path, flags)
        if (info == null) {
            null
        } else {
            val signers: Array<Signature>? = if (modern) {
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                info.signatures
            }
            ApkFacts(
                packageName = info.packageName.orEmpty(),
                versionCode = PackageInfoCompat.getLongVersionCode(info),
                signerSha256 = signers.orEmpty().map { AppSignatureHelper.sha256Fingerprint(it.toByteArray()) }.toSet(),
            )
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        fun installedApp(context: Context, versionName: String, versionCode: Long): InstalledApp = InstalledApp(
            packageName = context.packageName,
            versionName = versionName,
            versionCode = versionCode,
            signerSha256 = AppSignatureHelper.getSigningCertSha256Fingerprints(context).toSet(),
        )
    }
}
