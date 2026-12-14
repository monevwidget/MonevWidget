package id.monev.widget.data.repository

import id.monev.widget.data.local.AuthSession
import id.monev.widget.data.local.InMemoryPreferencesDataStore
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.data.local.SessionStore
import id.monev.widget.data.remote.MonevApiClient
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.MonevException
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MonevRepositoryImplTest {

    private lateinit var server: MockWebServer
    private lateinit var sessionStore: FakeSessionStore
    private lateinit var snapshotStore: OfflineSnapshotStore
    private lateinit var repository: MonevRepositoryImpl

    private var nowMillis = ZonedDateTime.of(
        2026,
        12,
        8,
        10,
        0,
        0,
        0,
        ZoneId.of("Asia/Jakarta"),
    ).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        sessionStore = FakeSessionStore()
        snapshotStore = OfflineSnapshotStore(InMemoryPreferencesDataStore())
        val apiClient = MonevApiClient(
            sessionStore = sessionStore,
            okHttpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            baseUrl = server.url("/api/v1").toString(),
            epochSecondsProvider = { nowMillis / 1000L },
        )
        repository = MonevRepositoryImpl(
            apiClient = apiClient,
            sessionStore = sessionStore,
            snapshotStore = snapshotStore,
            clockMillis = { nowMillis },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `syncs remote snapshot persists user hash and falls back to cache on network failure`() = runTest {
        val jwt = createValidJwt()
        repository.saveAuthSession(jwt, "cf_clearance=1", "MonevApp/1")
        assertTrue(repository.hasValidSession())

        val simulateOffline = AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (simulateOffline.get()) {
                    return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                }
                val path = request.path.orEmpty()
                return when {
                    path == "/api/v1/users/me" -> MockResponse().setResponseCode(200).setBody(
                        """{"data":{
                            "id":"participant-42",
                            "name":"Rizky Pratama",
                            "internship_start_date":"2026-12-01",
                            "internship_end_date":"2026-12-10",
                            "internship_company":"PT Contoh",
                            "job_role":"Android Engineer",
                            "internship_location_province_code":"31",
                            "internship_location_regency_code":"31.71",
                            "off_days":["SATURDAY","SUNDAY"],
                            "participant_status":{"active_internship":true}
                        }}""",
                    )

                    path == "/api/v1/users/me/home" -> MockResponse().setResponseCode(200).setBody(
                        """{"data":{"date":"2026-12-08","has_attendance":true,"is_holiday":false,"is_scheduled_off_day":false}}""",
                    )

                    path.startsWith("/api/v1/attendances") -> MockResponse().setResponseCode(200).setBody(
                        """{"data":[
                            {"id":"a1","date":"2026-12-07","status":"PRESENT","approval_status":"APPROVED"},
                            {"id":"a2","date":"2026-12-08","status":"PRESENT","approval_status":"SUBMITTED"}
                        ],"page":1,"page_size":500}""",
                    )

                    path.startsWith("/api/v1/daily-logs") -> MockResponse().setResponseCode(200).setBody(
                        """{"data":[
                            {"id":"l1","date":"2026-12-07","state":"APPROVED"},
                            {"id":"l2","date":"2026-12-08","state":"COMPLETED"}
                        ],"page":1,"page_size":100}""",
                    )

                    path.startsWith("/api/v1/holidays") -> MockResponse().setResponseCode(200).setBody(
                        """{"data":[],"page":1,"page_size":100,"total":0}""",
                    )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val syncResult = repository.refreshSnapshot(forceRefresh = true)
        assertTrue(syncResult.isSuccess)
        val snapshot = syncResult.getOrThrow()
        assertEquals("Rizky Pratama", snapshot.profile.fullName)
        assertEquals("ACTIVE", snapshot.profile.participantStatus)
        assertTrue(snapshot.hasCheckedInToday)
        assertEquals(DayStatus.APPROVED, snapshot.today?.status)
        assertEquals(2, snapshot.currentStreak)
        assertFalse(snapshot.isFromCache)
        assertEquals(nowMillis, snapshot.lastSyncedEpochMillis)

        val expectedHash = MonevRepositoryImpl.sha256Hex("participant-42")
        assertEquals(expectedHash, repository.getParticipantUserHash())

        // Simulate offline mode, verify fallback returns cached snapshot marked isFromCache = true.
        simulateOffline.set(true)
        val offlineResult = repository.refreshSnapshot(forceRefresh = true)
        assertTrue(offlineResult.isSuccess)
        val cached = offlineResult.getOrThrow()
        assertTrue(cached.isFromCache)
        assertEquals(nowMillis, cached.lastSyncedEpochMillis)
        assertEquals("Rizky Pratama", cached.profile.fullName)

        // Clear session wipes both tokens and offline snapshot.
        repository.clearSession()
        assertFalse(repository.hasValidSession())
        assertNull(repository.getCachedSnapshot())
        assertNull(repository.getParticipantUserHash())

        // Offline with no cache returns NetworkUnavailableException failure.
        repository.saveAuthSession(jwt, "cf_clearance=1", "MonevApp/1")
        val offlineNoCache = repository.refreshSnapshot(forceRefresh = true)
        assertTrue(offlineNoCache.exceptionOrNull() is MonevException.NetworkUnavailableException)
    }

    @Test
    fun `returns UnauthenticatedException when no session and marks sessionExpired on 401`() = runTest {
        val noSession = repository.refreshSnapshot(forceRefresh = true)
        assertTrue(noSession.exceptionOrNull() is MonevException.UnauthenticatedException)

        val jwt = createValidJwt()
        repository.saveAuthSession(jwt, "cookie=1", "Agent/1")

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return MockResponse().setResponseCode(401).setBody("""{"code":401}""")
            }
        }

        val expired = repository.refreshSnapshot(forceRefresh = true)
        assertTrue(expired.exceptionOrNull() is MonevException.SessionExpiredException)
        assertFalse(repository.hasValidSession())
    }

    @Test
    fun `reloads user profile on 409 PARTICIPANT_INACTIVE conflict`() = runTest {
        repository.saveAuthSession(createValidJwt(), "cookie=1", "Agent/1")
        val meCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/v1/users/me" -> {
                        val active = meCalls.incrementAndGet() == 1
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":{
                                "id":"p-inactive",
                                "name":"Nonaktif",
                                "internship_start_date":"2026-12-01",
                                "internship_end_date":"2026-12-31",
                                "participant_status":{"active_internship":$active,"reason":"TERMINATED"}
                            }}""",
                        )
                    }

                    path == "/api/v1/users/me/home" -> MockResponse().setResponseCode(409).setBody(
                        """{"status":"error","code":409,"error_code":"PARTICIPANT_INACTIVE","message":"Inactive"}""",
                    )

                    path.startsWith("/api/v1/holidays") -> MockResponse().setResponseCode(200).setBody(
                        """{"data":[],"page":1,"page_size":100,"total":0}""",
                    )

                    path.startsWith("/api/v1/attendances") || path.startsWith("/api/v1/daily-logs") ->
                        MockResponse().setResponseCode(200).setBody("""{"data":[],"page":1,"page_size":100}""")

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val result = repository.refreshSnapshot(forceRefresh = true)
        assertTrue(result.isSuccess)
        assertEquals(2, meCalls.get())
        assertEquals("INACTIVE", result.getOrThrow().profile.participantStatus)
        assertNotNull(repository.getCachedSnapshot())
    }

    @Test
    fun `default freshness serves cache within one minute and refetches after expiration`() = runTest {
        assertEquals(60_000L, MonevRepositoryImpl.DEFAULT_CACHE_FRESHNESS_MILLIS)
        repository.saveAuthSession(createValidJwt(), "cookie=1", "Agent/1")
        val homeCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/v1/users/me" -> MockResponse().setResponseCode(200).setBody(
                        """{"data":{"id":"p-cache","name":"Dina","internship_start_date":"2026-12-01","internship_end_date":"2026-12-31","participant_status":{"active_internship":true}}}""",
                    )
                    path == "/api/v1/users/me/home" -> {
                        val call = homeCalls.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":{"date":"2026-12-08","has_attendance":${call > 1},"is_holiday":false,"is_scheduled_off_day":false}}""",
                        )
                    }
                    path.startsWith("/api/v1/holidays") ||
                        path.startsWith("/api/v1/attendances") ||
                        path.startsWith("/api/v1/daily-logs") ->
                        MockResponse().setResponseCode(200).setBody("""{"data":[],"page":1,"page_size":100}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val initial = repository.refreshSnapshot(forceRefresh = false).getOrThrow()
        assertFalse(initial.isFromCache)
        assertFalse(initial.hasCheckedInToday)

        nowMillis += 30_000L
        val cached = repository.refreshSnapshot(forceRefresh = false).getOrThrow()
        assertTrue(cached.isFromCache)
        assertEquals(1, homeCalls.get())

        nowMillis += 31_000L
        val refreshed = repository.refreshSnapshot(forceRefresh = false).getOrThrow()
        assertFalse(refreshed.isFromCache)
        assertTrue(refreshed.hasCheckedInToday)
        assertEquals(2, homeCalls.get())
    }

    private fun createValidJwt(): String {
        val exp = (nowMillis / 1000L) + 3600L
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":$exp}""".toByteArray())
        return "$header.$payload.sig"
    }

    private class FakeSessionStore : SessionStore {
        private var session: AuthSession? = null

        override fun saveSession(accessToken: String, cookieHeader: String, userAgent: String) {
            session = AuthSession(accessToken, cookieHeader, userAgent, null)
        }

        override fun updateAccessToken(accessToken: String) {
            session = session?.copy(accessToken = accessToken)
        }

        override fun getSession(): AuthSession? = session

        override fun saveUserHash(userHash: String) {
            session = session?.copy(userHash = userHash)
        }

        override fun getUserHash(): String? = session?.userHash

        override fun clear() {
            session = null
        }
    }
}
