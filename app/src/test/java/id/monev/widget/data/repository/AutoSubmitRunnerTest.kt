package id.monev.widget.data.repository

import id.monev.widget.data.local.AuthSession
import id.monev.widget.data.local.SessionStore
import id.monev.widget.data.remote.MonevApiClient
import id.monev.widget.domain.model.AttemptOutcome
import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitAttempt
import id.monev.widget.domain.model.AutoSubmitSettings
import id.monev.widget.domain.repository.AutoSubmitPreflight
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.AutoSubmitStore
import id.monev.widget.domain.repository.FailureKind
import id.monev.widget.domain.usecase.AutoSubmitTrigger
import id.monev.widget.domain.usecase.SkipReason
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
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

internal class InMemoryAutoSubmitStore(
    var storedSettings: AutoSubmitSettings = AutoSubmitSettings(enabled = true, consentAtEpochMillis = 1L),
    var storedDraft: AutoInputDraft? = null,
) : AutoSubmitStore {
    override fun getSettings(): AutoSubmitSettings = storedSettings

    override fun updateSettings(transform: (AutoSubmitSettings) -> AutoSubmitSettings): AutoSubmitSettings {
        storedSettings = transform(storedSettings)
        return storedSettings
    }

    override fun getDraft(): AutoInputDraft? = storedDraft

    override fun saveDraft(draft: AutoInputDraft?) {
        storedDraft = draft
    }
}

/** Never talks to the real Monev: every request goes to a local MockWebServer. */
class AutoSubmitRunnerTest {

    private val zone = ZoneId.of("Asia/Jakarta")
    private fun at(h: Int, m: Int, s: Int = 0) =
        ZonedDateTime.of(2026, 12, 9, h, m, s, 0, zone).toInstant().toEpochMilli()

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryAutoSubmitStore
    private var nowMs = at(23, 50)

    // Scripted server behaviour; tests override pieces of it.
    private var home = """{"data":{"date":"2026-12-09","has_attendance":false,"is_holiday":false,"is_scheduled_off_day":false}}"""
    private var surveys = """{"data":[{"id":"1","type":"PARTICIPANT_END_OF_PROGRAM","state":"NOT_OPEN","blocks_attendance":false}]}"""
    private val postResponses = ArrayDeque<MockResponse>()
    private val attendanceReads = ArrayDeque<MockResponse>()
    private var onPost: () -> Unit = {}
    private var unauthorized = false
    private val seen = mutableListOf<RecordedRequest>()

    private val me = """{"data":{"id":"42","name":"Peserta","internship_start_date":"2026-11-16","internship_end_date":"2027-05-15",
        "internship_location_province_code":"31","participant_status":{"active_internship":true}}}"""
    private val created =
        """{"data":{"id":7,"participant_id":"42","date":"2026-12-09","status":"PRESENT","approval_status":"SUBMITTED"}}"""
    private val noAttendance = """{"data":[],"page":0,"page_size":0,"total":0}"""
    private val oneAttendance =
        """{"data":[{"id":7,"participant_id":"42","date":"2026-12-09","status":"PRESENT","approval_status":"SUBMITTED"}],"page":0,"page_size":0,"total":1}"""

    private val draft = AutoInputDraft(
        date = "2026-12-09",
        activityLog = "Menyusun rekap kelompok posisi magang dan memperbarui berkas rekomendasi skema untuk dikoreksi bersama tim hari ini.",
        lessonLearned = "Pengelompokan posisi tidak cukup hanya dari kemiripan nama, perlu memeriksa uraian tugas agar hasilnya konsisten.",
        obstacles = "Menjaga keseimbangan antara jumlah kelompok yang ringkas dan ketepatan penggabungan supaya tidak menyatukan pekerjaan berbeda.",
    )

    @Before
    fun setUp() {
        store = InMemoryAutoSubmitStore(storedDraft = draft)
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen.add(request)
                val path = request.path.orEmpty()
                if (unauthorized) return MockResponse().setResponseCode(401).setBody("""{"message":"expired"}""")
                return when {
                    path == "/version.json" -> MockResponse().setBody("""{"build_id":"abc123-production"}""")
                    path == "/api/v1/users/me" -> MockResponse().setBody(me)
                    path == "/api/v1/users/me/home" -> MockResponse().setBody(home)
                    path == "/api/v1/surveys" -> MockResponse().setBody(surveys)
                    path == "/api/v1/attendances/with-daily-log" -> {
                        onPost()
                        postResponses.removeFirstOrNull() ?: MockResponse().setResponseCode(201).setBody(created)
                    }
                    path.startsWith("/api/v1/attendances") ->
                        attendanceReads.removeFirstOrNull() ?: MockResponse().setBody(noAttendance)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun posts() = seen.filter { it.method == "POST" && it.path == "/api/v1/attendances/with-daily-log" }

    private fun runner(): AutoSubmitRunner {
        val sessions = object : SessionStore {
            var current: AuthSession? = AuthSession(jwt(), "cf=1", "Agent/1", null)
            override fun saveSession(accessToken: String, cookieHeader: String, userAgent: String) = Unit
            override fun updateAccessToken(accessToken: String) {
                current = current?.copy(accessToken = accessToken)
            }
            override fun getSession(): AuthSession? = current
            override fun saveUserHash(userHash: String) = Unit
            override fun getUserHash(): String? = null
            override fun clear() {
                current = null
            }
        }
        val client = MonevApiClient(
            sessionStore = sessions,
            okHttpClient = OkHttpClient.Builder().readTimeout(java.time.Duration.ofSeconds(5)).build(),
            baseUrl = server.url("/api/v1").toString(),
            epochSecondsProvider = { 1_765_200_000L },
            frontendBaseUrl = server.url("/").toString(),
        )
        return AutoSubmitRunner(client, store) { nowMs }
    }

    private fun jwt(): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return enc.encodeToString("""{"alg":"HS256"}""".toByteArray()) + "." +
            enc.encodeToString("""{"exp":1765210000}""".toByteArray()) + ".sig"
    }

    // ---- happy path ----------------------------------------------------------------------------

    @Test
    fun `sends one POST with the build id header and no location, then records success`() = runTest {
        val report = runner().run(AutoSubmitTrigger.SCHEDULED)

        assertEquals(AutoSubmitReport.Submitted("2026-12-09", verified = false), report)
        val post = posts().single()
        assertEquals("abc123-production", post.getHeader("X-Frontend-Build-Id"))
        assertEquals("Bearer ${jwt()}", post.getHeader("Authorization"))
        assertTrue(post.getHeader("Content-Type").orEmpty().startsWith("application/json"))
        val body = post.body.readUtf8()
        assertTrue(body.contains(""""date":"2026-12-09""""))
        assertTrue(body.contains(""""status":"PRESENT""""))
        assertTrue(body.contains(""""activity_log":"Menyusun rekap"""))
        assertFalse("never sends a location", body.contains("latitude") || body.contains("longitude"))

        assertEquals(AttemptOutcome.SUBMITTED, store.storedSettings.attempt?.outcome)
        assertEquals(draft.fingerprint(), store.storedSettings.lastSubmittedFingerprint)
        assertTrue(store.storedSettings.lastResultSummary.orEmpty().contains("Berhasil"))
        assertEquals("Asia/Jakarta", store.storedSettings.zoneId)
    }

    @Test
    fun `after a success a second run does not post again`() = runTest {
        val runner = runner()
        runner.run(AutoSubmitTrigger.SCHEDULED)
        val second = runner.run(AutoSubmitTrigger.SCHEDULED)

        assertEquals(AutoSubmitReport.Skipped(SkipReason.ALREADY_ATTEMPTED), second)
        assertEquals(1, posts().size)
    }

    // ---- pre-flight skips: nothing is posted ---------------------------------------------------

    @Test
    fun `stays out when the feature is off or the user skipped today`() = runTest {
        store.storedSettings = store.storedSettings.copy(enabled = false)
        assertEquals(AutoSubmitReport.Skipped(SkipReason.NOT_ENABLED), runner().run(AutoSubmitTrigger.SCHEDULED))

        store.storedSettings = AutoSubmitSettings(enabled = true, skipDate = "2026-12-09")
        assertEquals(AutoSubmitReport.Skipped(SkipReason.SKIPPED_BY_USER), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertTrue(posts().isEmpty())
    }

    @Test
    fun `stays out when the day is already filled, a holiday or an off day`() = runTest {
        val cases = mapOf(
            """{"data":{"date":"2026-12-09","has_attendance":true,"is_holiday":false,"is_scheduled_off_day":false}}""" to SkipReason.ALREADY_FILLED,
            """{"data":{"date":"2026-12-09","has_attendance":false,"is_holiday":true,"is_scheduled_off_day":false}}""" to SkipReason.HOLIDAY,
            """{"data":{"date":"2026-12-09","has_attendance":false,"is_holiday":false,"is_scheduled_off_day":true}}""" to SkipReason.OFF_DAY,
        )
        for ((body, reason) in cases) {
            home = body
            store.storedSettings = AutoSubmitSettings(enabled = true)
            assertEquals(AutoSubmitReport.Skipped(reason), runner().run(AutoSubmitTrigger.SCHEDULED))
        }
        assertTrue(posts().isEmpty())
    }

    @Test
    fun `stays out while a survey blocks attendance`() = runTest {
        surveys = """{"data":[{"id":"1","type":"PARTICIPANT_END_OF_PROGRAM","state":"OPEN","blocks_attendance":true}]}"""
        assertEquals(AutoSubmitReport.Skipped(SkipReason.SURVEY_BLOCKS), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertTrue(posts().isEmpty())
    }

    @Test
    fun `refuses a missing, stale, short or repeated draft`() = runTest {
        store.storedDraft = null
        assertEquals(AutoSubmitReport.Skipped(SkipReason.NO_DRAFT), runner().run(AutoSubmitTrigger.SCHEDULED))

        store.storedDraft = draft.copy(date = "2026-12-08")
        assertEquals(AutoSubmitReport.Skipped(SkipReason.DRAFT_NOT_TODAY), runner().run(AutoSubmitTrigger.SCHEDULED))

        store.storedDraft = draft.copy(obstacles = "terlalu pendek")
        assertEquals(AutoSubmitReport.Skipped(SkipReason.DRAFT_TOO_SHORT), runner().run(AutoSubmitTrigger.SCHEDULED))

        store.storedDraft = draft
        store.storedSettings = store.storedSettings.copy(lastSubmittedFingerprint = draft.fingerprint())
        assertEquals(AutoSubmitReport.Skipped(SkipReason.DRAFT_DUPLICATE), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertTrue(posts().isEmpty())
    }

    @Test
    fun `an inactive participant is left alone`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen.add(request)
                return if (request.path == "/api/v1/users/me") {
                    MockResponse().setBody(me.replace("\"active_internship\":true", "\"active_internship\":false"))
                } else {
                    MockResponse().setBody(home)
                }
            }
        }
        assertEquals(AutoSubmitReport.Skipped(SkipReason.INACTIVE), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertTrue(posts().isEmpty())
    }

    // ---- time window ---------------------------------------------------------------------------

    @Test
    fun `reports GAGAL instead of posting when it is too late`() = runTest {
        nowMs = at(23, 58)

        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed

        assertEquals(FailureKind.TOO_LATE, report.kind)
        assertEquals(60L, report.secondsLeft)
        assertTrue(posts().isEmpty())
        assertNull("no marker when nothing was attempted", store.storedSettings.attempt)
    }

    @Test
    fun `ignores an early scheduled alarm but lets the user send manually`() = runTest {
        nowMs = at(23, 30)
        assertEquals(AutoSubmitReport.Skipped(SkipReason.TOO_EARLY), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertTrue(posts().isEmpty())

        assertTrue(runner().run(AutoSubmitTrigger.MANUAL) is AutoSubmitReport.Submitted)
        assertEquals(1, posts().size)
    }

    // ---- dry run -------------------------------------------------------------------------------

    @Test
    fun `dry run checks everything and shows the request but never posts or marks an attempt`() = runTest {
        store.storedSettings = AutoSubmitSettings(enabled = false)
        nowMs = at(12, 0)

        val report = runner().run(AutoSubmitTrigger.DRY_RUN) as AutoSubmitReport.DryRun

        assertTrue(report.requestBody.contains("\"status\": \"PRESENT\""))
        assertTrue(report.requestBody.contains("\"date\": \"2026-12-09\""))
        assertFalse(report.requestBody.contains("latitude"))
        assertTrue(report.checks.isNotEmpty())
        assertTrue(posts().isEmpty())
        assertNull(store.storedSettings.attempt)
        assertNull(store.storedSettings.lastResultSummary)
    }

    // ---- failures and the "never double submit" rules -----------------------------------------

    @Test
    fun `a 5xx followed by a read-back that finds the record counts as submitted without a second POST`() = runTest {
        postResponses.add(MockResponse().setResponseCode(502).setBody("""{"message":"bad gateway"}"""))
        attendanceReads.add(MockResponse().setBody(oneAttendance))

        val report = runner().run(AutoSubmitTrigger.SCHEDULED)

        assertEquals(AutoSubmitReport.Submitted("2026-12-09", verified = true), report)
        assertEquals(1, posts().size)
    }

    @Test
    fun `a dropped connection is verified by reading back, not by posting again`() = runTest {
        postResponses.add(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        attendanceReads.add(MockResponse().setBody(oneAttendance))

        val report = runner().run(AutoSubmitTrigger.SCHEDULED)

        assertEquals(AutoSubmitReport.Submitted("2026-12-09", verified = true), report)
        assertEquals(1, posts().size)
    }

    @Test
    fun `when the record is absent after a failure it retries exactly once, then reports`() = runTest {
        postResponses.add(MockResponse().setResponseCode(503).setBody("{}"))
        postResponses.add(MockResponse().setResponseCode(503).setBody("{}"))

        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed

        assertEquals(FailureKind.UNKNOWN_OUTCOME, report.kind)
        assertEquals(2, posts().size)
        assertTrue("keeps the last status for the support trace", report.message.contains("HTTP 503"))
        assertEquals(AttemptOutcome.STARTED, store.storedSettings.attempt?.outcome)
        assertTrue(store.storedSettings.lastResultSummary.orEmpty().startsWith(store.storedSettings.lastResultSummary.orEmpty().take(1)))
        assertTrue(store.storedSettings.lastResultSummary.orEmpty().contains("GAGAL"))

        // The marker now blocks any further automatic attempt today.
        assertEquals(AutoSubmitReport.Skipped(SkipReason.ALREADY_ATTEMPTED), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertEquals(2, posts().size)
    }

    @Test
    fun `the retry succeeds when the first POST was lost and the record is absent`() = runTest {
        postResponses.add(MockResponse().setResponseCode(504).setBody("{}"))
        postResponses.add(MockResponse().setResponseCode(201).setBody(created))

        val report = runner().run(AutoSubmitTrigger.SCHEDULED)

        assertEquals(AutoSubmitReport.Submitted("2026-12-09", verified = false), report)
        assertEquals(2, posts().size)
    }

    @Test
    fun `no retry when too little time is left`() = runTest {
        nowMs = at(23, 56)
        onPost = { nowMs = at(23, 58, 30) }
        postResponses.add(MockResponse().setResponseCode(500).setBody("{}"))

        val report = runner().run(AutoSubmitTrigger.MANUAL) as AutoSubmitReport.Failed

        assertEquals(FailureKind.UNKNOWN_OUTCOME, report.kind)
        assertEquals(30L, report.secondsLeft)
        assertEquals(1, posts().size)
    }

    @Test
    fun `if the read-back itself fails the outcome is unknown and nothing more is sent`() = runTest {
        postResponses.add(MockResponse().setResponseCode(500).setBody("{}"))
        attendanceReads.add(MockResponse().setResponseCode(500).setBody("{}"))

        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed

        assertEquals(FailureKind.UNKNOWN_OUTCOME, report.kind)
        assertTrue(report.message.contains("portal"))
        assertEquals(1, posts().size)
    }

    @Test
    fun `a validation rejection is final - no read-back, no retry, and the marker blocks later runs`() = runTest {
        postResponses.add(
            MockResponse().setResponseCode(422).setHeader("x-request-id", "req-abc-123")
                .setBody("""{"error_code":"VALIDATION","message":"activity_log too short"}"""),
        )

        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed

        assertEquals(FailureKind.REJECTED, report.kind)
        assertTrue(report.message.contains("activity_log too short"))
        assertTrue("shows the HTTP status", report.message.contains("HTTP 422"))
        assertTrue("shows the request id for support", report.message.contains("req-abc-123"))
        assertEquals(1, posts().size)
        assertTrue(seen.none { it.method == "GET" && it.path.orEmpty().startsWith("/api/v1/attendances") })
        assertEquals(AttemptOutcome.REJECTED, store.storedSettings.attempt?.outcome)
        assertEquals(AutoSubmitReport.Skipped(SkipReason.ALREADY_ATTEMPTED), runner().run(AutoSubmitTrigger.SCHEDULED))
    }

    @Test
    fun `a 409 is confirmed by reading back and never re-posted`() = runTest {
        postResponses.add(MockResponse().setResponseCode(409).setBody("""{"message":"already exists"}"""))
        attendanceReads.add(MockResponse().setBody(oneAttendance))
        assertEquals(AutoSubmitReport.Submitted("2026-12-09", verified = true), runner().run(AutoSubmitTrigger.SCHEDULED))
        assertEquals(1, posts().size)

        seen.clear()
        store.storedSettings = AutoSubmitSettings(enabled = true)
        postResponses.add(MockResponse().setResponseCode(409).setBody("""{"message":"conflict"}"""))
        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed
        assertEquals(FailureKind.REJECTED, report.kind)
        assertEquals(1, posts().size)
    }

    @Test
    fun `an expired session is reported and nothing is posted`() = runTest {
        unauthorized = true

        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed

        assertEquals(FailureKind.SESSION_EXPIRED, report.kind)
        assertTrue(posts().isEmpty())
    }

    @Test
    fun `an unreachable Monev during the pre-flight is a failure, not a guess`() = runTest {
        server.shutdown()

        val report = runner().run(AutoSubmitTrigger.SCHEDULED) as AutoSubmitReport.Failed

        assertEquals(FailureKind.PREFLIGHT_UNAVAILABLE, report.kind)
    }

    // ---- last-call pre-flight ------------------------------------------------------------------

    @Test
    fun `preflight asks for attention with a preview when a valid draft is waiting`() = runTest {
        val result = runner().preflight() as AutoSubmitPreflight.NeedsAttention

        assertTrue(result.hasDraft)
        assertTrue(result.draftPreview.orEmpty().startsWith("Menyusun rekap"))
        assertTrue(posts().isEmpty())
    }

    @Test
    fun `preflight raises an urgent alert without a draft and stays quiet when the day is done`() = runTest {
        store.storedDraft = null
        val urgent = runner().preflight() as AutoSubmitPreflight.NeedsAttention
        assertFalse(urgent.hasDraft)
        assertEquals(SkipReason.NO_DRAFT, urgent.skipReason)

        store.storedDraft = draft
        home = """{"data":{"date":"2026-12-09","has_attendance":true,"is_holiday":false,"is_scheduled_off_day":false}}"""
        assertEquals(AutoSubmitPreflight.Nothing(SkipReason.ALREADY_FILLED), runner().preflight())

        store.storedSettings = AutoSubmitSettings(enabled = true, skipDate = "2026-12-09")
        home = """{"data":{"date":"2026-12-09","has_attendance":false,"is_holiday":false,"is_scheduled_off_day":false}}"""
        assertEquals(AutoSubmitPreflight.Nothing(SkipReason.SKIPPED_BY_USER), runner().preflight())
        assertNotNull(store.storedSettings)
    }

    @Test
    fun `a marker written before the POST exists even if the process dies mid-request`() = runTest {
        // The marker is persisted before the POST, so the POST handler can already observe it.
        var markerSeenDuringPost: AutoSubmitAttempt? = null
        onPost = { markerSeenDuringPost = store.storedSettings.attempt }

        runner().run(AutoSubmitTrigger.SCHEDULED)

        assertEquals(AttemptOutcome.STARTED, markerSeenDuringPost?.outcome)
        assertEquals("2026-12-09", markerSeenDuringPost?.date)
    }
}
