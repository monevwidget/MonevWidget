package id.monev.widget.data.remote

import id.monev.widget.data.local.AuthSession
import id.monev.widget.data.local.SessionStore
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.usecase.HolidayRecord
import id.monev.widget.domain.usecase.MonevStatsCalculator
import java.time.LocalDate
import java.time.YearMonth
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * HTTP client for the Monev MagangHub Kemnaker REST API.
 *
 * Handles WAF cookie + User-Agent forwarding, `Set-Cookie` rotation persistence,
 * proactive JWT expiry checks (`exp <= now + 60`), single-flight synchronized
 * `POST /auth/refresh` (without `Authorization` header), optional WebView SSO
 * silent re-auth fallback, and 401 retry-once.
 */
class MonevApiClient(
    private val sessionStore: SessionStore,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    baseUrl: String = DEFAULT_BASE_URL,
    private val json: Json = DEFAULT_JSON,
    private val epochSecondsProvider: () -> Long = { System.currentTimeMillis() / 1000L },
    frontendBaseUrl: String = DEFAULT_FRONTEND_URL,
    private val cookieSync: SessionCookieSync = NoOpSessionCookieSync,
    private val silentSessionRefresher: SilentSessionRefresher = NoOpSilentSessionRefresher,
) {
    private val normalizedFrontendUrl: String = frontendBaseUrl.trimEnd('/')

    /**
     * Same client (shared pool and dispatcher) without OkHttp's silent retry on connection failure.
     * That retry would re-send a POST whose first copy may already have been processed; the caller must
     * decide what to do after an uncertain write, never the HTTP stack.
     */
    private val writeClient: OkHttpClient by lazy { okHttpClient.newBuilder().retryOnConnectionFailure(false).build() }
    private val normalizedBaseUrl: String = baseUrl.trimEnd('/')
    private val apiOriginUrl: String by lazy {
        val parsed = normalizedBaseUrl.toHttpUrl()
        val defaultPort = if (parsed.isHttps) 443 else 80
        if (parsed.port == defaultPort) {
            "${parsed.scheme}://${parsed.host}"
        } else {
            "${parsed.scheme}://${parsed.host}:${parsed.port}"
        }
    }
    private val refreshMutex = Mutex()
    private var lastSilentUnavailableEpochSeconds: Long? = null

    suspend fun getMe(): UserProfileDto {
        val url = endpointUrl("users", "me")
        val body = executeAuthenticatedGet(url)
        return decode(ApiResponse.serializer(UserProfileDto.serializer()), body).data
    }

    suspend fun getHome(): HomeStatusDto {
        val url = endpointUrl("users", "me", "home")
        val body = executeAuthenticatedGet(url)
        return decode(ApiResponse.serializer(HomeStatusDto.serializer()), body).data
    }

    suspend fun getAttendances(
        participantId: String,
        startDate: String,
        endDate: String,
        limit: Int = DEFAULT_ATTENDANCE_LIMIT,
    ): List<AttendanceDto> {
        val collected = mutableListOf<AttendanceDto>()
        var page = 1
        while (true) {
            val url = endpointUrl("attendances").newBuilder()
                .addQueryParameter("participant_id", participantId)
                .addQueryParameter("start_date", startDate)
                .addQueryParameter("end_date", endDate)
                .addQueryParameter("limit", limit.toString())
                .apply {
                    if (page > 1) {
                        addQueryParameter("page", page.toString())
                    }
                }
                .build()
            val body = executeAuthenticatedGet(url)
            val parsed = decode(PaginatedApiResponse.serializer(AttendanceDto.serializer()), body)
            collected.addAll(parsed.data)
            if (parsed.data.isEmpty() || parsed.total <= 0 || collected.size >= parsed.total) {
                break
            }
            page++
        }
        return collected
    }

    suspend fun getDailyLogsForMonth(
        participantId: String,
        monthFirstDay: String,
        limit: Int = DEFAULT_DAILY_LOG_LIMIT,
    ): List<DailyLogDto> {
        val url = endpointUrl("daily-logs").newBuilder()
            .addQueryParameter("participant_id", participantId)
            .addQueryParameter("date", monthFirstDay)
            .addQueryParameter("limit", limit.toString())
            .build()
        val body = executeAuthenticatedGet(url)
        return decode(PaginatedApiResponse.serializer(DailyLogDto.serializer()), body).data
    }

    suspend fun getDailyLogsInRange(
        participantId: String,
        startDate: LocalDate,
        endDate: LocalDate,
    ): List<DailyLogDto> {
        if (endDate.isBefore(startDate)) return emptyList()
        val months = buildList {
            var current = YearMonth.from(startDate)
            val last = YearMonth.from(endDate)
            while (!current.isAfter(last)) {
                add(current.atDay(1).toString())
                current = current.plusMonths(1)
            }
        }
        return coroutineScope {
            months.map { monthDate ->
                async { getDailyLogsForMonth(participantId, monthDate) }
            }.awaitAll().flatten()
        }
    }

    suspend fun getSurveys(): List<SurveyDto> {
        val body = executeAuthenticatedGet(endpointUrl("surveys"))
        return decode(ApiResponse.serializer(ListSerializer(SurveyDto.serializer())), body).data
    }

    /**
     * The build id the official web app sends as `X-Frontend-Build-Id`, read from the frontend origin's
     * `/version.json`. Returns null on any failure: callers then send without the header.
     */
    suspend fun fetchFrontendBuildId(): String? {
        val request = Request.Builder()
            .url("$normalizedFrontendUrl/version.json")
            .get()
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()
        return try {
            val response = okHttpClient.executeSuspended(request, NETWORK_ERROR_MESSAGE)
            if (!response.isSuccessful) return null
            json.decodeFromString(FrontendVersionDto.serializer(), response.body).buildId?.takeIf { it.isNotBlank() }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * `POST /attendances/with-daily-log`: one request creates the attendance and the daily log (both `SUBMITTED`).
     * Not retried here beyond the single safe retry after a 401 (the server rejected the token before doing anything).
     * Any other failure is the caller's to interpret: a timeout or 5xx does NOT prove the record was not created.
     */
    suspend fun createAttendanceWithDailyLog(
        request: AttendanceWithLogRequest,
        frontendBuildId: String? = null,
    ): AttendanceCreatedDto {
        val payload = json.encodeToString(AttendanceWithLogRequest.serializer(), request)
        val extra = if (frontendBuildId.isNullOrBlank()) emptyMap() else mapOf("X-Frontend-Build-Id" to frontendBuildId)
        val body = executeAuthenticated(endpointUrl("attendances", "with-daily-log"), payload, extra)
        return decode(ApiResponse.serializer(AttendanceCreatedDto.serializer()), body).data
    }

    suspend fun fetchAllHolidays(limit: Int = DEFAULT_HOLIDAY_LIMIT): List<HolidayDto> {
        val collected = mutableListOf<HolidayDto>()
        var page = 1
        while (true) {
            val url = endpointUrl("holidays").newBuilder()
                .addQueryParameter("page", page.toString())
                .addQueryParameter("limit", limit.toString())
                .build()
            val body = executeAuthenticatedGet(url)
            val parsed = decode(PaginatedApiResponse.serializer(HolidayDto.serializer()), body)
            collected.addAll(parsed.data)
            if (parsed.data.isEmpty() || parsed.total <= 0 || collected.size >= parsed.total) {
                break
            }
            page++
        }
        return collected
    }

    suspend fun getFilteredHolidays(
        provinceCode: String?,
        regencyCode: String?,
    ): Map<String, HolidayDto> {
        val allHolidays = fetchAllHolidays()
        val byDateAndName = allHolidays.associateBy {
            "${MonevStatsCalculator.parseLocalDate(it.date)}|${it.scope.trim().uppercase()}|${it.type.trim().uppercase()}|${it.name}"
        }
        val resolved = MonevStatsCalculator.filterAndResolveHolidays(
            holidays = allHolidays.map {
                HolidayRecord(
                    date = it.date,
                    name = it.name,
                    type = it.type,
                    scope = it.scope,
                    provinceCode = it.provinceCode,
                    regencyCode = it.regencyCode,
                )
            },
            provinceCode = provinceCode,
            regencyCode = regencyCode,
        )
        return resolved.mapValues { (date, record) ->
            byDateAndName["$date|${record.scope}|${record.type}|${record.name}"]
                ?: HolidayDto(
                    id = date,
                    date = record.date,
                    name = record.name,
                    type = record.type,
                    scope = record.scope,
                    provinceCode = record.provinceCode,
                    regencyCode = record.regencyCode,
                )
        }
    }

    internal fun isJwtExpiringSoon(
        token: String,
        nowEpochSeconds: Long = epochSecondsProvider(),
        bufferSeconds: Long = JWT_EXPIRY_BUFFER_SECONDS,
    ): Boolean {
        val parts = token.split('.')
        if (parts.size < 2 || parts[1].isBlank()) return false
        return runCatching {
            val decodedBytes = Base64.getUrlDecoder().decode(parts[1])
            val claims = json.decodeFromString(
                JwtClaimsDto.serializer(),
                decodedBytes.toString(Charsets.UTF_8),
            )
            val exp = claims.exp ?: return@runCatching false
            exp <= nowEpochSeconds + bufferSeconds
        }.getOrDefault(false)
    }

    private suspend fun executeAuthenticatedGet(url: HttpUrl): String = executeAuthenticated(url, null)

    /** GET when [jsonBody] is null, otherwise POST with that JSON body. Refreshes the token once on 401. */
    private suspend fun executeAuthenticated(
        url: HttpUrl,
        jsonBody: String?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String {
        val initialSession = sessionStore.getSession()
            ?: throw MonevException.UnauthenticatedException()
        val httpClient = if (jsonBody == null) okHttpClient else writeClient

        var activeToken = initialSession.accessToken
        var triedSilentWebView = false
        if (isJwtExpiringSoon(activeToken)) {
            val proactive = refreshAccessToken(failedToken = activeToken)
            activeToken = proactive.accessToken
            triedSilentWebView = proactive.usedSilentWebView
        }

        val currentSession = sessionStore.getSession() ?: initialSession
        val firstResponse = httpClient.executeSuspended(
            buildRequest(url, activeToken, currentSession, jsonBody, extraHeaders),
            NETWORK_ERROR_MESSAGE,
        )
        persistResponseCookies(url, firstResponse.setCookies)

        if (firstResponse.code == 401 || (!triedSilentWebView && isWafChallenge403(firstResponse))) {
            val refreshOutcome = if (firstResponse.code == 401) {
                refreshAccessToken(failedToken = activeToken, allowSilentWebView = !triedSilentWebView)
            } else {
                refreshAccessToken(
                    failedToken = activeToken,
                    forceSilentWebView = true,
                    allowSilentWebView = true,
                    fallbackResponse = firstResponse,
                )
            }
            triedSilentWebView = triedSilentWebView || refreshOutcome.usedSilentWebView
            val refreshedSession = sessionStore.getSession() ?: currentSession
            val retryResponse = httpClient.executeSuspended(
                buildRequest(url, refreshOutcome.accessToken, refreshedSession, jsonBody, extraHeaders),
                NETWORK_ERROR_MESSAGE,
            )
            persistResponseCookies(url, retryResponse.setCookies)

            if (retryResponse.code == 401) {
                if (!triedSilentWebView) {
                    val silentOutcome = refreshAccessToken(
                        failedToken = refreshOutcome.accessToken,
                        forceSilentWebView = true,
                        allowSilentWebView = true,
                    )
                    val finalSession = sessionStore.getSession() ?: refreshedSession
                    val finalResponse = httpClient.executeSuspended(
                        buildRequest(url, silentOutcome.accessToken, finalSession, jsonBody, extraHeaders),
                        NETWORK_ERROR_MESSAGE,
                    )
                    persistResponseCookies(url, finalResponse.setCookies)
                    if (finalResponse.code == 401) {
                        sessionStore.clear()
                        throw MonevException.SessionExpiredException()
                    }
                    if (!finalResponse.isSuccessful) {
                        throw parseApiException(finalResponse.code, finalResponse.body, finalResponse.requestId)
                    }
                    return finalResponse.body
                }
                sessionStore.clear()
                throw MonevException.SessionExpiredException()
            }
            if (!retryResponse.isSuccessful) {
                throw parseApiException(retryResponse.code, retryResponse.body, retryResponse.requestId)
            }
            return retryResponse.body
        }

        if (!firstResponse.isSuccessful) {
            throw parseApiException(firstResponse.code, firstResponse.body, firstResponse.requestId)
        }
        return firstResponse.body
    }

    private data class RefreshOutcome(
        val accessToken: String,
        val usedSilentWebView: Boolean,
    )

    private suspend fun refreshAccessToken(
        failedToken: String,
        forceSilentWebView: Boolean = false,
        allowSilentWebView: Boolean = true,
        fallbackResponse: RawHttpResponse? = null,
    ): RefreshOutcome = refreshMutex.withLock {
        val currentSession = sessionStore.getSession()
            ?: throw MonevException.SessionExpiredException()

        if (!forceSilentWebView &&
            currentSession.accessToken != failedToken &&
            !isJwtExpiringSoon(currentSession.accessToken)
        ) {
            return@withLock RefreshOutcome(currentSession.accessToken, usedSilentWebView = false)
        }

        if (forceSilentWebView) {
            return@withLock trySilentRefreshOrThrow(
                currentSession = currentSession,
                failedToken = failedToken,
                fallbackResponse = fallbackResponse,
            )
        }

        val refreshUrl = endpointUrl("auth", "refresh")
        val browserCookies = readBrowserCookies(refreshUrl)
        // Prefer the encrypted store first so a rotated cookie saved by OkHttp isn't clobbered by a stale browser copy.
        val initialCookieHeader = SessionCookieHelper.mergeCookieStrings(browserCookies, currentSession.cookieHeader)

        val firstRefreshResponse = executeRefreshPost(refreshUrl, initialCookieHeader, currentSession.userAgent)
        val mergedAfterFirst = SessionCookieHelper.applySetCookies(
            initialCookieHeader,
            firstRefreshResponse.setCookies,
            epochSecondsProvider(),
        )
        if (firstRefreshResponse.setCookies.isNotEmpty()) {
            cookieSync.writeSetCookies(refreshUrl.toString(), firstRefreshResponse.setCookies)
        }

        if (firstRefreshResponse.code in 200..299) {
            val newToken = parseRefreshedAccessToken(firstRefreshResponse.body)
            if (newToken != null) {
                lastSilentUnavailableEpochSeconds = null
                sessionStore.updateSessionTokens(
                    accessToken = newToken,
                    cookieHeader = mergedAfterFirst,
                )
                return@withLock RefreshOutcome(newToken, usedSilentWebView = false)
            }
            if (allowSilentWebView) {
                return@withLock trySilentRefreshOrThrow(
                    currentSession = currentSession.copy(cookieHeader = mergedAfterFirst),
                    failedToken = failedToken,
                    fallbackResponse = null,
                )
            }
            sessionStore.clear()
            throw MonevException.SessionExpiredException()
        }

        if (firstRefreshResponse.code == 401 || firstRefreshResponse.code == 403) {
            // If WebView's CookieManager has newer/different cookies (e.g. refreshed SSO/WAF cookie), retry once with those winning.
            var lastResponse = firstRefreshResponse
            var latestCookies = mergedAfterFirst
            val browserOverlayCookies = SessionCookieHelper.mergeCookieStrings(currentSession.cookieHeader, browserCookies)
            if (browserCookies.isNotBlank() && browserOverlayCookies != initialCookieHeader) {
                val retryRefreshResponse = executeRefreshPost(refreshUrl, browserOverlayCookies, currentSession.userAgent)
                val mergedAfterRetry = SessionCookieHelper.applySetCookies(
                    browserOverlayCookies,
                    retryRefreshResponse.setCookies,
                    epochSecondsProvider(),
                )
                if (retryRefreshResponse.setCookies.isNotEmpty()) {
                    cookieSync.writeSetCookies(refreshUrl.toString(), retryRefreshResponse.setCookies)
                }
                if (retryRefreshResponse.code in 200..299) {
                    val newToken = parseRefreshedAccessToken(retryRefreshResponse.body)
                    if (newToken != null) {
                        lastSilentUnavailableEpochSeconds = null
                        sessionStore.updateSessionTokens(
                            accessToken = newToken,
                            cookieHeader = mergedAfterRetry,
                        )
                        return@withLock RefreshOutcome(newToken, usedSilentWebView = false)
                    }
                    lastResponse = retryRefreshResponse
                    latestCookies = mergedAfterRetry
                } else if (retryRefreshResponse.code == 401 || retryRefreshResponse.code == 403) {
                    lastResponse = retryRefreshResponse
                    latestCookies = mergedAfterRetry
                } else {
                    throw parseApiException(
                        retryRefreshResponse.code,
                        retryRefreshResponse.body,
                        retryRefreshResponse.requestId,
                    )
                }
            }

            if (latestCookies != currentSession.cookieHeader && latestCookies.isNotBlank()) {
                sessionStore.updateSessionTokens(cookieHeader = latestCookies)
            }

            if (allowSilentWebView) {
                val fallback = if (lastResponse.code in 200..299) null else lastResponse
                return@withLock trySilentRefreshOrThrow(
                    currentSession = currentSession.copy(cookieHeader = latestCookies),
                    failedToken = failedToken,
                    fallbackResponse = fallback,
                )
            }
            if (lastResponse.code == 403) {
                throw parseApiException(lastResponse.code, lastResponse.body, lastResponse.requestId)
            }
            sessionStore.clear()
            throw MonevException.SessionExpiredException()
        }

        throw parseApiException(
            firstRefreshResponse.code,
            firstRefreshResponse.body,
            firstRefreshResponse.requestId,
        )
    }

    private suspend fun executeRefreshPost(
        refreshUrl: HttpUrl,
        cookieHeader: String,
        userAgent: String,
    ): RawHttpResponse {
        val requestBuilder = Request.Builder()
            .url(refreshUrl)
            .post(ByteArray(0).toRequestBody(null))
            .header("Accept", "application/json")
            .header("Origin", normalizedFrontendUrl)
            .header("Referer", "$normalizedFrontendUrl/")
        if (cookieHeader.isNotBlank()) {
            requestBuilder.header("Cookie", cookieHeader)
        }
        if (userAgent.isNotBlank()) {
            requestBuilder.header("User-Agent", userAgent)
        }
        return okHttpClient.executeSuspended(requestBuilder.build(), NETWORK_ERROR_MESSAGE)
    }

    private suspend fun trySilentRefreshOrThrow(
        currentSession: AuthSession,
        failedToken: String,
        fallbackResponse: RawHttpResponse?,
    ): RefreshOutcome {
        val nowSeconds = epochSecondsProvider()
        val lastUnavailable = lastSilentUnavailableEpochSeconds
        if (lastUnavailable != null && (nowSeconds - lastUnavailable) in 0 until SILENT_REFRESH_COOLDOWN_SECONDS) {
            throwForUnavailableRefresh(fallbackResponse)
        }

        return when (val result = silentSessionRefresher.refreshSession(failedToken)) {
            is SilentRefreshResult.Refreshed -> {
                lastSilentUnavailableEpochSeconds = null
                val mergedCookies = SessionCookieHelper.mergeCookieStrings(
                    currentSession.cookieHeader,
                    result.cookieHeader,
                )
                val effectiveUserAgent = result.userAgent.ifBlank { currentSession.userAgent }
                sessionStore.updateSessionTokens(
                    accessToken = result.accessToken,
                    cookieHeader = mergedCookies,
                    userAgent = effectiveUserAgent,
                )
                RefreshOutcome(result.accessToken, usedSilentWebView = true)
            }

            SilentRefreshResult.InteractiveLoginRequired -> {
                lastSilentUnavailableEpochSeconds = null
                sessionStore.clear()
                throw MonevException.SessionExpiredException()
            }

            SilentRefreshResult.NotConfigured -> {
                if (fallbackResponse?.code == 403) {
                    throw parseApiException(
                        fallbackResponse.code,
                        fallbackResponse.body,
                        fallbackResponse.requestId,
                    )
                }
                sessionStore.clear()
                throw MonevException.SessionExpiredException()
            }

            is SilentRefreshResult.Unavailable -> {
                lastSilentUnavailableEpochSeconds = nowSeconds
                throwForUnavailableRefresh(fallbackResponse)
            }
        }
    }

    private fun throwForUnavailableRefresh(fallbackResponse: RawHttpResponse?): Nothing {
        if (fallbackResponse?.code == 403) {
            throw parseApiException(
                fallbackResponse.code,
                fallbackResponse.body,
                fallbackResponse.requestId,
            )
        }
        throw MonevException.SessionExpiredException()
    }

    private fun parseRefreshedAccessToken(body: String): String? {
        val parsed = runCatching {
            json.decodeFromString(RefreshTokenResponse.serializer(), body)
        }.getOrNull()
        return parsed?.accessToken?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed?.data?.accessToken?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun readBrowserCookies(refreshUrl: HttpUrl): String {
        return cookieSync.readBrowserCookies(
            normalizedFrontendUrl,
            apiOriginUrl,
            refreshUrl.toString(),
        )
    }

    private fun persistResponseCookies(url: HttpUrl, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        cookieSync.writeSetCookies(url.toString(), setCookies)
        val currentSession = sessionStore.getSession() ?: return
        val updatedCookies = SessionCookieHelper.applySetCookies(
            currentSession.cookieHeader,
            setCookies,
            epochSecondsProvider(),
        )
        if (updatedCookies != currentSession.cookieHeader) {
            sessionStore.updateSessionTokens(cookieHeader = updatedCookies)
        }
    }

    private fun isWafChallenge403(response: RawHttpResponse): Boolean {
        if (response.code != 403) return false
        val lowered = response.body.trimStart().lowercase()
        return lowered.startsWith("<!doctype html") ||
            lowered.startsWith("<html") ||
            lowered.contains("just a moment") ||
            lowered.contains("cf-chl") ||
            lowered.contains("attention required")
    }

    private fun buildRequest(
        url: HttpUrl,
        accessToken: String,
        session: AuthSession,
        jsonBody: String?,
        extraHeaders: Map<String, String>,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $accessToken")
        if (jsonBody == null) {
            builder.get()
        } else {
            builder.post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        }
        extraHeaders.forEach { (name, value) -> builder.header(name, value) }
        if (session.cookieHeader.isNotBlank()) {
            builder.header("Cookie", session.cookieHeader)
        }
        if (session.userAgent.isNotBlank()) {
            builder.header("User-Agent", session.userAgent)
        }
        return builder.build()
    }

    private fun endpointUrl(vararg segments: String): HttpUrl {
        val builder = normalizedBaseUrl.toHttpUrl().newBuilder()
        for (segment in segments) {
            builder.addPathSegment(segment)
        }
        return builder.build()
    }

    private fun <T> decode(serializer: KSerializer<T>, body: String): T {
        return try {
            json.decodeFromString(serializer, body)
        } catch (e: Exception) {
            throw MonevException.ApiException(
                statusCode = 500,
                message = "Gagal mem-parsing respons server Monev: ${e.message ?: "format tidak valid"}",
            )
        }
    }

    private fun parseApiException(statusCode: Int, body: String, requestId: String? = null): MonevException.ApiException {
        val parsed = runCatching {
            json.decodeFromString(ApiErrorResponse.serializer(), body)
        }.getOrNull()
        val msg = buildString {
            val codeTag = parsed?.errorCode?.trim()?.takeIf { it.isNotEmpty() }
            val errMsg = parsed?.message?.trim()?.takeIf { it.isNotEmpty() }
            if (codeTag != null) {
                append('[').append(codeTag).append("] ")
            }
            append(errMsg ?: "HTTP $statusCode")
        }
        return MonevException.ApiException(statusCode = statusCode, message = msg, requestId = requestId)
    }

    companion object {
        private const val NETWORK_ERROR_MESSAGE = "Tidak dapat terhubung ke server Monev."
        const val DEFAULT_BASE_URL = "https://monev-api.maganghub.kemnaker.go.id/api/v1"
        const val DEFAULT_FRONTEND_URL = "https://monev.maganghub.kemnaker.go.id"
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        const val JWT_EXPIRY_BUFFER_SECONDS = 60L
        const val SILENT_REFRESH_COOLDOWN_SECONDS = 30L
        const val DEFAULT_ATTENDANCE_LIMIT = 500
        const val DEFAULT_DAILY_LOG_LIMIT = 100
        const val DEFAULT_HOLIDAY_LIMIT = 100

        val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
