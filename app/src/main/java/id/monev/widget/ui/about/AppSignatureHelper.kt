package id.monev.widget.ui.about

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.security.MessageDigest

/** Reads the APK's own signing certificate(s) and formats SHA-256 fingerprints for anti-scam checks. */
object AppSignatureHelper {
    fun getSigningCertSha256Fingerprints(context: Context): List<String> {
        return try {
            val packageManager = context.packageManager
            val packageName = context.packageName
            val rawSignatures: Array<out Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val packageInfo = packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                val signingInfo = packageInfo.signingInfo ?: return emptyList()
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                val packageInfo = packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNATURES,
                )
                @Suppress("DEPRECATION")
                packageInfo.signatures
            }
            rawSignatures.orEmpty().map { sha256Fingerprint(it.toByteArray()) }.distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun sha256Fingerprint(certBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
        return formatFingerprint(digest)
    }

    internal fun formatFingerprint(digest: ByteArray): String =
        digest.joinToString(":") { byte -> "%02X".format(byte) }
}
