package id.monev.widget.domain.update

import java.io.File

/** One published release that carries an APK for this app. */
data class AppRelease(
    val tag: String,
    val versionName: String,
    val notes: String,
    val pageUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    /** Lower-case hex SHA-256 that GitHub reports for the asset; null for releases published before it did. */
    val apkSha256: String?,
)

sealed interface ReleaseLookup {
    data class Found(val release: AppRelease) : ReleaseLookup

    /** The repository has no published release yet, or none with an APK for this app. */
    data object NoRelease : ReleaseLookup
}

/** Why a check or a download stopped. Each one has its own plain-language message in the UI. */
enum class UpdateFailure {
    OFFLINE,
    RATE_LIMITED,
    SERVER,
    UNTRUSTED_URL,
    DOWNLOAD,
    DISK_FULL,
    CORRUPT,
    WRONG_APP,
    WRONG_SIGNER,
    NOT_NEWER,
}

class UpdateException(val failure: UpdateFailure, cause: Throwable? = null) : Exception(failure.name, cause)

/** What the running app looks like to the verifier: who it is, how new it is and who signed it. */
data class InstalledApp(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    /** SHA-256 fingerprints of the signing certificates, including earlier ones after a key rotation. */
    val signerSha256: Set<String>,
)

/** What the system reads out of a downloaded APK file. */
data class ApkFacts(
    val packageName: String,
    val versionCode: Long,
    val signerSha256: Set<String>,
)

interface ReleaseSource {
    /** The newest published release; throws [UpdateException] when it cannot be read. */
    suspend fun latestRelease(): ReleaseLookup
}

interface ApkFetcher {
    /** Downloads and integrity-checks the release APK; throws [UpdateException]. [onProgress] gets bytes done and total (0 if unknown). */
    suspend fun fetch(release: AppRelease, onProgress: (Long, Long) -> Unit): File

    /** Removes partial downloads and APKs that are not newer than [installedVersionName]. */
    fun clearStale(installedVersionName: String)
}

interface ApkInspector {
    /** Reads package name, version code and signers from the file, or null when it is not a readable APK. */
    fun inspect(apk: File): ApkFacts?
}

interface UpdateStore {
    var autoCheckEnabled: Boolean
    var lastCheckedAtMillis: Long

    /** The version whose dashboard card the user dismissed. */
    var dismissedVersion: String?

    /** The newest release seen by the last check, so the card is there again after the app restarts. */
    var knownRelease: AppRelease?
}

data class UpdateSettings(val autoCheck: Boolean, val dismissedVersion: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val downloadedBytes: Long, val totalBytes: Long) : UpdateState
    data class Ready(val release: AppRelease, val apk: File) : UpdateState
    data class Failed(val failure: UpdateFailure, val release: AppRelease? = null) : UpdateState
}

/** The checks that decide whether a downloaded file may be handed to the system installer. */
object UpdateVerifier {
    fun problem(facts: ApkFacts?, installed: InstalledApp): UpdateFailure? = when {
        facts == null -> UpdateFailure.CORRUPT
        facts.packageName != installed.packageName -> UpdateFailure.WRONG_APP
        facts.versionCode <= installed.versionCode -> UpdateFailure.NOT_NEWER
        facts.signerSha256.none { it in installed.signerSha256 } -> UpdateFailure.WRONG_SIGNER
        else -> null
    }
}
