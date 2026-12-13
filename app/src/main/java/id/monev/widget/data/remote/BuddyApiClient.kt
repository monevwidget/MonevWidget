package id.monev.widget.data.remote

import id.monev.widget.BuildConfig
import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.FREE_GROUP_SEAT_LIMIT
import id.monev.widget.domain.repository.MAX_OWNED_GROUPS_FREE
import id.monev.widget.domain.repository.ThemeCatalog
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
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
    @SerialName("theme_id") val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    @SerialName("friend_limit") val friendLimit: Int = FREE_GROUP_SEAT_LIMIT,
    @SerialName("max_owned_groups") val maxOwnedGroups: Int = MAX_OWNED_GROUPS_FREE,
)

@Serializable
data class BuddyRegisterDto(
    val handle: String,
    val secret: String,
    val nickname: String,
    val supporter: Boolean = false,
    @SerialName("theme_id") val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    @SerialName("friend_limit") val friendLimit: Int = FREE_GROUP_SEAT_LIMIT,
    @SerialName("max_owned_groups") val maxOwnedGroups: Int = MAX_OWNED_GROUPS_FREE,
)

@Serializable
data class BuddyGroupMemberStatusDto(
    val date: String,
    val status: String,
    val streak: Int = 0,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class BuddyGroupMemberDto(
    val handle: String,
    val nickname: String,
    @SerialName("theme_id") val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val status: BuddyGroupMemberStatusDto? = null,
)

@Serializable
data class BuddyGroupDto(
    @SerialName("group_id") val groupId: String,
    val name: String,
    @SerialName("owner_handle") val ownerHandle: String,
    @SerialName("seat_limit") val seatLimit: Int = FREE_GROUP_SEAT_LIMIT,
    @SerialName("created_at") val createdAt: String = "",
    val members: List<BuddyGroupMemberDto> = emptyList(),
)

@Serializable
data class BuddyGroupsDto(
    val me: BuddyProfileDto,
    val groups: List<BuddyGroupDto> = emptyList(),
)

@Serializable
private data class BuddyCreateGroupResponseDto(
    val group: BuddyGroupDto,
)

@Serializable
private data class BuddyJoinGroupResponseDto(
    val ok: Boolean = true,
    @SerialName("group_id") val groupId: String,
)

@Serializable
private data class BuddyRotateGroupResponseDto(
    val ok: Boolean = true,
    @SerialName("old_group_id") val oldGroupId: String,
    @SerialName("group_id") val groupId: String,
)

@Serializable
private data class BuddyStatusAckDto(
    val ok: Boolean = true,
    val changed: Boolean = true,
    @SerialName("theme_id") val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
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
    suspend fun register(
        nickname: String,
        licenseToken: String?,
        proof: DeviceProof? = null,
        themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    ): BuddyRegisterDto {
        val body = buildJsonObject {
            put("nickname", nickname)
            put("theme_id", themeId)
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
        themeId: String? = null,
    ): BuddyProfileDto {
        val body = buildJsonObject {
            if (nickname != null) put("nickname", nickname)
            if (themeId != null) put("theme_id", themeId)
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
    suspend fun pushStatus(
        credentials: BuddyCredentials,
        date: String,
        status: String,
        streak: Int,
        themeId: String? = null,
    ): Boolean {
        val body = buildJsonObject {
            put("date", date)
            put("status", status)
            put("streak", streak)
            if (themeId != null) put("theme_id", themeId)
        }
        return send("POST", "status", credentials, body, BuddyStatusAckDto.serializer()).changed
    }

    suspend fun groups(credentials: BuddyCredentials): BuddyGroupsDto =
        send("GET", "groups", credentials, null, BuddyGroupsDto.serializer())

    suspend fun createGroup(credentials: BuddyCredentials, name: String): BuddyGroupDto =
        send("POST", "groups/create", credentials, buildJsonObject { put("name", name) }, BuddyCreateGroupResponseDto.serializer()).group

    suspend fun joinGroup(credentials: BuddyCredentials, code: String): String =
        send("POST", "groups/join", credentials, buildJsonObject { put("code", code) }, BuddyJoinGroupResponseDto.serializer()).groupId

    suspend fun leaveGroup(credentials: BuddyCredentials, groupId: String) {
        send("POST", "groups/leave", credentials, buildJsonObject { put("group_id", groupId) }, BuddyStatusAckDto.serializer())
    }

    suspend fun rotateGroup(credentials: BuddyCredentials, groupId: String): String =
        send("POST", "groups/rotate", credentials, buildJsonObject { put("group_id", groupId) }, BuddyRotateGroupResponseDto.serializer()).groupId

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
