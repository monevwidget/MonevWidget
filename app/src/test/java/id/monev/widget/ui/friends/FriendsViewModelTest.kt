package id.monev.widget.ui.friends

import id.monev.widget.data.repository.RecordingBuddyRepository
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendStatus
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
    var requestResult: Result<Unit> = Result.success(Unit)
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
    override suspend fun pushStatus(snapshot: id.monev.widget.domain.model.DashboardSnapshot): Result<Boolean> =
        Result.success(false)
    override suspend fun sendRequest(code: String): Result<Unit> {
        calls.add("request:$code")
        return requestResult
    }
    override suspend fun respond(fromHandle: String, accept: Boolean): Result<Unit> {
        calls.add("respond:$fromHandle:$accept")
        return Result.success(Unit)
    }
    override suspend fun unlink(handle: String): Result<Unit> {
        calls.add("unlink:$handle")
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
    fun `refreshes friends on start when already enabled`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository(
            BuddyState(
                profile = BuddyProfile("ABCD2345", "Rizki"),
                friends = listOf(Friend("ZZZZ2222", "Dina", FriendStatus.FILLED, "2026-12-09")),
            ),
        )
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()

        assertEquals(listOf("refresh"), buddy.calls)
        assertEquals("Dina", viewModel.uiState.value.buddy.friends.single().nickname)
    }

    @Test
    fun `maps backend error codes to readable Indonesian messages`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository(BuddyState(profile = BuddyProfile("ABCD2345", "Rizki")))
        buddy.requestResult = Result.failure(BuddyApiException(403, "friend_limit_reached", "full"))
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()

        viewModel.addFriend("MN-ZZZZ-2222")
        runCurrent()

        assertTrue(viewModel.uiState.value.message.orEmpty().contains("penuh"))
        assertEquals("Itu kode undanganmu sendiri.", FriendsViewModel.friendlyMessage(BuddyApiException(400, "self_request", "x")))
        assertEquals("pesan asli", FriendsViewModel.friendlyMessage(BuddyApiException(418, "unknown_code", "pesan asli")))
        assertEquals("Terjadi kesalahan.", FriendsViewModel.friendlyMessage(RuntimeException()))
    }

    @Test
    fun `accepting a request refreshes the list and disabling clears the state`() = runTest(dispatcher) {
        val buddy = ScriptedBuddyRepository(BuddyState(profile = BuddyProfile("ABCD2345", "Rizki")))
        val viewModel = FriendsViewModel(buddy, FakeMonevRepository())
        runCurrent()
        buddy.calls.clear()

        viewModel.respond("WWWW5555", accept = true)
        runCurrent()
        assertEquals(listOf("respond:WWWW5555:true", "refresh"), buddy.calls)

        viewModel.disable()
        runCurrent()
        assertFalse(viewModel.uiState.value.buddy.isEnabled)
    }

    @Test
    fun `holiday disables nudging through the cached snapshot`() = runTest(dispatcher) {
        val snapshot = id.monev.widget.domain.model.DashboardSnapshot(
            profile = id.monev.widget.domain.model.ParticipantProfile(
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
}
