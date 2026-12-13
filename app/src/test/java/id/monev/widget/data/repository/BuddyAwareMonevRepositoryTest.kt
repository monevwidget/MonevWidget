package id.monev.widget.data.repository

import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.ui.FakeMonevRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class RecordingBuddyRepository(
    var pushHandler: suspend (DashboardSnapshot) -> Result<Boolean> = { Result.success(true) },
) : BuddyRepository {
    val pushed = mutableListOf<DashboardSnapshot>()
    var themePushedCount = 0
    private val _state = MutableStateFlow(BuddyState())
    override val stateFlow: Flow<BuddyState> = _state

    override suspend fun getState(): BuddyState = _state.value
    override suspend fun enable(nickname: String): Result<BuddyProfile> = Result.failure(UnsupportedOperationException())
    override suspend fun refresh(): Result<BuddyState> = Result.success(_state.value)
    override suspend fun pushStatus(snapshot: DashboardSnapshot): Result<Boolean> {
        pushed.add(snapshot)
        return pushHandler(snapshot)
    }
    override suspend fun pushCurrentTheme(snapshot: DashboardSnapshot?): Result<Boolean> {
        themePushedCount++
        return Result.success(true)
    }
    override suspend fun createGroup(name: String): Result<BuddyGroup> = Result.failure(UnsupportedOperationException())
    override suspend fun joinGroup(code: String): Result<String> = Result.success("ABCD2345")
    override suspend fun leaveGroup(groupId: String): Result<Unit> = Result.success(Unit)
    override suspend fun rotateGroupCode(groupId: String): Result<String> = Result.success("EFGH6789")
    override suspend fun setGroupNotifyEnabled(groupId: String, enabled: Boolean): Result<Unit> = Result.success(Unit)
    override suspend fun disable(): Result<Unit> = Result.success(Unit)
}

class BuddyAwareMonevRepositoryTest {

    private val snapshot = DashboardSnapshot(
        profile = ParticipantProfile(
            id = "1",
            fullName = "Peserta",
            startDate = "2026-11-16",
            endDate = "2027-05-15",
            participantStatus = "ACTIVE",
        ),
    )

    @Test
    fun `reports status after a successful sync and returns the same result`() = runTest {
        val core = FakeMonevRepository(initialSnapshot = snapshot)
        val buddy = RecordingBuddyRepository()
        val repository = BuddyAwareMonevRepository(core, buddy)

        val result = repository.refreshSnapshot(forceRefresh = true)

        assertEquals(snapshot, result.getOrNull())
        assertEquals(listOf(snapshot), buddy.pushed)
        assertEquals(true, core.lastForceRefreshArg)
    }

    @Test
    fun `does not report anything when the sync failed`() = runTest {
        val core = FakeMonevRepository()
        val buddy = RecordingBuddyRepository()

        val result = BuddyAwareMonevRepository(core, buddy).refreshSnapshot()

        assertTrue(result.isFailure)
        assertTrue(buddy.pushed.isEmpty())
    }

    @Test
    fun `a failing or crashing push never turns a good sync into a failure`() = runTest {
        val core = FakeMonevRepository(initialSnapshot = snapshot)

        val failing = RecordingBuddyRepository { Result.failure(IllegalStateException("boom")) }
        assertTrue(BuddyAwareMonevRepository(core, failing).refreshSnapshot().isSuccess)

        val throwing = RecordingBuddyRepository { throw IllegalStateException("crash") }
        assertTrue(BuddyAwareMonevRepository(core, throwing).refreshSnapshot().isSuccess)
    }

    @Test
    fun `a slow push is cut off by the timeout`() = runTest {
        val core = FakeMonevRepository(initialSnapshot = snapshot)
        val slow = RecordingBuddyRepository {
            delay(60_000)
            Result.success(true)
        }

        val result = BuddyAwareMonevRepository(core, slow, pushTimeoutMillis = 1_000L).refreshSnapshot()

        assertTrue(result.isSuccess)
        assertEquals(1, slow.pushed.size)
    }

    @Test
    fun `a broken local store only switches the feature off and never breaks the core repository`() = runTest {
        // Simulates a Keystore that throws on every read, like a corrupted master key.
        val brokenStore = object : id.monev.widget.data.local.BuddyLocalStore {
            private fun boom(): Nothing = throw java.security.ProviderException("Keystore is broken")
            override fun getCredentials() = boom()
            override fun saveCredentials(credentials: id.monev.widget.data.remote.BuddyCredentials) = boom()
            override fun getLastPushed() = boom()
            override fun saveLastPushed(payload: id.monev.widget.domain.usecase.BuddyStatusPayload?) = boom()
            override fun getCachedState() = boom()
            override fun saveCachedState(state: BuddyState) = boom()
            override fun getNotifyGroupIds() = boom()
            override fun saveNotifyGroupIds(groupIds: Set<String>) = boom()
            override fun getLastGroupAlertSlot() = boom()
            override fun saveLastGroupAlertSlot(slot: String?) = boom()
            override fun clear() = boom()
        }
        val buddy = BuddyRepositoryImpl(
            apiClient = id.monev.widget.data.remote.BuddyApiClient(baseUrl = "http://localhost:1/"),
            store = brokenStore,
            themeRepository = id.monev.widget.ui.FakeThemePreferenceRepository(),
        )
        val core = FakeMonevRepository(initialSnapshot = snapshot)

        // Construction already succeeded above; the sync must too, with nothing sent anywhere.
        val result = BuddyAwareMonevRepository(core, buddy).refreshSnapshot(forceRefresh = true)

        assertTrue(result.isSuccess)
        assertEquals(snapshot, result.getOrNull())
        assertTrue(!buddy.getState().isEnabled)
    }

    @Test
    fun `other repository calls are delegated untouched`() = runTest {
        val core = FakeMonevRepository(initialSnapshot = snapshot, userHash = "h".repeat(64))
        val repository = BuddyAwareMonevRepository(core, RecordingBuddyRepository())

        assertEquals("h".repeat(64), repository.getParticipantUserHash())
        assertEquals(snapshot, repository.getCachedSnapshot())
        assertTrue(repository.hasValidSession())
    }
}
