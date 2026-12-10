package id.monev.widget.domain.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Looks for a newer release, downloads it and checks it before the system installer is ever opened. One instance
 * lives as long as the process, so a download keeps going while the user moves between screens.
 *
 * A check the user asks for shows its errors; the daily automatic one stays quiet when it fails.
 */
class UpdateManager(
    private val source: ReleaseSource,
    private val fetcher: ApkFetcher,
    private val inspector: ApkInspector,
    private val store: UpdateStore,
    private val installed: InstalledApp,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    private val mutableSettings = MutableStateFlow(UpdateSettings(store.autoCheckEnabled, store.dismissedVersion))
    val settings: StateFlow<UpdateSettings> = mutableSettings.asStateFlow()

    val installedVersionName: String get() = installed.versionName

    private var job: Job? = null
    private var lastAttemptAtMillis = 0L

    init {
        scope.launch { runCatching { fetcher.clearStale(installed.versionName) } }
    }

    private fun initialState(): UpdateState {
        val known = store.knownRelease
        return if (known != null && AppVersion.isNewer(known.versionName, installed.versionName)) {
            UpdateState.Available(known)
        } else {
            UpdateState.Idle
        }
    }

    /** The user asked: always checks, and shows what went wrong. */
    fun checkNow() = launchCheck(silent = false)

    /** At most once a day, only when switched on, and never while a download or a ready file is waiting. */
    fun checkIfDue() {
        if (!mutableSettings.value.autoCheck) return
        val t = now()
        if (t - store.lastCheckedAtMillis < CHECK_INTERVAL_MILLIS) return
        if (t - lastAttemptAtMillis < RETRY_INTERVAL_MILLIS) return
        launchCheck(silent = true)
    }

    private fun launchCheck(silent: Boolean) {
        if (job?.isActive == true) return
        val before = mutableState.value
        if (before is UpdateState.Downloading || before is UpdateState.Ready) return
        lastAttemptAtMillis = now()
        job = scope.launch {
            if (!silent) mutableState.value = UpdateState.Checking
            try {
                val next = when (val lookup = source.latestRelease()) {
                    is ReleaseLookup.Found ->
                        if (AppVersion.isNewer(lookup.release.versionName, installed.versionName)) {
                            store.knownRelease = lookup.release
                            UpdateState.Available(lookup.release)
                        } else {
                            store.knownRelease = null
                            UpdateState.UpToDate
                        }
                    ReleaseLookup.NoRelease -> {
                        store.knownRelease = null
                        UpdateState.UpToDate
                    }
                }
                store.lastCheckedAtMillis = now()
                mutableState.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateException) {
                mutableState.value = if (silent) before else UpdateState.Failed(e.failure)
            }
        }
    }

    /** Downloads the release that is on offer, then reads the file back and compares it with the installed app. */
    fun download() {
        if (job?.isActive == true) return
        val release = when (val s = mutableState.value) {
            is UpdateState.Available -> s.release
            is UpdateState.Failed -> s.release ?: return
            else -> return
        }
        job = scope.launch {
            mutableState.value = UpdateState.Downloading(release, 0L, release.apkSizeBytes)
            try {
                val file = fetcher.fetch(release) { done, total ->
                    mutableState.value = UpdateState.Downloading(release, done, total)
                }
                val problem = UpdateVerifier.problem(inspector.inspect(file), installed)
                if (problem != null) {
                    file.delete()
                    throw UpdateException(problem)
                }
                mutableState.value = UpdateState.Ready(release, file)
            } catch (e: CancellationException) {
                mutableState.value = UpdateState.Available(release)
                throw e
            } catch (e: UpdateException) {
                mutableState.value = UpdateState.Failed(e.failure, release)
            }
        }
    }

    fun cancelDownload() {
        if (mutableState.value is UpdateState.Downloading) job?.cancel()
    }

    /** Hides the dashboard card for the release on offer; the About screen still shows it. */
    fun dismissBanner() {
        val version = when (val s = mutableState.value) {
            is UpdateState.Available -> s.release.versionName
            is UpdateState.Ready -> s.release.versionName
            else -> return
        }
        store.dismissedVersion = version
        mutableSettings.value = mutableSettings.value.copy(dismissedVersion = version)
    }

    fun setAutoCheck(enabled: Boolean) {
        store.autoCheckEnabled = enabled
        mutableSettings.value = mutableSettings.value.copy(autoCheck = enabled)
    }

    companion object {
        const val CHECK_INTERVAL_MILLIS = 24L * 60 * 60 * 1000
        const val RETRY_INTERVAL_MILLIS = 15L * 60 * 1000
    }
}
