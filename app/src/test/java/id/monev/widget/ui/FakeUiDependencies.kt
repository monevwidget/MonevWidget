package id.monev.widget.ui

import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.LicensePayload
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationRepository
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.LicenseRenewalOutcome
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.scheduler.WidgetUpdater
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class FakeMonevRepository(
    initialSnapshot: DashboardSnapshot? = null,
    private val userHash: String? = "a".repeat(64),
) : MonevRepository {
    private val _snapshotFlow = MutableStateFlow(initialSnapshot)
    override val snapshotFlow: Flow<DashboardSnapshot?> = _snapshotFlow.asStateFlow()

    var cachedSnapshot: DashboardSnapshot? = initialSnapshot
    var refreshHandler: suspend (Boolean) -> Result<DashboardSnapshot> = {
        val current = cachedSnapshot
        if (current != null) {
            Result.success(current)
        } else {
            Result.failure(IllegalStateException("No snapshot configured"))
        }
    }
    var lastForceRefreshArg: Boolean? = null
    var clearSessionCalled: Boolean = false
    var validSession: Boolean = true

    override suspend fun getCachedSnapshot(): DashboardSnapshot? = cachedSnapshot

    override suspend fun refreshSnapshot(forceRefresh: Boolean): Result<DashboardSnapshot> {
        lastForceRefreshArg = forceRefresh
        val result = refreshHandler(forceRefresh)
        result.onSuccess {
            cachedSnapshot = it
            _snapshotFlow.value = it
        }
        return result
    }

    override suspend fun saveAuthSession(
        accessToken: String,
        cookieHeader: String,
        userAgent: String,
    ) {
        validSession = true
    }

    override suspend fun hasValidSession(): Boolean = validSession

    override suspend fun clearSession() {
        clearSessionCalled = true
        validSession = false
        cachedSnapshot = null
        _snapshotFlow.value = null
    }

    override suspend fun getParticipantUserHash(): String? = userHash
}

internal class FakeThemePreferenceRepository(
    initialPreferences: ThemePreferences = ThemePreferences(),
) : ThemePreferenceRepository {
    private val _preferencesFlow = MutableStateFlow(initialPreferences)
    override val preferencesFlow: Flow<ThemePreferences> = _preferencesFlow.asStateFlow()

    var selectedThemeCalls: MutableList<String> = mutableListOf()
    var verifyHandler: suspend (String, String) -> Result<LicensePayload> = { licenseToken, expectedUserHash ->
        // Legacy Rp5.000 payload on purpose: the bundle must still unlock everything.
        val payload = LicensePayload(
            userHash = expectedUserHash,
            tier = "esteh_5k",
            unlockedThemes = listOf("moci"),
            issuedAt = "2026-12-08T13:45:00Z",
        )
        _preferencesFlow.value = _preferencesFlow.value.copy(
            unlockedThemeIds = _preferencesFlow.value.unlockedThemeIds + ThemeCatalog.paidThemeIds,
            licenseToken = licenseToken,
            licensedUserHash = expectedUserHash,
        )
        Result.success(payload)
    }

    fun emitPreferences(prefs: ThemePreferences) {
        _preferencesFlow.value = prefs
    }

    override suspend fun getPreferences(): ThemePreferences = _preferencesFlow.value

    override suspend fun selectTheme(themeId: String): Result<Unit> {
        selectedThemeCalls.add(themeId)
        val current = _preferencesFlow.value
        val pack = ThemeCatalog.findById(themeId)
            ?: return Result.failure(IllegalArgumentException("Unknown theme $themeId"))
        if (!current.isUnlocked(pack)) {
            return Result.failure(IllegalStateException("Theme $themeId is locked"))
        }
        _preferencesFlow.value = current.copy(activeThemeId = themeId)
        return Result.success(Unit)
    }

    override suspend fun verifyAndSaveLicense(
        licenseToken: String,
        expectedUserHash: String,
    ): Result<LicensePayload> = verifyHandler(licenseToken, expectedUserHash)

    /** The public point a test wants this phone to have. Null means the phone cannot make a key. */
    var deviceKey: String? = null
    var renewOutcome: LicenseRenewalOutcome = LicenseRenewalOutcome.NotNeeded
    var renewCalls: Int = 0
    var restoreHandler: suspend (String, String) -> Result<LicensePayload> = { _, _ ->
        Result.failure(IllegalStateException("Not stubbed"))
    }

    override suspend fun devicePublicKey(): String? = deviceKey

    override suspend fun renewLicenseIfDue(): Result<LicenseRenewalOutcome> {
        renewCalls++
        return Result.success(renewOutcome)
    }

    override suspend fun restoreLicense(reference: String, userHash: String): Result<LicensePayload> =
        restoreHandler(reference, userHash)

    override suspend fun clearUnlockedThemes() {
        _preferencesFlow.value = ThemePreferences()
    }
}

internal class FakeDonationRepository : DonationRepository {
    var createCalls: MutableList<Pair<String, ThemeTier>> = mutableListOf()
    /** The device key sent with each order, in order, so a test can see what the server was given. */
    val createDeviceKeys: MutableList<String?> = mutableListOf()
    var createResult: Result<DonationOrder> = Result.failure(IllegalStateException("Not stubbed"))
    val statusQueue: ArrayDeque<Result<DonationStatusResult>> = ArrayDeque()

    override suspend fun createDonation(userHash: String, tier: ThemeTier): Result<DonationOrder> {
        createCalls.add(userHash to tier)
        return createResult
    }

    override suspend fun createDonation(userHash: String, tier: ThemeTier, deviceKey: String?): Result<DonationOrder> {
        createDeviceKeys.add(deviceKey)
        return createDonation(userHash, tier)
    }

    override suspend fun checkDonationStatus(transactionId: String): Result<DonationStatusResult> {
        return if (statusQueue.isNotEmpty()) {
            statusQueue.removeFirst()
        } else {
            Result.failure(IllegalStateException("No status queued"))
        }
    }
}

internal class FakeReminderScheduler(
    var exactAlarmsAllowed: Boolean = true,
) : ReminderScheduler {
    var dailyReminderScheduledCount: Int = 0
    var cancelTodayRetriesCount: Int = 0
    var rescheduleAllCount: Int = 0
    val hourlyRetriesScheduled: MutableList<Int> = mutableListOf()

    override fun scheduleDailyReminder() {
        dailyReminderScheduledCount++
    }

    override fun scheduleNextHourlyRetry(hour: Int) {
        hourlyRetriesScheduled.add(hour)
    }

    override fun cancelTodayRetries() {
        cancelTodayRetriesCount++
    }

    override fun rescheduleAll() {
        rescheduleAllCount++
    }

    override fun canScheduleExactAlarms(): Boolean = exactAlarmsAllowed
}

internal class FakeWidgetUpdater : WidgetUpdater {
    var updateCount: Int = 0

    override suspend fun updateAllWidgets() {
        updateCount++
    }
}
