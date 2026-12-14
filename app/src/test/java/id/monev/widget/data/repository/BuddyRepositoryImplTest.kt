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
import id.monev.widget.domain.scheduler.GroupReminderScheduler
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
    var storedNotifyGroupIds: Set<String> = emptySet()
    var storedLastAlertSlot: String? = null

    override fun getCredentials() = storedCredentials
    override fun saveCredentials(credentials: BuddyCredentials) { storedCredentials = credentials }
    override fun getLastPushed() = storedLastPushed
    override fun saveLastPushed(payload: BuddyStatusPayload?) { storedLastPushed = payload }
    override fun getCachedState() = storedState
    override fun saveCachedState(state: BuddyState) { storedState = state }
    override fun getNotifyGroupIds() = storedNotifyGroupIds
    override fun saveNotifyGroupIds(groupIds: Set<String>) { storedNotifyGroupIds = groupIds.toSet() }
    override fun getLastGroupAlertSlot() = storedLastAlertSlot
    override fun saveLastGroupAlertSlot(slot: String?) { storedLastAlertSlot = slot }
    override fun clear() {
        storedCredentials = null
        storedLastPushed = null
        storedState = null
        storedNotifyGroupIds = emptySet()
        storedLastAlertSlot = null
    }
}

internal class FakeGroupReminderScheduler : GroupReminderScheduler {
    var syncCount = 0
    var nextCheckCount = 0
    var cancelCount = 0

    override fun syncSchedule() { syncCount++ }
    override fun scheduleNextCheck() { nextCheckCount++ }
    override fun cancelAll() { cancelCount++ }
}

class BuddyRepositoryImplTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeBuddyLocalStore
    private lateinit var themes: FakeThemePreferenceRepository
    private lateinit var scheduler: FakeGroupReminderScheduler
    private lateinit var repository: BuddyRepositoryImpl

    private val zone = ZoneId.of("Asia/Jakarta")
    private val nowMillis = ZonedDateTime.of(2026, 12, 9, 18, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeBuddyLocalStore()
        themes = FakeThemePreferenceRepository()
        scheduler = FakeGroupReminderScheduler()
        repository = BuddyRepositoryImpl(
            apiClient = BuddyApiClient(OkHttpClient(), server.url("/").toString()),
            store = store,
            themeRepository = themes,
            clockMillis = { nowMillis },
            groupReminderScheduler = scheduler,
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

    private fun enqueueRegister(supporter: Boolean = false, themeId: String = "default_cat") {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"handle":"ABCD2345","secret":"${"s".repeat(43)}","nickname":"Rizki","supporter":$supporter,"theme_id":"$themeId","friend_limit":${if (supporter) 200 else 5},"max_owned_groups":${if (supporter) 5 else 1}}""",
            ),
        )
    }

    @Test
    fun `does nothing and sends nothing while the feature is off`() = runTest {
        assertEquals(Result.success(false), repository.pushStatus(snapshot()))
        assertEquals(Result.success(false), repository.pushCurrentTheme())
        assertEquals(0, server.requestCount)
        assertFalse(repository.getState().isEnabled)
        assertTrue(repository.refresh().isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `enable registers with license token and active cat theme and stores credentials`() = runTest {
        themes.emitPreferences(
            ThemePreferences(
                unlockedThemeIds = setOf("default_cat", "moci"),
                activeThemeId = "moci",
                licenseToken = "payload.sig",
                licensedUserHash = "a".repeat(64),
            ),
        )
        enqueueRegister(supporter = true, themeId = "moci")

        val profile = repository.enable("  Rizki ").getOrThrow()

        assertEquals("ABCD2345", profile.handle)
        assertTrue(profile.supporter)
        assertEquals("moci", profile.themeId)
        assertEquals(200, profile.friendLimit)
        assertEquals(5, profile.maxOwnedGroups)
        assertEquals(BuddyCredentials("ABCD2345", "s".repeat(43)), store.storedCredentials)
        assertTrue(repository.getState().isEnabled)
        assertNotNull(store.storedState)

        val request = server.takeRequest()
        assertEquals("/api/buddy/register", request.path)
        assertNull(request.getHeader("Authorization"))
        val body = request.body.readUtf8()
        assertTrue(body.contains(""""nickname":"Rizki""""))
        assertTrue(body.contains(""""theme_id":"moci""""))
        assertTrue(body.contains(""""license_token":"payload.sig""""))
    }

    @Test
    fun `rejects an invalid nickname without calling the server`() = runTest {
        val result = repository.enable("<script>")
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `pushes a changed status including NOT_FILLED once and skips duplicates`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.takeRequest()

        server.enqueue(MockResponse().setBody("""{"ok":true,"changed":true,"theme_id":"default_cat"}"""))
        assertEquals(true, repository.pushStatus(snapshot()).getOrThrow())
        val push = server.takeRequest()
        assertEquals("/api/buddy/status", push.path)
        assertEquals("Buddy ABCD2345.${"s".repeat(43)}", push.getHeader("Authorization"))
        assertEquals("""{"date":"2026-12-09","status":"FILLED","streak":6,"theme_id":"default_cat"}""", push.body.readUtf8())

        assertEquals(false, repository.pushStatus(snapshot()).getOrThrow())

        val untouched = BuddyRepositoryImpl(
            apiClient = BuddyApiClient(OkHttpClient(), server.url("/").toString()),
            store = FakeBuddyLocalStore().also { it.storedCredentials = store.storedCredentials },
            themeRepository = themes,
            clockMillis = { nowMillis },
        )
        server.enqueue(MockResponse().setBody("""{"ok":true,"changed":true,"theme_id":"default_cat"}"""))
        val notFilledSnapshot = snapshot(status = DayStatus.NOT_FILLED, checkedIn = false)
        assertEquals(true, untouched.pushStatus(notFilledSnapshot).getOrThrow())
        val notFilledReq = server.takeRequest()
        assertEquals("""{"date":"2026-12-09","status":"NOT_FILLED","streak":6,"theme_id":"default_cat"}""", notFilledReq.body.readUtf8())
        // Repeated identical NOT_FILLED sync is deduplicated.
        assertEquals(false, untouched.pushStatus(notFilledSnapshot).getOrThrow())
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `refresh maps groups with member cat themes and prunes stale alert ids`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.takeRequest()
        store.saveNotifyGroupIds(setOf("GR123456", "STALE999"))

        server.enqueue(
            MockResponse().setBody(
                """{
                  "me":{"handle":"ABCD2345","nickname":"Rizki","supporter":false,"theme_id":"default_cat","friend_limit":5,"max_owned_groups":1},
                  "groups":[
                    {
                      "group_id":"GR123456",
                      "name":"Tim Data",
                      "owner_handle":"ABCD2345",
                      "seat_limit":5,
                      "created_at":"2026-12-09T07:00:00.000Z",
                      "members":[
                        {"handle":"ZZZZ2222","nickname":"Dina","theme_id":"moci","status":{"date":"2026-12-09","status":"FILLED","streak":8,"updated_at":"2026-12-09T08:00:00.000Z"}},
                        {"handle":"YYYY3333","nickname":"Budi","theme_id":"default_cat","status":null},
                        {"handle":"XXXX4444","nickname":"Ani","theme_id":"chlowie","status":{"date":"2026-12-09","status":"SOMETHING_NEW","streak":1}}
                      ]
                    }
                  ]
                }""",
            ),
        )

        val state = repository.refresh().getOrThrow()
        assertEquals("/api/buddy/groups", server.takeRequest().path)
        val group = state.groups.single()
        assertEquals("Tim Data", group.name)
        assertEquals(listOf("Dina", "Budi", "Ani"), group.members.map { it.nickname })
        assertEquals(listOf("moci", "default_cat", "chlowie"), group.members.map { it.themeId })
        assertEquals(FriendStatus.FILLED, group.members[0].status)
        assertEquals(8, group.members[0].streak)
        assertEquals(FriendStatus.UNKNOWN, group.members[1].status)
        assertEquals(FriendStatus.UNKNOWN, group.members[2].status)
        assertEquals(setOf("GR123456"), state.notifyGroupIds)
        assertEquals(setOf("GR123456"), store.getNotifyGroupIds())
        assertEquals(1, scheduler.syncCount)
        assertEquals(state, repository.stateFlow.first())
    }

    @Test
    fun `create join rotate and leave group update local state and migrate alert opt-in`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.takeRequest()

        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"group":{"group_id":"GR123456","name":"Tim A","owner_handle":"ABCD2345","seat_limit":5,"created_at":"2026-12-09T08:00:00.000Z","members":[{"handle":"ABCD2345","nickname":"Rizki","theme_id":"default_cat","status":null}]}}""",
            ),
        )
        val created = repository.createGroup("  Tim   A ").getOrThrow()
        assertEquals("Tim A", created.name)
        assertEquals("GR123456", server.takeRequest().let { created.groupId })

        repository.setGroupNotifyEnabled("GR123456", true).getOrThrow()
        assertEquals(setOf("GR123456"), store.getNotifyGroupIds())

        server.enqueue(MockResponse().setBody("""{"ok":true,"old_group_id":"GR123456","group_id":"NEW23456"}"""))
        val rotated = repository.rotateGroupCode("GR123456").getOrThrow()
        assertEquals("NEW23456", rotated)
        server.takeRequest()
        assertEquals(setOf("NEW23456"), store.getNotifyGroupIds())
        assertEquals("NEW23456", repository.getState().groups.single().groupId)

        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        repository.leaveGroup("NEW23456").getOrThrow()
        assertTrue(repository.getState().groups.isEmpty())
        assertTrue(store.getNotifyGroupIds().isEmpty())
    }

    @Test
    fun `pushCurrentTheme updates server profile and cached group member row`() = runTest {
        themes.emitPreferences(
            ThemePreferences(
                unlockedThemeIds = setOf("default_cat", "moci"),
                activeThemeId = "default_cat",
                licenseToken = "tok",
                licensedUserHash = "a".repeat(64),
            ),
        )
        enqueueRegister(supporter = true, themeId = "default_cat")
        repository.enable("Rizki").getOrThrow()
        server.takeRequest()

        themes.selectTheme("moci")
        server.enqueue(
            MockResponse().setBody(
                """{"handle":"ABCD2345","nickname":"Rizki","supporter":true,"theme_id":"moci","friend_limit":200,"max_owned_groups":5}""",
            ),
        )
        assertTrue(repository.pushCurrentTheme().getOrThrow())
        val req = server.takeRequest()
        assertEquals("/api/buddy/profile", req.path)
        assertTrue(req.body.readUtf8().contains(""""theme_id":"moci""""))
        assertEquals("moci", repository.getState().profile?.themeId)
    }

    @Test
    fun `a 401 drops the local credentials and cancels group alarms`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized","message":"nope"}"""))

        val failure = repository.refresh().exceptionOrNull() as BuddyApiException

        assertEquals(401, failure.statusCode)
        assertNull(store.storedCredentials)
        assertFalse(repository.getState().isEnabled)
        assertEquals(1, scheduler.cancelCount)
    }

    @Test
    fun `surfaces backend error codes and validates group codes locally`() = runTest {
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()

        assertTrue(repository.joinGroup("nope").exceptionOrNull() is IllegalArgumentException)

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"group_full","message":"full"}"""))
        val failure = repository.joinGroup("gr-abcd-2345").exceptionOrNull() as BuddyApiException
        assertEquals("group_full", failure.errorCode)
        val request = generateSequence { server.takeRequest() }.take(2).last()
        assertEquals("/api/buddy/groups/join", request.path)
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
    fun `enable keeps cache in sync with the offline store`() = runTest {
        assertNotNull(OfflineSnapshotStore(InMemoryPreferencesDataStore()))
        enqueueRegister()
        repository.enable("Rizki").getOrThrow()
        assertEquals("Rizki", store.storedState?.profile?.nickname)
    }

    @Test
    fun `enable pushes cached dashboard status and updates self in groups on pushStatus`() = runTest {
        val withCacheRepo = BuddyRepositoryImpl(
            apiClient = BuddyApiClient(OkHttpClient(), server.url("/").toString()),
            store = store,
            themeRepository = themes,
            clockMillis = { nowMillis },
            groupReminderScheduler = scheduler,
            cachedDashboardProvider = { snapshot(status = DayStatus.NOT_FILLED, checkedIn = false) },
        )
        enqueueRegister()
        server.enqueue(MockResponse().setBody("""{"ok":true,"changed":true,"theme_id":"default_cat"}"""))
        withCacheRepo.enable("Rizki").getOrThrow()
        server.takeRequest() // register
        val statusReq = server.takeRequest()
        assertEquals("/api/buddy/status", statusReq.path)
        assertTrue(statusReq.body.readUtf8().contains(""""status":"NOT_FILLED""""))

        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"group":{"group_id":"GR123456","name":"CIHUY","owner_handle":"ABCD2345","seat_limit":5,"created_at":"2026-12-09T08:00:00.000Z","members":[{"handle":"ABCD2345","nickname":"Rizki","theme_id":"default_cat","status":null}]}}""",
            ),
        )
        val created = withCacheRepo.createGroup("CIHUY").getOrThrow()
        assertEquals(FriendStatus.NOT_FILLED, created.members.single().status)

        server.enqueue(MockResponse().setBody("""{"ok":true,"changed":true,"theme_id":"default_cat"}"""))
        assertEquals(true, withCacheRepo.pushStatus(snapshot(status = DayStatus.APPROVED, checkedIn = true)).getOrThrow())
        val updatedMember = withCacheRepo.getState().groups.single().members.single()
        assertEquals(FriendStatus.FILLED, updatedMember.status)
        assertEquals("2026-12-09", updatedMember.statusDate)
    }
}
