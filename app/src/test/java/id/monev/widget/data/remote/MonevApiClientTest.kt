package id.monev.widget.data.remote

import id.monev.widget.data.local.AuthSession
import id.monev.widget.data.local.SessionStore
import id.monev.widget.domain.repository.MonevException
import java.time.LocalDate
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class MonevApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var sessionStore: InMemorySessionStore
    private var nowEpochSeconds = 1_765_200_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        sessionStore = InMemorySessionStore()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `sends bearer token cookie and user-agent headers when jwt is valid`() = runTest {
        val validJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(
            accessToken = validJwt,
            cookieHeader = "cf_clearance=abc; acw_tc=def",
            userAgent = "MonevTestAgent/1.0",
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":{"id":"u-1","name":"Siti Aminah","user_type":"peserta"}}"""),
        )

        val client = createClient()
        val me = client.getMe()

        assertEquals("u-1", me.id)
        assertEquals("Siti Aminah", me.name)

        val request = server.takeRequest()
        assertEquals("/api/v1/users/me", request.path)
        assertEquals("Bearer $validJwt", request.getHeader("Authorization"))
        assertEquals("cf_clearance=abc; acw_tc=def", request.getHeader("Cookie"))
        assertEquals("MonevTestAgent/1.0", request.getHeader("User-Agent"))
    }

    @Test
    fun `proactively refreshes expiring jwt without authorization header before request`() = runTest {
        val expiringJwt = createJwt(expEpochSeconds = nowEpochSeconds + 30) // <= now + 60
        val freshJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(
            accessToken = expiringJwt,
            cookieHeader = "refresh_cookie=xyz; cf_clearance=abc",
            userAgent = "MonevWebView/1.0",
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"$freshJwt"}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":{"id":"u-1","name":"Budi"}}"""),
        )

        val client = createClient()
        val me = client.getMe()

        assertEquals("Budi", me.name)
        assertEquals(freshJwt, sessionStore.getSession()?.accessToken)

        val refreshReq = server.takeRequest()
        assertEquals("POST", refreshReq.method)
        assertEquals("/api/v1/auth/refresh", refreshReq.path)
        assertNull(refreshReq.getHeader("Authorization"))
        assertEquals("refresh_cookie=xyz; cf_clearance=abc", refreshReq.getHeader("Cookie"))
        assertEquals("MonevWebView/1.0", refreshReq.getHeader("User-Agent"))

        val meReq = server.takeRequest()
        assertEquals("/api/v1/users/me", meReq.path)
        assertEquals("Bearer $freshJwt", meReq.getHeader("Authorization"))
    }

    @Test
    fun `retries once on 401 after single-flight refresh across concurrent requests`() = runTest {
        val staleJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        val freshJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(
            accessToken = staleJwt,
            cookieHeader = "refresh=1",
            userAgent = "Agent/1",
        )

        val refreshCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/auth/refresh" -> {
                        refreshCalls.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody("""{"access_token":"$freshJwt"}""")
                    }

                    "/api/v1/users/me" -> {
                        if (request.getHeader("Authorization") == "Bearer $freshJwt") {
                            MockResponse().setResponseCode(200).setBody("""{"data":{"id":"u-1","name":"Budi"}}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"status":"error","code":401}""")
                        }
                    }

                    "/api/v1/users/me/home" -> {
                        if (request.getHeader("Authorization") == "Bearer $freshJwt") {
                            MockResponse().setResponseCode(200).setBody(
                                """{"data":{"date":"2026-12-08","has_attendance":true,"is_holiday":false,"is_scheduled_off_day":false}}""",
                            )
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"status":"error","code":401}""")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = createClient()
        val results = coroutineScope {
            val meDeferred = async { client.getMe() }
            val homeDeferred = async { client.getHome() }
            awaitAll(meDeferred, homeDeferred)
        }

        assertEquals(2, results.size)
        assertEquals(1, refreshCalls.get())
        assertEquals(freshJwt, sessionStore.getSession()?.accessToken)
    }

    @Test
    fun `clears session and throws SessionExpiredException when refresh returns 401`() = runTest {
        val validJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(validJwt, "cookie=1", "Agent/1")

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))

        val client = createClient()
        try {
            client.getMe()
            fail("Expected SessionExpiredException")
        } catch (_: MonevException.SessionExpiredException) {
            // expected
        }

        assertNull(sessionStore.getSession())
    }

    @Test
    fun `preserves session and throws ApiException when refresh returns 503`() = runTest {
        val expiringJwt = createJwt(expEpochSeconds = nowEpochSeconds + 10)
        sessionStore.saveSession(expiringJwt, "cookie=1", "Agent/1")

        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"Service Unavailable"}"""))

        val client = createClient()
        try {
            client.getMe()
            fail("Expected ApiException(503)")
        } catch (e: MonevException.ApiException) {
            assertEquals(503, e.statusCode)
        }

        assertEquals(expiringJwt, sessionStore.getSession()?.accessToken)
    }

    @Test
    fun `queries daily-logs monthly and paginates holidays until total`() = runTest {
        val validJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(validJwt, "cookie=1", "Agent/1")

        val requestedPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requestedPaths.add(path)
                return when {
                    path.startsWith("/api/v1/daily-logs") && path.contains("date=2026-11-01") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[{"id":"d1","date":"2026-11-28","state":"APPROVED"}],"page":1,"page_size":100}""",
                        )

                    path.startsWith("/api/v1/daily-logs") && path.contains("date=2026-12-01") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[{"id":"d2","date":"2026-12-02","state":"NEEDS_REVISION"}],"page":1,"page_size":100}""",
                        )

                    path.startsWith("/api/v1/holidays") && path.contains("page=1") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[
                                {"id":"h1","date":"2026-12-25","name":"Natal","type":"NATIONAL","scope":"NATIONAL"},
                                {"id":"h2","date":"2026-12-25","name":"Libur Kota","type":"REGIONAL","scope":"REGENCY","regency_code":"31.71"}
                            ],"page":1,"page_size":2,"total":3}""",
                        )

                    path.startsWith("/api/v1/holidays") && path.contains("page=2") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[
                                {"id":"h3","date":"2026-12-26","name":"Libur Prov Lain","type":"REGIONAL","scope":"PROVINCE","province_code":"32"}
                            ],"page":2,"page_size":2,"total":3}""",
                        )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = createClient()
        val logs = client.getDailyLogsInRange(
            participantId = "p-1",
            startDate = LocalDate.of(2026, 11, 20),
            endDate = LocalDate.of(2026, 12, 8),
        )
        assertEquals(2, logs.size)
        assertTrue(requestedPaths.any { it.contains("date=2026-11-01") && it.contains("limit=100") })
        assertTrue(requestedPaths.any { it.contains("date=2026-12-01") && it.contains("limit=100") })

        val filtered = client.getFilteredHolidays(provinceCode = "31", regencyCode = "31.71")
        assertEquals(1, filtered.size)
        assertEquals("Libur Kota", filtered["2026-12-25"]?.name)
        assertFalse(filtered.containsKey("2026-12-26"))
    }

    @Test
    fun `decodes numeric ids region codes and object locations from live server responses`() = runTest {
        val validJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(validJwt, "cookie=1", "Agent/1")

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/api/v1/users/me") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":{"id":42,"name":"Budi","internship_batch_id":7,"program_participant_id":99,"internship_location_province_code":31,"internship_location_regency_code":3171}}""",
                        )

                    path.startsWith("/api/v1/attendances") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[{"id":1,"created_at":"2026-08-13T13:00:00Z","participant_id":42,"date":"2026-12-09","status":"PRESENT","approval_status":"APPROVED","location":{"lat":-6.2,"lng":106.8}}],"page":1,"page_size":500,"total":1}""",
                        )

                    path.startsWith("/api/v1/daily-logs") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[{"id":10,"created_at":"2026-08-13T13:05:00Z","date":"2026-12-09","state":"APPROVED"}],"page":1,"page_size":100,"total":1}""",
                        )

                    path.startsWith("/api/v1/holidays") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"data":[{"id":1,"created_at":"2026-08-13T13:10:00Z","declaration_id":5,"date":"2026-08-17","name":"HUT RI","type":"NATIONAL","scope":"NATIONAL","province_code":null,"regency_code":null,"attachment_file_id":88}],"page":1,"page_size":100,"total":1}""",
                        )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = createClient()
        val me = client.getMe()
        assertEquals("42", me.id)
        assertEquals("7", me.internshipBatchId)
        assertEquals("99", me.programParticipantId)
        assertEquals("31", me.internshipLocationProvinceCode)
        assertEquals("3171", me.internshipLocationRegencyCode)

        val attendances = client.getAttendances("42", "2026-12-01", "2026-12-09")
        assertEquals(1, attendances.size)
        assertEquals("1", attendances[0].id)
        assertEquals("42", attendances[0].participantId)

        val logs = client.getDailyLogsForMonth("42", "2026-12-01")
        assertEquals(1, logs.size)
        assertEquals("10", logs[0].id)

        val holidays = client.fetchAllHolidays()
        assertEquals(1, holidays.size)
        assertEquals("1", holidays[0].id)
        assertEquals("5", holidays[0].declarationId)
        assertEquals("88", holidays[0].attachmentFileId)
    }

    private fun createClient(): MonevApiClient = MonevApiClient(
        sessionStore = sessionStore,
        okHttpClient = OkHttpClient(),
        baseUrl = server.url("/api/v1").toString(),
        epochSecondsProvider = { nowEpochSeconds },
    )

    private fun createJwt(expEpochSeconds: Long): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"user-1","exp":$expEpochSeconds}""".toByteArray())
        return "$header.$payload.sig"
    }

    private class InMemorySessionStore : SessionStore {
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
