package id.monev.widget.data.remote

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Accepts JSON strings and unquoted JSON primitives (such as numeric database IDs) as [String]. */
object FlexibleStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String =
        decodePrimitiveString(decoder)
            ?: throw SerializationException("Expected non-null primitive value for string field")

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }
}

/** Nullable counterpart to [FlexibleStringSerializer] for optional numeric-or-string JSON fields. */
object FlexibleNullableStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleNullableString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String? = decodePrimitiveString(decoder)

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) {
            encoder.encodeNull()
        } else {
            encoder.encodeString(value)
        }
    }
}

private fun decodePrimitiveString(decoder: Decoder): String? {
    val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
    val element = jsonDecoder.decodeJsonElement()
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive
        ?: throw SerializationException("Expected JSON primitive for string field, got ${element::class.simpleName}")
    return primitive.content
}

@Serializable
data class ApiResponse<T>(
    val data: T,
)

@Serializable
data class PaginatedApiResponse<T>(
    val data: List<T> = emptyList(),
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 0,
    val total: Int = 0,
)

@Serializable
data class ApiErrorResponse(
    val status: String? = null,
    val code: Int? = null,
    @SerialName("error_code") val errorCode: String? = null,
    val message: String? = null,
    @SerialName("reference_id") val referenceId: String? = null,
)

@Serializable
data class RefreshTokenResponse(
    @SerialName("access_token") val accessToken: String? = null,
    val data: RefreshTokenData? = null,
)

@Serializable
data class RefreshTokenData(
    @SerialName("access_token") val accessToken: String? = null,
)

@Serializable
data class JwtClaimsDto(
    val exp: Long? = null,
)

@Serializable
data class UserProfileDto(
    @Serializable(with = FlexibleStringSerializer::class) val id: String,
    val name: String = "",
    val email: String? = null,
    @SerialName("phone_number") val phoneNumber: String? = null,
    val phone: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("user_type") val userType: String = "peserta",
    @SerialName("internship_start_date") val internshipStartDate: String? = null,
    @SerialName("internship_end_date") val internshipEndDate: String? = null,
    @SerialName("internship_company") val internshipCompany: String? = null,
    @SerialName("institution_name") val institutionName: String? = null,
    @SerialName("job_role") val jobRole: String? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("internship_batch_id") val internshipBatchId: String? = null,
    @SerialName("internship_batch_name") val internshipBatchName: String? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("program_participant_id") val programParticipantId: String? = null,
    @SerialName("internship_agreement_complete") val internshipAgreementComplete: Boolean? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("internship_location_province_code") val internshipLocationProvinceCode: String? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("internship_location_regency_code") val internshipLocationRegencyCode: String? = null,
    @SerialName("internship_location_regency_name") val internshipLocationRegencyName: String? = null,
    @SerialName("off_days") val offDays: List<String>? = null,
    @SerialName("participant_status") val participantStatus: ParticipantStatusDto? = null,
    @SerialName("upstream_lifecycle") val upstreamLifecycle: UpstreamLifecycleDto? = null,
)

@Serializable
data class ParticipantStatusDto(
    @SerialName("active_internship") val activeInternship: Boolean? = null,
    val reason: String? = null,
    @SerialName("effective_at") val effectiveAt: String? = null,
)

@Serializable
data class UpstreamLifecycleDto(
    val reason: String? = null,
    @SerialName("effective_at") val effectiveAt: String? = null,
    @SerialName("data_issues") val dataIssues: List<String>? = null,
)

@Serializable
data class HomeStatusDto(
    val date: String,
    @SerialName("has_attendance") val hasAttendance: Boolean = false,
    @SerialName("is_holiday") val isHoliday: Boolean = false,
    @SerialName("is_scheduled_off_day") val isScheduledOffDay: Boolean = false,
    val holiday: HomeHolidayDto? = null,
)

@Serializable
data class HomeHolidayDto(
    val name: String? = null,
)

@Serializable
data class AttendanceDto(
    @Serializable(with = FlexibleStringSerializer::class) val id: String,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("participant_id") val participantId: String? = null,
    val date: String,
    val status: String = "",
    @SerialName("approval_status") val approvalStatus: String? = null,
    @SerialName("leave_reason") val leaveReason: String? = null,
    @SerialName("reviewer_notes") val reviewerNotes: String? = null,
    val location: JsonElement? = null,
    @SerialName("location_address") val locationAddress: String? = null,
    @SerialName("requires_unpaid_acknowledgement") val requiresUnpaidAcknowledgement: Boolean? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class DailyLogDto(
    @Serializable(with = FlexibleStringSerializer::class) val id: String,
    val date: String,
    val state: String = "",
    @SerialName("activity_log") val activityLog: String? = null,
    @SerialName("lesson_learned") val lessonLearned: String? = null,
    val obstacles: String? = null,
    @SerialName("reviewer_notes") val reviewerNotes: String? = null,
    @SerialName("location_address") val locationAddress: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

/** An end-of-program or periodic survey; one with [blocksAttendance] stops the check-in form. */
@Serializable
data class SurveyDto(
    @Serializable(with = FlexibleNullableStringSerializer::class) val id: String? = null,
    val type: String = "",
    val state: String = "",
    @SerialName("can_submit") val canSubmit: Boolean = false,
    @SerialName("blocks_attendance") val blocksAttendance: Boolean = false,
)

/** `GET <frontend>/version.json`; the official web app sends [buildId] as `X-Frontend-Build-Id`. */
@Serializable
data class FrontendVersionDto(
    @SerialName("build_id") val buildId: String? = null,
)

/** Body of `POST /attendances/with-daily-log` for a present day. [status] has no default so it is always encoded. */
@Serializable
data class AttendanceWithLogRequest(
    val date: String,
    val status: String,
    @SerialName("activity_log") val activityLog: String,
    @SerialName("lesson_learned") val lessonLearned: String,
    val obstacles: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** Response `data` of `POST /attendances/with-daily-log` (HTTP 201). */
@Serializable
data class AttendanceCreatedDto(
    @Serializable(with = FlexibleStringSerializer::class) val id: String,
    val date: String,
    val status: String = "",
    @SerialName("approval_status") val approvalStatus: String? = null,
    @SerialName("daily_log") val dailyLog: DailyLogDto? = null,
)

@Serializable
data class HolidayDto(
    @Serializable(with = FlexibleStringSerializer::class) val id: String,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("declaration_id") val declarationId: String? = null,
    val date: String,
    val name: String = "",
    val type: String = "NATIONAL",
    val scope: String = "NATIONAL",
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("province_code") val provinceCode: String? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("regency_code") val regencyCode: String? = null,
    val justification: String? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    @SerialName("attachment_file_id") val attachmentFileId: String? = null,
)
