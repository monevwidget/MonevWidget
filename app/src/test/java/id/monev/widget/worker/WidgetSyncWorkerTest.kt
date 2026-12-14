package id.monev.widget.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.FakeReminderScheduler
import id.monev.widget.ui.FakeThemePreferenceRepository
import id.monev.widget.ui.FakeWidgetUpdater
import id.monev.widget.widget.WidgetDependenciesBridge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class FakeWidgetSyncBuddyRepository(
    private val initialState: BuddyState,
) : BuddyRepository {
    var refreshCalls = 0
    override val stateFlow: Flow<BuddyState> = MutableStateFlow(initialState)
    override suspend fun getState(): BuddyState = initialState
    override suspend fun enable(nickname: String) = Result.failure<BuddyProfile>(UnsupportedOperationException())
    override suspend fun refresh(): Result<BuddyState> {
        refreshCalls++
        return Result.success(initialState)
    }
    override suspend fun pushStatus(snapshot: DashboardSnapshot) = Result.success(false)
    override suspend fun pushCurrentTheme(snapshot: DashboardSnapshot?) = Result.success(false)
    override suspend fun createGroup(name: String) = Result.failure<BuddyGroup>(UnsupportedOperationException())
    override suspend fun joinGroup(code: String) = Result.success("")
    override suspend fun leaveGroup(groupId: String) = Result.success(Unit)
    override suspend fun rotateGroupCode(groupId: String) = Result.success("")
    override suspend fun setGroupNotifyEnabled(groupId: String, enabled: Boolean) = Result.success(Unit)
    override suspend fun disable() = Result.success(Unit)
}

@RunWith(RobolectricTestRunner::class)
class WidgetSyncWorkerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("monev_notif_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        WidgetDependenciesBridge.reset()
    }

    @Test
    fun `performQuietSync refreshes monev and buddy caches cancels retries on check in and updates widgets`() = runTest {
        val checkedIn = DashboardSnapshot(
            profile = ParticipantProfile(
                id = "p-1",
                fullName = "Rizki",
                startDate = "2026-11-16",
                endDate = "2027-05-15",
                participantStatus = "ACTIVE",
                provinceCode = "31",
            ),
            today = AttendanceDay(date = "2026-12-14", status = DayStatus.APPROVED),
            hasCheckedInToday = true,
            isFromCache = false,
            currentStreak = 4,
        )
        val monevRepo = FakeMonevRepository(initialSnapshot = checkedIn)
        val buddyRepo = FakeWidgetSyncBuddyRepository(
            BuddyState(profile = BuddyProfile("SELF1234", "Rizki")),
        )
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()
        WidgetDependenciesBridge.configure(
            monevRepository = monevRepo,
            themePreferenceRepository = FakeThemePreferenceRepository(),
            reminderScheduler = scheduler,
            widgetUpdater = widgetUpdater,
            buddyRepository = buddyRepo,
        )

        val updated = WidgetSyncWorker.performQuietSync(context, forceRefresh = false)

        assertTrue(updated)
        assertEquals(false, monevRepo.lastForceRefreshArg)
        assertEquals(1, buddyRepo.refreshCalls)
        assertEquals(1, scheduler.cancelTodayRetriesCount)
        assertEquals(1, widgetUpdater.updateCount)
    }

    @Test
    fun `performQuietSync records session expiry once and still refreshes widgets`() = runTest {
        val monevRepo = FakeMonevRepository(initialSnapshot = null).apply {
            validSession = true
            refreshHandler = { Result.failure(MonevException.SessionExpiredException("expired")) }
        }
        val buddyRepo = FakeWidgetSyncBuddyRepository(BuddyState())
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()
        WidgetDependenciesBridge.configure(
            monevRepository = monevRepo,
            themePreferenceRepository = FakeThemePreferenceRepository(),
            reminderScheduler = scheduler,
            widgetUpdater = widgetUpdater,
            buddyRepository = buddyRepo,
        )

        val updated = WidgetSyncWorker.performQuietSync(context, forceRefresh = true)

        assertTrue(updated)
        assertEquals(true, monevRepo.lastForceRefreshArg)
        assertEquals(0, buddyRepo.refreshCalls)
        assertTrue(MonevNotificationHelper(context).isSessionExpiredNotified())
        assertEquals(1, widgetUpdater.updateCount)
        assertEquals(0, scheduler.cancelTodayRetriesCount)
    }

    @Test
    fun `performQuietSync skips remote sync cleanly when session is absent and buddy is disabled`() = runTest {
        val monevRepo = FakeMonevRepository(initialSnapshot = null).apply { validSession = false }
        val buddyRepo = FakeWidgetSyncBuddyRepository(BuddyState())
        val scheduler = FakeReminderScheduler()
        val widgetUpdater = FakeWidgetUpdater()
        WidgetDependenciesBridge.configure(
            monevRepository = monevRepo,
            themePreferenceRepository = FakeThemePreferenceRepository(),
            reminderScheduler = scheduler,
            widgetUpdater = widgetUpdater,
            buddyRepository = buddyRepo,
        )

        val updated = WidgetSyncWorker.performQuietSync(context, forceRefresh = false)

        assertTrue(updated)
        assertEquals(null, monevRepo.lastForceRefreshArg)
        assertEquals(0, buddyRepo.refreshCalls)
        assertFalse(MonevNotificationHelper(context).isSessionExpiredNotified())
        assertEquals(1, widgetUpdater.updateCount)
    }
}
