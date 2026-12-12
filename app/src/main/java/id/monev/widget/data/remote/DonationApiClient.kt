package id.monev.widget.data.remote

import id.monev.widget.BuildConfig
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.LicenseApiClient
import id.monev.widget.domain.repository.LicenseIssued
import id.monev.widget.domain.repository.MonevException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** HTTP client for the Cloudflare Workers Mayar.id donation and license endpoints. */
class DonationApiClient(
    private val okHttpClient: OkHttpClient = MonevApiClient.defaultOkHttpClient(),
    baseUrl: String = BuildConfig.DONATION_API_BASE,
    private val json: Json = DEFAULT_JSON,
) : LicenseApiClient {
    private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    /** [deviceKey] is the public point of the phone that pays; null buys the version 1 license. */
    suspend fun createDonation(userHash: String, tier: ThemeTier, deviceKey: String? = null): DonationOrder {
        val cleanHash = userHash.trim()
        require(cleanHash.isNotEmpty()) { "userHash wajib diisi." }
        require(tier != ThemeTier.FREE) { "Tier gratis tidak memerlukan donasi." }

        val payload = json.encodeToString(
            DonateCreateRequest.serializer(),
            DonateCreateRequest(userHash = cleanHash, tier = tier.apiId, deviceKey = deviceKey?.trim()?.takeIf { it.isNotEmpty() }),
        )
        val url = normalizedBaseUrl.toHttpUrl().newBuilder()
            .addPathSegments("api/donate/create")
            .build()
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()

        val response = okHttpClient.executeSuspended(request, "Tidak dapat terhubung ke server donasi.")
        if (!response.isSuccessful) {
            throw parseError(response.code, response.body, response.requestId)
        }
        return decode(DonationOrder.serializer(), response.body)
    }

    suspend fun checkDonationStatus(transactionId: String): DonationStatusResult {
        val cleanTxId = transactionId.trim()
        require(cleanTxId.isNotEmpty()) { "transactionId wajib diisi." }

        val url = normalizedBaseUrl.toHttpUrl().newBuilder()
            .addPathSegments("api/donate/status")
            .addQueryParameter("tx", cleanTxId)
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()

        val response = okHttpClient.executeSuspended(request, "Tidak dapat terhubung ke server donasi.")
        if (!response.isSuccessful) {
            throw parseError(response.code, response.body, response.requestId)
        }
        return decode(DonationStatusResult.serializer(), response.body)
    }

    override suspend fun refreshLicense(
        licenseToken: String,
        proofTimestampMillis: Long,
        proofSignature: String,
    ): Result<LicenseIssued> = post(
        "api/license/refresh",
        LicenseRefreshRequest.serializer(),
        LicenseRefreshRequest(
            licenseToken = licenseToken.trim(),
            ts = proofTimestampMillis,
            sig = proofSignature,
        ),
    ) { body ->
        val parsed = decode(LicenseRefreshResponse.serializer(), body)
        // The server writes `license_token: null` for a version 1 license and omits it when there is none to send.
        LicenseIssued(
            licenseToken = parsed.licenseToken?.takeIf { it.isNotBlank() },
            expiresAt = parsed.expiresAt,
        )
    }

    override suspend fun restoreLicense(
        userHash: String,
        deviceKey: String,
        reference: String,
        proofTimestampMillis: Long,
        proofSignature: String,
    ): Result<LicenseIssued> = post(
        "api/license/restore",
        LicenseRestoreRequest.serializer(),
        LicenseRestoreRequest(
            userHash = userHash.trim(),
            deviceKey = deviceKey,
            reference = reference,
            ts = proofTimestampMillis,
            sig = proofSignature,
        ),
    ) { body ->
        val parsed = decode(LicenseRestoreResponse.serializer(), body)
        LicenseIssued(
            licenseToken = parsed.licenseToken.takeIf { it.isNotBlank() },
            expiresAt = parsed.expiresAt,
        )
    }

    private suspend fun <Req, Res> post(
        path: String,
        serializer: KSerializer<Req>,
        body: Req,
        map: (String) -> Res,
    ): Result<Res> {
        val url = normalizedBaseUrl.toHttpUrl().newBuilder()
            .addPathSegments(path)
            .build()
        val request = Request.Builder()
            .url(url)
            .post(json.encodeToString(serializer, body).toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()

        return try {
            val response = okHttpClient.executeSuspended(request, "Tidak dapat terhubung ke server donasi.")
            if (!response.isSuccessful) {
                throw parseError(response.code, response.body, response.requestId)
            }
            Result.success(map(response.body))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun <T> decode(serializer: KSerializer<T>, body: String): T {
        return try {
            json.decodeFromString(serializer, body)
        } catch (e: Exception) {
            throw MonevException.ApiException(
                statusCode = 500,
                message = "Gagal mem-parsing respons donasi: ${e.message ?: "format tidak valid"}",
            )
        }
    }

    private fun parseError(
        statusCode: Int,
        body: String,
        requestId: String? = null,
    ): MonevException.ApiException {
        val parsed = runCatching {
            json.decodeFromString(DonationErrorResponse.serializer(), body)
        }.getOrNull()
        val errCode = parsed?.error?.trim()?.takeIf { it.isNotEmpty() }
        val message = buildString {
            if (errCode != null) {
                append('[').append(errCode).append("] ")
            }
            append(parsed?.message?.trim()?.takeIf { it.isNotEmpty() } ?: "HTTP $statusCode")
        }
        return MonevException.ApiException(
            statusCode = statusCode,
            message = message,
            requestId = requestId,
            errorCode = errCode,
        )
    }

    @Serializable
    private data class DonateCreateRequest(
        @SerialName("user_hash") val userHash: String,
        val tier: String,
        /** Sent only for a phone that has a license key; absent means the version 1 license. */
        @SerialName("device_key") val deviceKey: String? = null,
    )

    @Serializable
    private data class LicenseRefreshRequest(
        @SerialName("license_token") val licenseToken: String,
        val ts: Long,
        val sig: String,
    )

    @Serializable
    private data class LicenseRestoreRequest(
        @SerialName("user_hash") val userHash: String,
        @SerialName("device_key") val deviceKey: String,
        val reference: String,
        val ts: Long,
        val sig: String,
    )

    @Serializable
    private data class LicenseRefreshResponse(
        val legacy: Boolean = false,
        @SerialName("license_token") val licenseToken: String? = null,
        @SerialName("expires_at") val expiresAt: String? = null,
    )

    @Serializable
    private data class LicenseRestoreResponse(
        @SerialName("license_token") val licenseToken: String,
        @SerialName("expires_at") val expiresAt: String? = null,
    )

    @Serializable
    private data class DonationErrorResponse(
        val error: String? = null,
        val message: String? = null,
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
