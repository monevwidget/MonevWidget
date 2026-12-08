package id.monev.widget.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
    val id: String,
    val name: String,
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
    @SerialName("internship_batch_id") val internshipBatchId: String? = null,
    @SerialName("internship_batch_name") val internshipBatchName: String? = null,
    @SerialName("program_participant_id") val programParticipantId: String? = null,
    @SerialName("internship_agreement_complete") val internshipAgreementComplete: Boolean? = null,
    @SerialName("internship_location_province_code") val internshipLocationProvinceCode: String? = null,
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
    val id: String,
    @SerialName("participant_id") val participantId: String? = null,
    val date: String,
    val status: String,
    @SerialName("approval_status") val approvalStatus: String? = null,
    @SerialName("leave_reason") val leaveReason: String? = null,
    @SerialName("reviewer_notes") val reviewerNotes: String? = null,
    val location: String? = null,
    @SerialName("location_address") val locationAddress: String? = null,
    @SerialName("requires_unpaid_acknowledgement") val requiresUnpaidAcknowledgement: Boolean? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class DailyLogDto(
    val id: String,
    val date: String,
    val state: String,
    @SerialName("activity_log") val activityLog: String? = null,
    @SerialName("lesson_learned") val lessonLearned: String? = null,
    val obstacles: String? = null,
    @SerialName("reviewer_notes") val reviewerNotes: String? = null,
    @SerialName("location_address") val locationAddress: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class HolidayDto(
    val id: String,
    @SerialName("declaration_id") val declarationId: String? = null,
    val date: String,
    val name: String,
    val type: String,
    val scope: String,
    @SerialName("province_code") val provinceCode: String? = null,
    @SerialName("regency_code") val regencyCode: String? = null,
    val justification: String? = null,
    @SerialName("attachment_file_id") val attachmentFileId: String? = null,
)
