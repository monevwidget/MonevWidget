package id.monev.widget.ui.dashboard

import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.FakeReminderScheduler
import id.monev.widget.ui.FakeThemePreferenceRepository
import id.monev.widget.ui.FakeWidgetUpdater
import id.monev.widget.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun sampleSnapshot(
        hasCheckedInToday: Boolean = false,
        isTodayHoliday: Boolean = false,
        todayStatus: DayStatus = DayStatus.NOT_FILLED,
        sessionExpired: Boolean = false,
    ): DashboardSnapshot {
        return DashboardSnapshot(
            profile = ParticipantProfile(
                id = "p-1",
                fullName = "Siti Aminah",
                companyName = "PT Maju Bersama",
                positionName = "Android Developer Intern",
                startDate = "2026-09-01",
                endDate = "2026-12-31",
                participantStatus = "ACTIVE",
            ),
            today = AttendanceDay(
                date = "2026-12-08",
                status = todayStatus,
            ),
            hasCheckedInToday = hasCheckedInToday,
            isTodayHoliday = isTodayHoliday,
            progressPercent = 75f,
            completedDays = 72,
            totalInternshipDays = 96,
            remainingDays = 24,
            currentStreak = 10,
            recentDays = listOf(
                AttendanceDay(date = "2026-12-02", status = DayStatus.APPROVED),
                AttendanceDay(date = "2026-12-08", status = todayStatus),
            ),
            lastSyncedEpochMillis = 1_765_200_000_000L,
            sessionExpired = sessionExpired,
        )
    }

    @Test
    fun `initial load observes snapshot and active theme`() = runTest {
        val snapshot = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.APPROVED)
        val monevRepo = FakeMonevRepository(initialSnapshot = snapshot)
        val themeRepo = FakeThemePreferenceRepository(
            ThemePreferences(
                activeThemeId = "moci",
                unlockedThemeIds = setOf("default_cat", "moci"),
            ),
        )
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = DashboardViewModel(monevRepo, themeRepo, scheduler, widgetUpdater)
        val state = viewModel.uiState.value

        assertFalse(state.isLoading)
        assertEquals(snapshot, state.snapshot)
        assertEquals("moci", state.activeTheme.id)
        assertEquals(DashboardBannerKind.CHECKED_IN, state.bannerKind)
        assertEquals(1, scheduler.cancelTodayRetriesCount)
        assertEquals(1, widgetUpdater.updateCount)
    }

    @Test
    fun `refresh forceRefresh true updates widgets and preserves false on initial load`() = runTest {
        val initial = sampleSnapshot(hasCheckedInToday = false, todayStatus = DayStatus.NOT_FILLED)
        val updated = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.APPROVED)
        val monevRepo = FakeMonevRepository(initialSnapshot = initial)
        val themeRepo = FakeThemePreferenceRepository()
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = DashboardViewModel(monevRepo, themeRepo, scheduler, widgetUpdater)
        assertEquals(false, monevRepo.lastForceRefreshArg)
        assertEquals(DashboardBannerKind.ABSENT_OR_NOT_FILLED, viewModel.uiState.value.bannerKind)

        monevRepo.refreshHandler = { Result.success(updated) }
        viewModel.refresh(forceRefresh = true)

        assertEquals(true, monevRepo.lastForceRefreshArg)
        assertEquals(DashboardBannerKind.CHECKED_IN, viewModel.uiState.value.bannerKind)
        assertEquals(2, widgetUpdater.updateCount)
        assertEquals(1, scheduler.cancelTodayRetriesCount)
    }

    @Test
    fun `session expired error sets sessionExpired flag and keeps cached snapshot`() = runTest {
        val cached = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.APPROVED)
        val monevRepo = FakeMonevRepository(initialSnapshot = cached)
        val themeRepo = FakeThemePreferenceRepository()
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = DashboardViewModel(monevRepo, themeRepo, scheduler, widgetUpdater)
        monevRepo.refreshHandler = {
            Result.failure(MonevException.SessionExpiredException("Sesi berakhir"))
        }

        viewModel.refresh(forceRefresh = true)
        val state = viewModel.uiState.value

        assertTrue(state.sessionExpired)
        assertEquals(DashboardBannerKind.SESSION_EXPIRED, state.bannerKind)
        assertEquals("Sesi berakhir", state.errorMessage)
        assertNotNull(state.snapshot)
    }

    @Test
    fun `network unavailable error preserves cached snapshot without marking session expired`() = runTest {
        val cached = sampleSnapshot(hasCheckedInToday = false, todayStatus = DayStatus.NOT_FILLED)
        val monevRepo = FakeMonevRepository(initialSnapshot = cached)
        val themeRepo = FakeThemePreferenceRepository()
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = DashboardViewModel(monevRepo, themeRepo, scheduler, widgetUpdater)
        monevRepo.refreshHandler = {
            Result.failure(MonevException.NetworkUnavailableException("Offline"))
        }

        viewModel.refresh(forceRefresh = true)
        val state = viewModel.uiState.value

        assertFalse(state.sessionExpired)
        assertEquals("Offline", state.errorMessage)
        assertEquals(cached, state.snapshot)

        viewModel.dismissError()
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `recheckPlatformPermissions refreshes exact alarm capability`() = runTest {
        val monevRepo = FakeMonevRepository(initialSnapshot = sampleSnapshot())
        val themeRepo = FakeThemePreferenceRepository()
        val scheduler = FakeReminderScheduler(exactAlarmsAllowed = false)
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = DashboardViewModel(monevRepo, themeRepo, scheduler, widgetUpdater)
        assertFalse(viewModel.uiState.value.canScheduleExactAlarms)

        scheduler.exactAlarmsAllowed = true
        viewModel.recheckPlatformPermissions()
        assertTrue(viewModel.uiState.value.canScheduleExactAlarms)
    }

    @Test
    fun `resolveBannerKind prioritizes sessionExpired holiday revision checkedIn and notFilled`() {
        assertEquals(
            DashboardBannerKind.SESSION_EXPIRED,
            resolveBannerKind(
                snapshot = sampleSnapshot(hasCheckedInToday = true, sessionExpired = true),
                sessionExpired = false,
            ),
        )
        assertEquals(
            DashboardBannerKind.HOLIDAY,
            resolveBannerKind(
                snapshot = sampleSnapshot(isTodayHoliday = true, todayStatus = DayStatus.HOLIDAY),
                sessionExpired = false,
            ),
        )
        assertEquals(
            DashboardBannerKind.NEEDS_REVISION,
            resolveBannerKind(
                snapshot = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.NEEDS_REVISION),
                sessionExpired = false,
            ),
        )
        assertEquals(
            DashboardBannerKind.CHECKED_IN,
            resolveBannerKind(
                snapshot = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.APPROVED),
                sessionExpired = false,
            ),
        )
        assertEquals(
            DashboardBannerKind.ABSENT_OR_NOT_FILLED,
            resolveBannerKind(
                snapshot = sampleSnapshot(hasCheckedInToday = false, todayStatus = DayStatus.NOT_FILLED),
                sessionExpired = false,
            ),
        )
    }

    @Test
    fun `refresh does not cancelTodayRetries when hasCheckedInToday is true and today needs revision`() = runTest {
        val revisionSnapshot = sampleSnapshot(
            hasCheckedInToday = true,
            isTodayHoliday = false,
            todayStatus = DayStatus.NEEDS_REVISION,
        )
        val monevRepo = FakeMonevRepository(initialSnapshot = revisionSnapshot)
        val themeRepo = FakeThemePreferenceRepository()
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = DashboardViewModel(monevRepo, themeRepo, scheduler, widgetUpdater)
        viewModel.refresh(forceRefresh = true)

        assertEquals(DashboardBannerKind.NEEDS_REVISION, viewModel.uiState.value.bannerKind)
        assertEquals(0, scheduler.cancelTodayRetriesCount)
        assertEquals(2, widgetUpdater.updateCount)
    }

    @Test
    fun `refreshIfStale respects cooldown unless portal opened or window elapsed`() = runTest {
        var nowMillis = 1_000_000L
        val stale = sampleSnapshot(hasCheckedInToday = false, todayStatus = DayStatus.NOT_FILLED)
        val updated = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.APPROVED)
        val monevRepo = FakeMonevRepository(initialSnapshot = stale)
        var refreshCalls = 0
        monevRepo.refreshHandler = {
            refreshCalls++
            if (refreshCalls == 1) Result.success(stale) else Result.success(updated)
        }
        val viewModel = DashboardViewModel(
            monevRepository = monevRepo,
            themeRepository = FakeThemePreferenceRepository(),
            reminderScheduler = FakeReminderScheduler(),
            widgetUpdater = FakeWidgetUpdater(),
            clockMillis = { nowMillis },
        )
        assertEquals(1, refreshCalls)

        // Immediate ON_RESUME right after launch does not trigger a duplicate sync.
        nowMillis += 3_000L
        viewModel.refreshIfStale()
        assertEquals(1, refreshCalls)

        // Returning from Chrome portal forces an immediate fresh sync even inside cooldown.
        viewModel.markPortalOpened()
        viewModel.refreshIfStale()
        assertEquals(2, refreshCalls)
        assertEquals(true, monevRepo.lastForceRefreshArg)
        assertEquals(DashboardBannerKind.CHECKED_IN, viewModel.uiState.value.bannerKind)

        // Subsequent resume after >= 15s triggers another sync cleanly.
        nowMillis += DashboardViewModel.DEFAULT_RESUME_REFRESH_INTERVAL_MILLIS
        viewModel.refreshIfStale()
        assertEquals(3, refreshCalls)
    }
}
