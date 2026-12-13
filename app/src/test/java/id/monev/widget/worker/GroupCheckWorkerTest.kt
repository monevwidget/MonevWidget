package id.monev.widget.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import id.monev.widget.data.remote.BuddyCredentials
import id.monev.widget.data.repository.FakeBuddyLocalStore
import id.monev.widget.data.repository.FakeGroupReminderScheduler
import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.FakeThemePreferenceRepository
import id.monev.widget.ui.FakeWidgetUpdater
import id.monev.widget.widget.WidgetDependenciesBridge
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class FakeGroupBuddyRepository(
    private val refreshed: Result<BuddyState>,
) : BuddyRepository {
    var refreshCalls = 0
    override val stateFlow: Flow<BuddyState> = MutableStateFlow(refreshed.getOrDefault(BuddyState()))
    override suspend fun getState(): BuddyState = refreshed.getOrDefault(BuddyState())
    override suspend fun enable(nickname: String) = Result.failure<BuddyProfile>(UnsupportedOperationException())
    override suspend fun refresh(): Result<BuddyState> {
        refreshCalls++
        return refreshed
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
class GroupCheckWorkerTest {

    private lateinit var context: Context
    private lateinit var store: FakeBuddyLocalStore
    private lateinit var scheduler: FakeGroupReminderScheduler
    private val jakarta = ZoneId.of("Asia/Jakarta")
    private val slotTime = ZonedDateTime.of(2026, 12, 10, 19, 30, 0, 0, jakarta)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = FakeBuddyLocalStore().apply {
            storedCredentials = BuddyCredentials("SELF1234", "secret")
            storedNotifyGroupIds = setOf("GR123456")
        }
        scheduler = FakeGroupReminderScheduler()
    }

    @After
    fun tearDown() {
        WidgetDependenciesBridge.reset()
    }

    private fun setupBridge(buddyRepo: BuddyRepository, snapshot: DashboardSnapshot? = null) {
        WidgetDependenciesBridge.configure(
            monevRepository = FakeMonevRepository(initialSnapshot = snapshot),
            themePreferenceRepository = FakeThemePreferenceRepository(),
            reminderScheduler = id.monev.widget.ui.FakeReminderScheduler(),
            widgetUpdater = FakeWidgetUpdater(),
            buddyRepository = buddyRepo,
            buddyStore = store,
            groupReminderScheduler = scheduler,
        )
    }

    @Test
    fun `notifies only for confirmed NOT_FILLED peers and ignores UNKNOWN, self, and repeats`() = runTest {
        val state = BuddyState(
            profile = BuddyProfile("SELF1234", "Raka"),
            groups = listOf(
                BuddyGroup(
                    groupId = "GR123456",
                    name = "Tim Data",
                    ownerHandle = "SELF1234",
                    members = listOf(
                        GroupMember("SELF1234", "Raka", status = FriendStatus.NOT_FILLED, statusDate = "2026-12-10"),
                        GroupMember("PEER2222", "Budi", status = FriendStatus.NOT_FILLED, statusDate = "2026-12-10"),
                        GroupMember("PEER3333", "Citra", status = FriendStatus.UNKNOWN, statusDate = "2026-12-10"),
                    ),
                ),
            ),
            notifyGroupIds = setOf("GR123456"),
        )
        val repo = FakeGroupBuddyRepository(Result.success(state))
        setupBridge(repo)

        val notifications = mutableListOf<Pair<String, String>>()
        val first = GroupCheckWorker.execute(context, nowOverride = slotTime) { title, body ->
            notifications += title to body
        }
        assertEquals(ListenableWorker.Result.success(), first)
        assertEquals(1, repo.refreshCalls)
        assertEquals(1, scheduler.nextCheckCount)
        assertEquals(1, notifications.size)
        assertEquals("1 teman di Tim Data belum absen", notifications[0].first)
        assertTrue(notifications[0].second.contains("Budi"))

        // Second execution in the exact same slot skips cleanly without refreshing again.
        val second = GroupCheckWorker.execute(context, nowOverride = slotTime.plusMinutes(10)) { title, body ->
            notifications += title to body
        }
        assertEquals(ListenableWorker.Result.success(), second)
        assertEquals(1, repo.refreshCalls)
        assertEquals(1, notifications.size)
    }

    @Test
    fun `skips notifications on holiday without touching group network endpoint`() = runTest {
        val holidaySnapshot = DashboardSnapshot(
            profile = ParticipantProfile(
                id = "1",
                fullName = "Raka",
                startDate = "2026-11-16",
                endDate = "2027-05-15",
                participantStatus = "ACTIVE",
            ),
            today = AttendanceDay("2026-12-10", DayStatus.HOLIDAY),
            isTodayHoliday = true,
        )
        val repo = FakeGroupBuddyRepository(Result.success(BuddyState()))
        setupBridge(repo, snapshot = holidaySnapshot)

        val notifications = mutableListOf<Pair<String, String>>()
        val result = GroupCheckWorker.execute(context, nowOverride = slotTime) { title, body ->
            notifications += title to body
        }
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(0, repo.refreshCalls)
        assertTrue(notifications.isEmpty())
    }
}
