package id.monev.widget.data.remote

import id.monev.widget.BuildConfig
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.MonevException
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
) {
    private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    suspend fun createDonation(userHash: String, tier: ThemeTier): DonationOrder {
        val cleanHash = userHash.trim()
        require(cleanHash.isNotEmpty()) { "userHash wajib diisi." }
        require(tier != ThemeTier.FREE) { "Tier gratis tidak memerlukan donasi." }

        val payload = json.encodeToString(
            DonateCreateRequest.serializer(),
            DonateCreateRequest(userHash = cleanHash, tier = tier.apiId),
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
            throw parseError(response.code, response.body)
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
            throw parseError(response.code, response.body)
        }
        return decode(DonationStatusResult.serializer(), response.body)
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

    private fun parseError(statusCode: Int, body: String): MonevException.ApiException {
        val parsed = runCatching {
            json.decodeFromString(DonationErrorResponse.serializer(), body)
        }.getOrNull()
        val message = buildString {
            val errCode = parsed?.error?.trim()?.takeIf { it.isNotEmpty() }
            val errMsg = parsed?.message?.trim()?.takeIf { it.isNotEmpty() }
            if (errCode != null) {
                append('[').append(errCode).append("] ")
            }
            append(errMsg ?: "HTTP $statusCode")
        }
        return MonevException.ApiException(statusCode = statusCode, message = message)
    }

    @Serializable
    private data class DonateCreateRequest(
        @SerialName("user_hash") val userHash: String,
        val tier: String,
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
