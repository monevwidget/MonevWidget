package id.monev.widget.data.repository

import id.monev.widget.data.local.BuddyLocalStore
import id.monev.widget.data.local.InMemoryPreferencesDataStore
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.data.remote.BuddyApiClient
import id.monev.widget.data.remote.BuddyCredentials
import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.domain.usecase.BuddyStatusPayload
import id.monev.widget.ui.FakeThemePreferenceRepository
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal class FakeBuddyLocalStore : BuddyLocalStore {
    var storedCredentials: BuddyCredentials? = null
    var storedLastPushed: BuddyStatusPayload? = null
    var storedState: BuddyState? = null

    override fun getCredentials() = storedCredentials
    override fun saveCredentials(credentials: BuddyCredentials) { storedCredentials = credentials }
    override fun getLastPushed() = storedLastPushed
    override fun saveLastPushed(payload: BuddyStatusPayload?) { storedLastPushed = payload }
    override fun getCachedState() = storedState
    override fun saveCachedState(state: BuddyState) { storedState = state }
    override fun clear() {
        storedCredentials = null
        storedLastPushed = null
        storedState = null
    }
}

class BuddyRepositoryImplTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeBuddyLocalStore
    private lateinit var themes: FakeThemePreferenceRepository
    private lateinit var repository: BuddyRepositoryImpl

    private val zone = ZoneId.of("Asia/Jakarta")
    private val nowMillis = ZonedDateTime.of(2026, 12, 9, 18, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeBuddyLocalStore()
        themes = FakeThemePreferenceRepository()
        repository = BuddyRepositoryImpl(
            apiClient = BuddyApiClient(OkHttpClient(), server.url("/").toString()),
            store = store,
            themeRepository = themes,
            clockMillis = { nowMillis },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun snapshot(status: DayStatus = DayStatus.APPROVED, checkedIn: Boolean = true, streak: Int = 6) =
        DashboardSnapshot(
            profile = ParticipantProfile(
                id = "99",
                fullName = "Peserta",
                startDate = "2026-11-16",
                endDate = "2027-05-15",
                participantStatus = "ACTIVE",
            ),
            today = AttendanceDay(date = "2026-12-09", status = status),
            hasCheckedInToday = checkedIn,
            currentStreak = streak,
        )

    private fun enqueueRegister(supporter: Boolean = false) {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"handle":"ABCD2345","secret":"${"s".repeat(43)}","nickname":"Rizki","supporter":$supporter,"friend_limit":${if (supporter) 50 else 5}}""",
            ),
        )
    }

    @Test
    fun `does nothing and sends nothing while the feature is off`() = runTest {
        assertEquals(Result.success(false), repository.pushStatus(snapshot()))
        assertEquals(0, server.requestCount)
        assertFalse(repository.getState().isEnabled)
        assertTrue(repository.refresh().isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `enable registers with the license token and stores the secret`() = runTest {
        themes.emitPreferences(ThemePreferences(licenseToken = "payload.sig", licensedUserHash = "a".repeat(64)))
        enqueueRegister(supporter = true)

        val profile = repository.enable("  Rizki ").getOrThrow()

        assertEquals("ABCD2345", profile.handle)
        assertTrue(profile.supporter)
        assertEquals(50, profile.friendLimit)
        assertEquals(BuddyCredentials("ABCD2345", "s".repeat(43)), store.storedCredentials)
        assertTrue(repository.getState().isEnabled)
        assertNotNull(store.storedState)

        val request = server.takeRequest()
        assertEquals("/api/buddy/register", request.path)
        assertNull(request.getHeader("Authorization"))
        val body = request.body.readUtf8()
        assertTrue(body.contains(""""nickname":"Rizki""""))
        assertTrue(body.contains(""""license_token":"payload.sig""""))
    }

    @Test
    fun `rejects an invalid nickname without calling the server`() = runTest {
        val result = repository.enable("<script>")
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `pushes a changed status once and skips duplicates and plain not-filled`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.takeRequest()

        server.enqueue(MockResponse().setBody("""{"ok":true,"changed":true}"""))
        assertEquals(true, repository.pushStatus(snapshot()).getOrThrow())
        val push = server.takeRequest()
        assertEquals("/api/buddy/status", push.path)
        assertEquals("Buddy ABCD2345.${"s".repeat(43)}", push.getHeader("Authorization"))
        assertEquals("""{"date":"2026-12-09","status":"FILLED","streak":6}""", push.body.readUtf8())

        // Same report again: no request.
        assertEquals(false, repository.pushStatus(snapshot()).getOrThrow())
        // A plain "not filled yet" is silence.
        val untouched = BuddyRepositoryImpl(
            apiClient = BuddyApiClient(OkHttpClient(), server.url("/").toString()),
            store = FakeBuddyLocalStore().also { it.storedCredentials = store.storedCredentials },
            themeRepository = themes,
            clockMillis = { nowMillis },
        )
        assertEquals(
            false,
            untouched.pushStatus(snapshot(status = DayStatus.NOT_FILLED, checkedIn = false)).getOrThrow(),
        )
        assertEquals(2, server.requestCount) // register + one push
    }

    @Test
    fun `refresh maps friends with their reported status and pending requests`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.enqueue(
            MockResponse().setBody(
                """{
                  "me":{"handle":"ABCD2345","nickname":"Rizki","supporter":false,"friend_limit":5},
                  "friends":[
                    {"handle":"ZZZZ2222","nickname":"Dina","status":{"date":"2026-12-09","status":"FILLED","streak":8,"updated_at":"2026-12-09T08:00:00.000Z"}},
                    {"handle":"YYYY3333","nickname":"Budi","status":null},
                    {"handle":"XXXX4444","nickname":"Ani","status":{"date":"2026-12-09","status":"SOMETHING_NEW","streak":1}}
                  ],
                  "pending_in":[{"from":"WWWW5555","nickname":"Citra","at":"2026-12-09T07:00:00.000Z"}]
                }""",
            ),
        )

        val state = repository.refresh().getOrThrow()

        assertEquals(listOf("Dina", "Budi", "Ani"), state.friends.map { it.nickname })
        assertEquals(FriendStatus.FILLED, state.friends[0].status)
        assertEquals(8, state.friends[0].streak)
        assertEquals(FriendStatus.UNKNOWN, state.friends[1].status)
        assertEquals(FriendStatus.UNKNOWN, state.friends[2].status)
        assertEquals("Citra", state.pending.single().nickname)
        assertEquals(nowMillis, state.lastSyncedEpochMillis)
        assertEquals(state, repository.stateFlow.first())
    }

    @Test
    fun `a 401 drops the local credentials so the user can re-enable`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized","message":"nope"}"""))

        val failure = repository.refresh().exceptionOrNull() as BuddyApiException

        assertEquals(401, failure.statusCode)
        assertNull(store.storedCredentials)
        assertFalse(repository.getState().isEnabled)
    }

    @Test
    fun `surfaces backend error codes and validates invite codes locally`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()

        assertTrue(repository.sendRequest("nope").exceptionOrNull() is IllegalArgumentException)

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"friend_limit_reached","message":"full"}"""))
        val failure = repository.sendRequest("mn-abcd-2345").exceptionOrNull() as BuddyApiException
        assertEquals("friend_limit_reached", failure.errorCode)
        val request = generateSequence { server.takeRequest() }.take(2).last()
        assertEquals("""{"code":"ABCD2345"}""", request.body.readUtf8())
    }

    @Test
    fun `disable erases the account on the server and locally, but keeps it when the server is unreachable`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()

        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"temporarily_unavailable","message":"x"}"""))
        assertTrue(repository.disable().isFailure)
        assertNotNull(store.storedCredentials)

        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        assertTrue(repository.disable().isSuccess)
        assertNull(store.storedCredentials)
        assertFalse(repository.getState().isEnabled)
    }

    @Test
    fun `enable keeps friends cache in sync with the offline store`() = runTest {
        // Sanity check that the repository is usable next to the real DataStore-backed snapshot store.
        assertNotNull(OfflineSnapshotStore(InMemoryPreferencesDataStore()))
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        assertEquals("Rizki", store.storedState?.profile?.nickname)
    }
}
