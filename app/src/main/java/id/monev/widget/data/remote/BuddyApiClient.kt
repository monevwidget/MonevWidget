package id.monev.widget.data.remote

import id.monev.widget.BuildConfig
import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.domain.repository.BuddyApiException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Handle plus secret issued by `POST /api/buddy/register`; sent as `Authorization: Buddy <handle>.<secret>`. */
data class BuddyCredentials(
    val handle: String,
    val secret: String,
)

@Serializable
data class BuddyProfileDto(
    val handle: String,
    val nickname: String,
    val supporter: Boolean = false,
    @SerialName("friend_limit") val friendLimit: Int = 5,
)

@Serializable
data class BuddyRegisterDto(
    val handle: String,
    val secret: String,
    val nickname: String,
    val supporter: Boolean = false,
    @SerialName("friend_limit") val friendLimit: Int = 5,
)

@Serializable
data class BuddyFriendStatusDto(
    val date: String,
    val status: String,
    val streak: Int = 0,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class BuddyFriendDto(
    val handle: String,
    val nickname: String,
    val status: BuddyFriendStatusDto? = null,
)

@Serializable
data class BuddyPendingDto(
    val from: String,
    val nickname: String,
    val at: String,
)

@Serializable
data class BuddyFriendsDto(
    val me: BuddyProfileDto,
    val friends: List<BuddyFriendDto> = emptyList(),
    @SerialName("pending_in") val pendingIn: List<BuddyPendingDto> = emptyList(),
)

@Serializable
private data class BuddyStatusAckDto(
    val ok: Boolean = true,
    val changed: Boolean = true,
)

@Serializable
private data class BuddyErrorDto(
    val error: String? = null,
    val message: String? = null,
)

/** HTTP client for the `/api/buddy` routes on the same Cloudflare Worker that serves donations. */
class BuddyApiClient(
    private val okHttpClient: OkHttpClient = MonevApiClient.defaultOkHttpClient(),
    baseUrl: String = BuildConfig.DONATION_API_BASE,
    private val json: Json = DEFAULT_JSON,
) {
    private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    /**
     * A version 2 license token only counts with a [proof] signed by the phone it is bound to; without one
     * the account is still created, as a non-supporter.
     */
    suspend fun register(nickname: String, licenseToken: String?, proof: DeviceProof? = null): BuddyRegisterDto {
        val body = buildJsonObject {
            put("nickname", nickname)
            if (!licenseToken.isNullOrBlank()) {
                put("license_token", licenseToken)
                putProof(proof)
            }
        }
        return send("POST", "register", null, body, BuddyRegisterDto.serializer())
    }

    suspend fun updateProfile(
        credentials: BuddyCredentials,
        nickname: String? = null,
        licenseToken: String? = null,
        proof: DeviceProof? = null,
    ): BuddyProfileDto {
        val body = buildJsonObject {
            if (nickname != null) put("nickname", nickname)
            if (licenseToken != null) {
                put("license_token", licenseToken)
                putProof(proof)
            }
        }
        return send("POST", "profile", credentials, body, BuddyProfileDto.serializer())
    }

    private fun JsonObjectBuilder.putProof(proof: DeviceProof?) {
        if (proof != null) {
            put("device_ts", proof.timestampMillis)
            put("device_sig", proof.signature)
        }
    }

    /** Returns true when the server stored a new value (false = it already had the same one). */
    suspend fun pushStatus(credentials: BuddyCredentials, date: String, status: String, streak: Int): Boolean {
        val body = buildJsonObject {
            put("date", date)
            put("status", status)
            put("streak", streak)
        }
        return send("POST", "status", credentials, body, BuddyStatusAckDto.serializer()).changed
    }

    suspend fun friends(credentials: BuddyCredentials): BuddyFriendsDto =
        send("GET", "friends", credentials, null, BuddyFriendsDto.serializer())

    suspend fun requestFriend(credentials: BuddyCredentials, code: String) {
        send("POST", "request", credentials, buildJsonObject { put("code", code) }, BuddyStatusAckDto.serializer())
    }

    suspend fun respond(credentials: BuddyCredentials, from: String, accept: Boolean) {
        val body = buildJsonObject {
            put("from", from)
            put("accept", JsonPrimitive(accept))
        }
        send("POST", "respond", credentials, body, BuddyStatusAckDto.serializer())
    }

    suspend fun unlink(credentials: BuddyCredentials, handle: String) {
        send("POST", "unlink", credentials, buildJsonObject { put("handle", handle) }, BuddyStatusAckDto.serializer())
    }

    suspend fun leave(credentials: BuddyCredentials) {
        send("POST", "leave", credentials, JsonObject(emptyMap()), BuddyStatusAckDto.serializer())
    }

    private suspend fun <T> send(
        method: String,
        route: String,
        credentials: BuddyCredentials?,
        body: JsonObject?,
        serializer: KSerializer<T>,
    ): T {
        val url = normalizedBaseUrl.toHttpUrl().newBuilder().addPathSegments("api/buddy/$route").build()
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (credentials != null) {
            builder.header("Authorization", "Buddy ${credentials.handle}.${credentials.secret}")
        }
        if (method == "GET") {
            builder.get()
        } else {
            builder.post((body ?: JsonObject(emptyMap())).toString().toRequestBody(JSON_MEDIA_TYPE))
        }

        val response = okHttpClient.executeSuspended(builder.build(), "Tidak dapat terhubung ke server Tracking Teman.")
        if (!response.isSuccessful) {
            throw parseError(response.code, response.body)
        }
        return try {
            json.decodeFromString(serializer, response.body)
        } catch (e: Exception) {
            throw BuddyApiException(500, null, "Respons Tracking Teman tidak valid: ${e.message ?: "format salah"}")
        }
    }

    private fun parseError(statusCode: Int, body: String): BuddyApiException {
        val parsed = runCatching { json.decodeFromString(BuddyErrorDto.serializer(), body) }.getOrNull()
        val message = parsed?.message?.trim()?.takeIf { it.isNotEmpty() } ?: "HTTP $statusCode"
        return BuddyApiException(statusCode = statusCode, errorCode = parsed?.error, message = message)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
