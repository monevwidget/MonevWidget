package id.monev.widget.ui.friends

import id.monev.widget.data.repository.RecordingBuddyRepository
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class ScriptedBuddyRepository(initial: BuddyState = BuddyState()) : BuddyRepository {
    val state = MutableStateFlow(initial)
    override val stateFlow: Flow<BuddyState> = state
    var enableResult: Result<BuddyProfile> = Result.success(BuddyProfile("ABCD2345", "Rizki"))
    var createResult: Result<BuddyGroup> = Result.success(
        BuddyGroup("GR123456", "Tim Data", "ABCD2345"),
    )
    var joinResult: Result<String> = Result.success("GR123456")
    var rotateResult: Result<String> = Result.success("NEW67890")
    val calls = mutableListOf<String>()

    override suspend fun getState(): BuddyState = state.value
    override suspend fun enable(nickname: String): Result<BuddyProfile> {
        calls.add("enable:$nickname")
        enableResult.onSuccess { state.value = BuddyState(profile = it) }
        return enableResult
    }
    override suspend fun refresh(): Result<BuddyState> {
        calls.add("refresh")
        return Result.success(state.value)
    }
    override suspend fun pushStatus(snapshot: DashboardSnapshot): Result<Boolean> = Result.success(false)
    override suspend fun pushCurrentTheme(snapshot: DashboardSnapshot?): Result<Boolean> = Result.success(false)
    override suspend fun createGroup(name: String): Result<BuddyGroup> {
        calls.add("create:$name")
        return createResult
    }
    override suspend fun joinGroup(code: String): Result<String> {
        calls.add("join:$code")
        return joinResult
    }
    override suspend fun leaveGroup(groupId: String): Result<Unit> {
        calls.add("leave:$groupId")
        return Result.success(Unit)
    }
    override suspend fun rotateGroupCode(groupId: String): Result<String> {
        calls.add("rotate:$groupId")
        return rotateResult
    }
    override suspend fun setGroupNotifyEnabled(groupId: String, enabled: Boolean): Result<Unit> {
        calls.add("notify:$groupId:$enabled")
        return Result.success(Unit)
    }
    override suspend fun disable(): Result<Unit> {
        calls.add("disable")
        state.value = BuddyState()
        return Result.success(Unit)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FriendsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    @Test
    fun `starts off and does not touch the network until the user enables it`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository()
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()

        assertFalse(viewModel.uiState.value.buddy.isEnabled)
        assertTrue(buddy.calls.isEmpty())
    }

    @Test
    fun `enable shows a confirmation and exposes the profile`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository()
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()

        viewModel.enable("Rizki")
        runCurrent()

        assertEquals(listOf("enable:Rizki"), buddy.calls)
        assertTrue(viewModel.uiState.value.buddy.isEnabled)
        assertNotNull(viewModel.uiState.value.message)
        assertFalse(viewModel.uiState.value.isWorking)
        viewModel.clearMessage()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `refreshes groups on start when already enabled`() = runTest(dispatcher) {
        val group = BuddyGroup(
            groupId = "GR123456",
            name = "Tim Data",
            ownerHandle = "ABCD2345",
            members = listOf(GroupMember("ZZZZ2222", "Dina", themeId = "moci", status = FriendStatus.FILLED, statusDate = "2026-12-09")),
        )
        val buddy = ScriptedBuddyRepository(
            BuddyState(
                profile = BuddyProfile("ABCD2345", "Rizki"),
                groups = listOf(group),
            ),
        )
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()

        assertEquals(listOf("refresh"), buddy.calls)
        assertEquals("Dina", viewModel.uiState.value.buddy.groups.single().members.single().nickname)
    }

    @Test
    fun `maps backend group error codes to readable Indonesian messages`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository(BuddyState(profile = BuddyProfile("ABCD2345", "Rizki")))
        buddy.joinResult = Result.failure(BuddyApiException(403, "group_full", "full"))
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()

        viewModel.joinGroup("GR-ZZZZ-2222")
        runCurrent()

        assertTrue(viewModel.uiState.value.message.orEmpty().contains("penuh"))
        assertEquals("Kode grup tidak ditemukan.", FriendsViewModel.friendlyMessage(BuddyApiException(404, "group_not_found", "x")))
        assertEquals("pesan asli", FriendsViewModel.friendlyMessage(BuddyApiException(418, "unknown_code", "pesan asli")))
        assertEquals("Terjadi kesalahan.", FriendsViewModel.friendlyMessage(RuntimeException()))
    }

    @Test
    fun `group actions forward cleanly and disabling clears the state`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository(BuddyState(profile = BuddyProfile("ABCD2345", "Rizki")))
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()
        buddy.calls.clear()

        viewModel.createGroup("Tim A")
        runCurrent()
        viewModel.rotateGroupCode("GR123456")
        runCurrent()
        viewModel.setGroupNotifyEnabled("GR123456", true)
        runCurrent()
        viewModel.leaveGroup("GR123456")
        runCurrent()
        viewModel.disable()
        runCurrent()

        assertEquals(
            listOf(
                "create:Tim A",
                "rotate:GR123456",
                "notify:GR123456:true",
                "leave:GR123456",
                "disable",
            ),
            buddy.calls,
        )
        assertFalse(viewModel.uiState.value.buddy.isEnabled)
    }

    @Test
    fun `holiday disables nudging through the cached snapshot`() = runTest(dispatcher) {
        val snapshot = DashboardSnapshot(
            profile = ParticipantProfile(
                id = "1",
                fullName = "P",
                startDate = "2026-11-16",
                endDate = "2027-05-15",
                participantStatus = "ACTIVE",
                provinceCode = "73",
            ),
            isTodayHoliday = true,
        )
        val viewModel = FriendsViewModel(RecordingBuddyRepository(), FakeMonevRepository(initialSnapshot = snapshot))
        runCurrent()

        assertFalse(viewModel.uiState.value.isWorkDay)
        assertEquals("Asia/Makassar", viewModel.uiState.value.zoneId.id)
    }

    @Test
    fun `refreshIfDue respects cooldown and syncOwnAttendance updates own status before refreshing groups`() = runTest(dispatcher) {
        var nowMillis = 500_000L
        val snapshot = DashboardSnapshot(
            profile = ParticipantProfile(
                id = "1",
                fullName = "P",
                startDate = "2026-11-16",
                endDate = "2027-05-15",
                participantStatus = "ACTIVE",
                provinceCode = "31",
            ),
            hasCheckedInToday = true,
        )
        val monevRepo = FakeMonevRepository(initialSnapshot = snapshot)
        val buddy = ScriptedBuddyRepository(
            BuddyState(profile = BuddyProfile("ABCD2345", "Rizki")),
        )
        val viewModel = FriendsViewModel(buddy, monevRepo, clockMillis = { nowMillis })
        runCurrent()
        assertEquals(listOf("refresh"), buddy.calls)
        assertFalse(viewModel.uiState.value.isRefreshing)
        assertFalse(viewModel.uiState.value.isWorking)

        // Opening Tracking Grup within 15s skips duplicate sync.
        nowMillis += 4_000L
        viewModel.refreshIfDue()
        runCurrent()
        assertEquals(listOf("refresh"), buddy.calls)
        assertNull(monevRepo.lastForceRefreshArg)

        // Returning after cooldown triggers both stale own attendance sync and group refresh.
        nowMillis += FriendsViewModel.DEFAULT_AUTO_REFRESH_INTERVAL_MILLIS
        viewModel.refreshIfDue()
        runCurrent()
        assertEquals(listOf("refresh", "refresh"), buddy.calls)
        assertEquals(false, monevRepo.lastForceRefreshArg)
        assertFalse(viewModel.uiState.value.isRefreshing)
        assertFalse(viewModel.uiState.value.isWorking)
    }
}
