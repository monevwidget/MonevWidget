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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * HTTP client for the Monev MagangHub Kemnaker REST API.
 *
 * Handles WAF cookie + User-Agent forwarding, proactive JWT expiry checks (`exp <= now + 60`),
 * single-flight synchronized `POST /auth/refresh` (without `Authorization` header), and 401 retry-once.
 */
class MonevApiClient(
    private val sessionStore: SessionStore,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    baseUrl: String = DEFAULT_BASE_URL,
    private val json: Json = DEFAULT_JSON,
    private val epochSecondsProvider: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val normalizedBaseUrl: String = baseUrl.trimEnd('/')
    private val refreshMutex = Mutex()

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

    private suspend fun executeAuthenticatedGet(url: HttpUrl): String {
        val initialSession = sessionStore.getSession()
            ?: throw MonevException.UnauthenticatedException()

        var activeToken = initialSession.accessToken
        if (isJwtExpiringSoon(activeToken)) {
            activeToken = refreshAccessToken(failedToken = activeToken)
        }

        val currentSession = sessionStore.getSession() ?: initialSession
        val firstResponse = okHttpClient.executeSuspended(
            buildGetRequest(url, activeToken, currentSession),
            NETWORK_ERROR_MESSAGE,
        )
        if (firstResponse.code == 401) {
            val refreshedToken = refreshAccessToken(failedToken = activeToken)
            val refreshedSession = sessionStore.getSession() ?: currentSession
            val retryResponse = okHttpClient.executeSuspended(
                buildGetRequest(url, refreshedToken, refreshedSession),
                NETWORK_ERROR_MESSAGE,
            )
            if (retryResponse.code == 401) {
                sessionStore.clear()
                throw MonevException.SessionExpiredException()
            }
            if (!retryResponse.isSuccessful) {
                throw parseApiException(retryResponse.code, retryResponse.body)
            }
            return retryResponse.body
        }

        if (!firstResponse.isSuccessful) {
            throw parseApiException(firstResponse.code, firstResponse.body)
        }
        return firstResponse.body
    }

    private suspend fun refreshAccessToken(failedToken: String): String = refreshMutex.withLock {
        val currentSession = sessionStore.getSession()
            ?: throw MonevException.SessionExpiredException()

        if (currentSession.accessToken != failedToken && !isJwtExpiringSoon(currentSession.accessToken)) {
            return@withLock currentSession.accessToken
        }

        val requestBuilder = Request.Builder()
            .url(endpointUrl("auth", "refresh"))
            .post(ByteArray(0).toRequestBody(null))
            .header("Accept", "application/json")
        if (currentSession.cookieHeader.isNotBlank()) {
            requestBuilder.header("Cookie", currentSession.cookieHeader)
        }
        if (currentSession.userAgent.isNotBlank()) {
            requestBuilder.header("User-Agent", currentSession.userAgent)
        }

        val response = okHttpClient.executeSuspended(requestBuilder.build(), NETWORK_ERROR_MESSAGE)
        when (response.code) {
            in 200..299 -> {
                val parsed = runCatching {
                    json.decodeFromString(RefreshTokenResponse.serializer(), response.body)
                }.getOrNull()
                val newToken = parsed?.accessToken?.trim()?.takeIf { it.isNotEmpty() }
                    ?: parsed?.data?.accessToken?.trim()?.takeIf { it.isNotEmpty() }
                if (newToken == null) {
                    sessionStore.clear()
                    throw MonevException.SessionExpiredException()
                }
                sessionStore.updateAccessToken(newToken)
                newToken
            }

            401, 403 -> {
                sessionStore.clear()
                throw MonevException.SessionExpiredException()
            }

            else -> throw parseApiException(response.code, response.body)
        }
    }

    private fun buildGetRequest(
        url: HttpUrl,
        accessToken: String,
        session: AuthSession,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $accessToken")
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

    private fun parseApiException(statusCode: Int, body: String): MonevException.ApiException {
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
        return MonevException.ApiException(statusCode = statusCode, message = msg)
    }

    companion object {
        private const val NETWORK_ERROR_MESSAGE = "Tidak dapat terhubung ke server Monev."
        const val DEFAULT_BASE_URL = "https://monev-api.maganghub.kemnaker.go.id/api/v1"
        const val JWT_EXPIRY_BUFFER_SECONDS = 60L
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
