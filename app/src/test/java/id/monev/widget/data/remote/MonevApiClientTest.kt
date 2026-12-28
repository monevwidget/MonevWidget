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
        assertEquals("https://monev.maganghub.kemnaker.go.id", refreshReq.getHeader("Origin"))
        assertEquals("https://monev.maganghub.kemnaker.go.id/", refreshReq.getHeader("Referer"))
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

    @Test
    fun `persists rotated Set-Cookie headers from refresh and API responses while preserving userHash`() = runTest {
        val expiringJwt = createJwt(expEpochSeconds = nowEpochSeconds + 10)
        val freshJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(
            accessToken = expiringJwt,
            cookieHeader = "refresh_token=old_rt; cf_clearance=cf1; obsolete=gone",
            userAgent = "Agent/1",
        )
        sessionStore.saveUserHash("hash-123")

        val cookieSync = FakeCookieSync()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "refresh_token=new_rt; Path=/; HttpOnly; Secure")
                .addHeader("Set-Cookie", "obsolete=; Max-Age=0; Path=/")
                .setBody("""{"access_token":"$freshJwt"}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "acw_tc=acw_new; Path=/")
                .setBody("""{"data":{"id":"u-1","name":"Budi"}}"""),
        )

        val client = createClient(cookieSync = cookieSync)
        val me = client.getMe()

        assertEquals("Budi", me.name)
        assertEquals(freshJwt, sessionStore.getSession()?.accessToken)
        assertEquals("hash-123", sessionStore.getSession()?.userHash)
        assertEquals(
            "refresh_token=new_rt; cf_clearance=cf1; acw_tc=acw_new",
            sessionStore.getSession()?.cookieHeader,
        )
        assertEquals(2, cookieSync.writes.size)
        assertTrue(cookieSync.writes[0].first.endsWith("/api/v1/auth/refresh"))
        assertTrue(cookieSync.writes[1].first.endsWith("/api/v1/users/me"))
    }

    @Test
    fun `applies Set-Cookie deletions for expired Expires attribute`() {
        val updated = SessionCookieHelper.applySetCookies(
            currentCookieHeader = "a=1; b=2; c=3",
            setCookieHeaders = listOf(
                "b=deleted; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/",
                "c=updated=val; Path=/",
                "d=4; Path=/",
            ),
            nowEpochSeconds = nowEpochSeconds,
        )
        assertEquals("a=1; c=updated=val; d=4", updated)
    }

    @Test
    fun `retries refresh with browser cookies when stored cookie fails with 401`() = runTest {
        val staleJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        val freshJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(staleJwt, "refresh_token=stale_rt; cf_clearance=cf1", "Agent/1")

        val cookieSync = FakeCookieSync(browserCookies = "refresh_token=browser_rt; cf_clearance=cf2")
        val refreshCookieHeaders = mutableListOf<String?>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/auth/refresh" -> {
                        val cookie = request.getHeader("Cookie")
                        refreshCookieHeaders.add(cookie)
                        if (cookie?.contains("refresh_token=browser_rt") == true) {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Set-Cookie", "refresh_token=rotated_rt; Path=/")
                                .setBody("""{"access_token":"$freshJwt"}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"code":401}""")
                        }
                    }

                    "/api/v1/users/me" -> {
                        if (request.getHeader("Authorization") == "Bearer $freshJwt") {
                            MockResponse().setResponseCode(200).setBody("""{"data":{"id":"u-1","name":"Siti"}}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"code":401}""")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = createClient(cookieSync = cookieSync)
        val me = client.getMe()

        assertEquals("Siti", me.name)
        assertEquals(2, refreshCookieHeaders.size)
        assertTrue(refreshCookieHeaders[0]?.contains("refresh_token=stale_rt") == true)
        assertTrue(refreshCookieHeaders[1]?.contains("refresh_token=browser_rt") == true)
        assertEquals("refresh_token=rotated_rt; cf_clearance=cf2", sessionStore.getSession()?.cookieHeader)
    }

    @Test
    fun `recovers via silent WebView refresher when POST auth refresh returns 401`() = runTest {
        val staleJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        val webViewJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(staleJwt, "refresh_token=old", "OldAgent/1")
        sessionStore.saveUserHash("keep-me")

        val refresher = FakeSilentRefresher(
            SilentRefreshResult.Refreshed(
                accessToken = webViewJwt,
                cookieHeader = "refresh_token=from_wv; cf_clearance=cf_wv",
                userAgent = "WebViewAgent/2",
            ),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/auth/refresh" -> MockResponse().setResponseCode(401).setBody("""{"code":401}""")
                    "/api/v1/users/me" -> {
                        if (request.getHeader("Authorization") == "Bearer $webViewJwt" &&
                            request.getHeader("Cookie")?.contains("cf_clearance=cf_wv") == true
                        ) {
                            MockResponse().setResponseCode(200).setBody("""{"data":{"id":"u-1","name":"Dina"}}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"code":401}""")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = createClient(silentRefresher = refresher)
        val me = client.getMe()

        assertEquals("Dina", me.name)
        assertEquals(1, refresher.calls)
        assertEquals(webViewJwt, sessionStore.getSession()?.accessToken)
        assertEquals("refresh_token=from_wv; cf_clearance=cf_wv", sessionStore.getSession()?.cookieHeader)
        assertEquals("WebViewAgent/2", sessionStore.getSession()?.userAgent)
        assertEquals("keep-me", sessionStore.getSession()?.userHash)
    }

    @Test
    fun `clears session when silent WebView refresher requires interactive login`() = runTest {
        val staleJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(staleJwt, "refresh_token=old", "Agent/1")
        val refresher = FakeSilentRefresher(SilentRefreshResult.InteractiveLoginRequired)

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))

        val client = createClient(silentRefresher = refresher)
        try {
            client.getMe()
            fail("Expected SessionExpiredException")
        } catch (_: MonevException.SessionExpiredException) {
            // expected
        }

        assertEquals(1, refresher.calls)
        assertNull(sessionStore.getSession())
    }

    @Test
    fun `preserves session and cools down when silent WebView refresher is unavailable`() = runTest {
        val staleJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(staleJwt, "refresh_token=old", "Agent/1")
        val refresher = FakeSilentRefresher(SilentRefreshResult.Unavailable("timeout"))

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401}"""))

        val client = createClient(silentRefresher = refresher)
        try {
            client.getMe()
            fail("Expected SessionExpiredException")
        } catch (_: MonevException.SessionExpiredException) {
            // expected
        }
        assertEquals(staleJwt, sessionStore.getSession()?.accessToken)
        assertEquals(1, refresher.calls)

        // Within cooldown window: should not launch another hidden WebView.
        nowEpochSeconds += 10
        try {
            client.getMe()
            fail("Expected SessionExpiredException")
        } catch (_: MonevException.SessionExpiredException) {
            // expected
        }
        assertEquals(1, refresher.calls)
        assertEquals(staleJwt, sessionStore.getSession()?.accessToken)
    }

    @Test
    fun `preserves session when POST auth refresh returns 403`() = runTest {
        val expiringJwt = createJwt(expEpochSeconds = nowEpochSeconds + 10)
        sessionStore.saveSession(expiringJwt, "cf_clearance=expired", "Agent/1")
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"WAF blocked"}"""))

        val client = createClient()
        try {
            client.getMe()
            fail("Expected ApiException(403)")
        } catch (e: MonevException.ApiException) {
            assertEquals(403, e.statusCode)
        }
        assertEquals(expiringJwt, sessionStore.getSession()?.accessToken)
    }

    @Test
    fun `recovers via silent WebView refresher on HTML Cloudflare 403 challenge`() = runTest {
        val validJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        val newJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(validJwt, "cf_clearance=expired", "Agent/1")

        val refresher = FakeSilentRefresher(
            SilentRefreshResult.Refreshed(
                accessToken = newJwt,
                cookieHeader = "cf_clearance=fresh",
                userAgent = "Agent/1",
            ),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.getHeader("Cookie")?.contains("cf_clearance=fresh") == true) {
                    MockResponse().setResponseCode(200).setBody("""{"data":{"id":"u-1","name":"Raka"}}""")
                } else {
                    MockResponse().setResponseCode(403).setBody("<!DOCTYPE html><html><title>Just a moment...</title></html>")
                }
            }
        }

        val client = createClient(silentRefresher = refresher)
        assertEquals("Raka", client.getMe().name)
        assertEquals(1, refresher.calls)
    }

    @Test
    fun `does not launch silent WebView refresher on JSON API 403 error`() = runTest {
        val validJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        sessionStore.saveSession(validJwt, "cf_clearance=ok", "Agent/1")
        val refresher = FakeSilentRefresher(
            SilentRefreshResult.Refreshed(validJwt, "cf_clearance=other", "Agent/1"),
        )
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error_code":"FORBIDDEN","message":"Denied"}"""))

        val client = createClient(silentRefresher = refresher)
        try {
            client.getMe()
            fail("Expected ApiException(403)")
        } catch (e: MonevException.ApiException) {
            assertEquals(403, e.statusCode)
        }
        assertEquals(0, refresher.calls)
        assertEquals(validJwt, sessionStore.getSession()?.accessToken)
    }

    @Test
    fun `falls back to silent WebView refresher when refresh endpoint returns a still-rejected token`() = runTest {
        val oldJwt = createJwt(expEpochSeconds = nowEpochSeconds + 600)
        val badRefreshedJwt = createJwt(expEpochSeconds = nowEpochSeconds + 1200)
        val goodWebViewJwt = createJwt(expEpochSeconds = nowEpochSeconds + 3600)
        sessionStore.saveSession(oldJwt, "refresh_token=old", "Agent/1")

        val refresher = FakeSilentRefresher(
            SilentRefreshResult.Refreshed(
                accessToken = goodWebViewJwt,
                cookieHeader = "refresh_token=good",
                userAgent = "Agent/1",
            ),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/auth/refresh" -> MockResponse().setResponseCode(200).setBody("""{"access_token":"$badRefreshedJwt"}""")
                    "/api/v1/users/me" -> {
                        if (request.getHeader("Authorization") == "Bearer $goodWebViewJwt") {
                            MockResponse().setResponseCode(200).setBody("""{"data":{"id":"u-1","name":"Eka"}}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"code":401}""")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = createClient(silentRefresher = refresher)
        assertEquals("Eka", client.getMe().name)
        assertEquals(1, refresher.calls)
        assertEquals(goodWebViewJwt, sessionStore.getSession()?.accessToken)
    }

    private fun createClient(
        cookieSync: SessionCookieSync = NoOpSessionCookieSync,
        silentRefresher: SilentSessionRefresher = NoOpSilentSessionRefresher,
    ): MonevApiClient = MonevApiClient(
        sessionStore = sessionStore,
        okHttpClient = OkHttpClient(),
        baseUrl = server.url("/api/v1").toString(),
        epochSecondsProvider = { nowEpochSeconds },
        frontendBaseUrl = "https://monev.maganghub.kemnaker.go.id",
        cookieSync = cookieSync,
        silentSessionRefresher = silentRefresher,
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

        override fun updateSessionTokens(
            accessToken: String?,
            cookieHeader: String?,
            userAgent: String?,
        ) {
            session = session?.copy(
                accessToken = accessToken ?: session!!.accessToken,
                cookieHeader = cookieHeader ?: session!!.cookieHeader,
                userAgent = userAgent ?: session!!.userAgent,
            )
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

    private class FakeCookieSync(
        private val browserCookies: String = "",
    ) : SessionCookieSync {
        val writes = mutableListOf<Pair<String, List<String>>>()

        override fun readBrowserCookies(vararg urls: String): String = browserCookies

        override fun writeSetCookies(url: String, setCookies: List<String>) {
            writes.add(url to setCookies)
        }
    }

    private class FakeSilentRefresher(
        private val result: SilentRefreshResult,
    ) : SilentSessionRefresher {
        var calls = 0

        override suspend fun refreshSession(failedToken: String): SilentRefreshResult {
            calls++
            return result
        }
    }
}
