package id.monev.widget

import android.app.Application
import id.monev.widget.data.crypto.AndroidKeystoreDeviceSigner
import id.monev.widget.data.crypto.DeviceProofSigner
import id.monev.widget.data.crypto.Ed25519LicenseVerifier
import id.monev.widget.data.local.AndroidPlatformProbe
import id.monev.widget.data.local.AutoSubmitPrefsStore
import id.monev.widget.data.local.BuddyLocalStore
import id.monev.widget.data.local.EncryptedBuddyStore
import id.monev.widget.data.local.EncryptedSessionStore
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.data.local.SharedPrefsAlarmHeartbeatStore
import id.monev.widget.data.local.SharedPrefsReadinessStore
import id.monev.widget.data.local.SessionStore
import id.monev.widget.data.remote.AndroidWebViewCookieSync
import id.monev.widget.data.remote.BuddyApiClient
import id.monev.widget.data.remote.DonationApiClient
import id.monev.widget.data.remote.MonevApiClient
import id.monev.widget.data.remote.SilentWebViewSessionRefresher
import id.monev.widget.data.update.ApkDownloader
import id.monev.widget.data.update.ApkInstaller
import id.monev.widget.data.update.GitHubReleaseSource
import id.monev.widget.data.update.PackageArchiveInspector
import id.monev.widget.data.update.SharedPrefsUpdateStore
import id.monev.widget.data.repository.AutoSubmitRunner
import id.monev.widget.data.repository.BuddyAwareMonevRepository
import id.monev.widget.data.repository.BuddyRepositoryImpl
import id.monev.widget.data.repository.DonationRepositoryImpl
import id.monev.widget.data.repository.MonevRepositoryImpl
import id.monev.widget.data.repository.ThemePreferenceRepositoryImpl
import id.monev.widget.domain.repository.AutoSubmitNotifier
import id.monev.widget.domain.repository.AutoSubmitScheduler
import id.monev.widget.domain.repository.AutoSubmitStore
import id.monev.widget.domain.repository.AutoSubmitUseCase
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.DonationRepository
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.scheduler.GroupReminderScheduler
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.scheduler.WidgetUpdater
import id.monev.widget.domain.update.UpdateManager
import id.monev.widget.domain.usecase.AutoSubmitSchedule
import id.monev.widget.domain.usecase.MonevStatsCalculator
import id.monev.widget.ui.MonevUiDependencies
import id.monev.widget.widget.GlanceWidgetUpdater
import id.monev.widget.widget.WidgetDependenciesBridge
import id.monev.widget.worker.AutoSubmitNotifierImpl
import id.monev.widget.worker.AutoSubmitSchedulerImpl
import id.monev.widget.worker.DailyReminderSchedulerImpl
import id.monev.widget.worker.GroupCheckScheduler
import id.monev.widget.worker.MonevNotificationHelper
import id.monev.widget.worker.ReminderWatchdogWorker
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Application entrypoint wiring lazy dependencies and process-wide widget/worker bridges. */
class MonevApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val okHttpClient: OkHttpClient by lazy {
        MonevApiClient.defaultOkHttpClient()
    }

    private val sessionStore: SessionStore by lazy {
        EncryptedSessionStore(this)
    }

    private val snapshotStore: OfflineSnapshotStore by lazy {
        OfflineSnapshotStore(this)
    }

    private val monevApiClient: MonevApiClient by lazy {
        MonevApiClient(
            sessionStore = sessionStore,
            okHttpClient = okHttpClient,
            cookieSync = AndroidWebViewCookieSync(),
            silentSessionRefresher = SilentWebViewSessionRefresher(this),
        )
    }

    private val statsCalculator: MonevStatsCalculator by lazy {
        MonevStatsCalculator()
    }

    private val coreMonevRepository: MonevRepository by lazy {
        MonevRepositoryImpl(
            apiClient = monevApiClient,
            sessionStore = sessionStore,
            snapshotStore = snapshotStore,
            statsCalculator = statsCalculator,
        )
    }

    /** Every sync through this repository also reports today's status to friends when Tracking Teman is on. */
    val monevRepository: MonevRepository by lazy {
        BuddyAwareMonevRepository(
            delegate = coreMonevRepository,
            buddyRepository = buddyRepository,
        )
    }

    val licenseVerifier: Ed25519LicenseVerifier by lazy {
        Ed25519LicenseVerifier()
    }

    /** The private half of the device key never leaves the Android Keystore, and this signer is its only door. */
    val deviceSigner: DeviceProofSigner by lazy {
        AndroidKeystoreDeviceSigner()
    }

    val themePreferenceRepository: ThemePreferenceRepository by lazy {
        ThemePreferenceRepositoryImpl(
            snapshotStore = snapshotStore,
            licenseVerifier = licenseVerifier,
            deviceSigner = deviceSigner,
            licenseApi = donationApiClient,
        )
    }

    private val donationApiClient: DonationApiClient by lazy {
        DonationApiClient(okHttpClient = okHttpClient)
    }

    val donationRepository: DonationRepository by lazy {
        DonationRepositoryImpl(apiClient = donationApiClient)
    }

    private val buddyStore: BuddyLocalStore by lazy {
        EncryptedBuddyStore(this)
    }

    val groupReminderScheduler: GroupReminderScheduler by lazy {
        GroupCheckScheduler(
            context = this,
            buddyStore = buddyStore,
            zoneProvider = {
                autoSubmitStore.getSettings().zoneId
                    ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                    ?: ZoneId.systemDefault()
            },
        )
    }

    val buddyRepository: BuddyRepository by lazy {
        BuddyRepositoryImpl(
            apiClient = BuddyApiClient(okHttpClient = okHttpClient),
            store = buddyStore,
            themeRepository = themePreferenceRepository,
            deviceSigner = deviceSigner,
            groupReminderScheduler = groupReminderScheduler,
            cachedDashboardProvider = { coreMonevRepository.getCachedSnapshot() },
        )
    }

    val updateManager: UpdateManager by lazy {
        UpdateManager(
            source = GitHubReleaseSource(okHttpClient = okHttpClient),
            fetcher = ApkDownloader(directory = ApkInstaller.directory(this)),
            inspector = PackageArchiveInspector(this),
            store = SharedPrefsUpdateStore(this),
            installed = PackageArchiveInspector.installedApp(this, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong()),
            scope = applicationScope,
        )
    }

    val autoSubmitStore: AutoSubmitStore by lazy {
        AutoSubmitPrefsStore(this)
    }

    val autoSubmitRunner: AutoSubmitUseCase by lazy {
        AutoSubmitRunner(apiClient = monevApiClient, store = autoSubmitStore)
    }

    val autoSubmitScheduler: AutoSubmitScheduler by lazy {
        AutoSubmitSchedulerImpl(context = this, store = autoSubmitStore)
    }

    val autoSubmitNotifier: AutoSubmitNotifier by lazy {
        AutoSubmitNotifierImpl(
            context = this,
            submitTimeProvider = {
                AutoSubmitSchedule.formatTime(AutoSubmitSchedule.submitTime(autoSubmitStore.getSettings()))
            },
        )
    }

    val reminderScheduler: ReminderScheduler by lazy {
        DailyReminderSchedulerImpl(this)
    }

    val widgetUpdater: WidgetUpdater by lazy {
        GlanceWidgetUpdater(this)
    }

    override fun onCreate() {
        super.onCreate()

        WidgetDependenciesBridge.configureProviders(
            monevRepository = { monevRepository },
            themePreferenceRepository = { themePreferenceRepository },
            reminderScheduler = { reminderScheduler },
            widgetUpdater = { widgetUpdater },
            buddyRepository = { buddyRepository },
            buddyStore = { buddyStore },
            groupReminderScheduler = { groupReminderScheduler },
        )

        applicationScope.launch {
            runCatching {
                if (monevRepository.hasValidSession()) {
                    reminderScheduler.scheduleDailyReminder()
                }
            }
            runCatching { ReminderWatchdogWorker.ensureScheduled(this@MonevApplication) }
            // Separate from the block above so a failure there can never skip re-arming (and vice versa).
            // No-op unless the user opted in; re-arms the one-shot alarms after a process restart.
            runCatching { autoSubmitScheduler.scheduleAll() }
            runCatching { groupReminderScheduler.syncSchedule() }
            runCatching { MonevNotificationHelper(this@MonevApplication).createChannelsIfNeeded() }
            runCatching { (autoSubmitNotifier as? AutoSubmitNotifierImpl)?.ensureChannel() }
            // A bound license lives on while the app goes online about once a month, so every process start asks
            // for a renewal when one is due. It reads the stored state first and calls the server only then.
            runCatching { themePreferenceRepository.renewLicenseIfDue() }
        }
    }

    fun createUiDependencies(): MonevUiDependencies =
        MonevUiDependencies(
            monevRepository = monevRepository,
            themeRepository = themePreferenceRepository,
            donationRepository = donationRepository,
            buddyRepository = buddyRepository,
            platformProbe = AndroidPlatformProbe(this),
            readinessStore = SharedPrefsReadinessStore(this),
            alarmHeartbeatStore = SharedPrefsAlarmHeartbeatStore(this),
            autoSubmitStore = autoSubmitStore,
            autoSubmitRunner = autoSubmitRunner,
            autoSubmitScheduler = autoSubmitScheduler,
            reminderScheduler = reminderScheduler,
            widgetUpdater = widgetUpdater,
            updateManager = updateManager,
            ed25519PublicKeyConfigured = licenseVerifier.isKeyConfigured(),
        )
}
