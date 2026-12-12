package id.monev.widget.domain.model

import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Official Monev MagangHub daily attendance/logbook status colors and semantics. */
@Serializable
enum class DayStatus(
    val colorHex: String,
    val colorArgb: Long,
    val displayLabel: String,
) {
    /** Hadir disetujui (#18A05E). */
    APPROVED(
        colorHex = "#18A05E",
        colorArgb = 0xFF18A05EL,
        displayLabel = "Hadir Disetujui",
    ),

    /** Tidak hadir atau ditolak (#D72638). */
    ABSENT_OR_REJECTED(
        colorHex = "#D72638",
        colorArgb = 0xFFD72638L,
        displayLabel = "Tidak Hadir / Ditolak",
    ),

    /** Perlu perbaikan (#B85C00). */
    NEEDS_REVISION(
        colorHex = "#B85C00",
        colorArgb = 0xFFB85C00L,
        displayLabel = "Perlu Perbaikan",
    ),

    /** Hari libur nasional atau provinsi (#253858). */
    HOLIDAY(
        colorHex = "#253858",
        colorArgb = 0xFF253858L,
        displayLabel = "Hari Libur",
    ),

    /** Belum diisi (#7C889B). */
    NOT_FILLED(
        colorHex = "#7C889B",
        colorArgb = 0xFF7C889BL,
        displayLabel = "Belum Diisi",
    );

    val isCompleted: Boolean
        get() = this == APPROVED

    val requiresAction: Boolean
        get() = this == ABSENT_OR_REJECTED || this == NEEDS_REVISION || this == NOT_FILLED

    companion object {
        fun fromColorHex(hex: String): DayStatus? =
            entries.firstOrNull { it.colorHex.equals(hex.trim(), ignoreCase = true) }
    }
}

/** Internship participant identity, schedule bounds, status, and region codes. */
@Serializable
data class ParticipantProfile(
    val id: String,
    val fullName: String,
    val email: String? = null,
    val companyName: String? = null,
    val positionName: String? = null,
    val startDate: String,
    val endDate: String,
    val participantStatus: String,
    val provinceCode: String? = null,
    val regencyCode: String? = null,
    val photoUrl: String? = null,
    val offDays: List<String> = emptyList(),
    val programParticipantId: String? = null,
    val batchName: String? = null,
)

/** Single calendar day status combining attendance, daily log, and holiday state. */
@Serializable
data class AttendanceDay(
    val date: String,
    val status: DayStatus,
    val attendanceStatusRaw: String? = null,
    val approvalStatusRaw: String? = null,
    val dailyLogStatusRaw: String? = null,
    val isSubmitted: Boolean = false,
    val checkInTime: String? = null,
    val checkOutTime: String? = null,
    val activitySummary: String? = null,
    val isHoliday: Boolean = false,
    val holidayName: String? = null,
    val holidayScope: String? = null,
)

/** Cached and UI-ready summary of participant progress, streak, and today's status. */
@Serializable
data class DashboardSnapshot(
    val profile: ParticipantProfile,
    val today: AttendanceDay? = null,
    val hasCheckedInToday: Boolean = false,
    val isTodayHoliday: Boolean = false,
    val progressPercent: Float = 0f,
    val completedDays: Int = 0,
    val totalInternshipDays: Int = 0,
    val remainingDays: Int = 0,
    val currentStreak: Int = 0,
    val recentDays: List<AttendanceDay> = emptyList(),
    val lastSyncedEpochMillis: Long = 0L,
    val isFromCache: Boolean = false,
    val sessionExpired: Boolean = false,
)

/**
 * Donation tiers matching the Mayar.id backend.
 *
 * Since the single supporter bundle, [KOPI_10K] is the only tier the app offers and any verified license
 * unlocks every theme. [ESTEH_5K] and [PAKET_25K] stay so licenses issued earlier still parse.
 */
@Serializable
enum class ThemeTier(
    val apiId: String,
    val priceIdr: Int,
    val displayName: String,
) {
    FREE(apiId = "free", priceIdr = 0, displayName = "Gratis"),
    ESTEH_5K(apiId = "esteh_5k", priceIdr = 5_000, displayName = "Es Teh Rp5.000"),
    KOPI_10K(apiId = "kopi_10k", priceIdr = 10_000, displayName = "Kopi Rp10.000"),
    PAKET_25K(apiId = "paket_25k", priceIdr = 25_000, displayName = "Paket Rp25.000"),
}

/** Hybrid theme metadata for in-app Lottie previews and homescreen widget sprites. */
@Serializable
data class ThemePack(
    val id: String,
    val name: String,
    val description: String,
    val tier: ThemeTier = ThemeTier.FREE,
    val isUnlocked: Boolean = false,
    val lottieAssetName: String? = null,
    val accentColorHex: String = DayStatus.APPROVED.colorHex,
)

/**
 * Signed license payload minted by the donation backend and verified via Ed25519.
 *
 * The last four fields exist only on a version 2 license, which is bound to one phone and lapses when
 * that phone stays offline longer than [expiresAt]. A payload without them is the version 1 license that
 * donors already hold: tied to no device and valid for good.
 */
@Serializable
data class LicensePayload(
    @SerialName("user_hash") val userHash: String,
    @SerialName("tier") val tier: String? = null,
    @SerialName("unlocked_themes") val unlockedThemes: List<String> = emptyList(),
    @SerialName("issued_at") val issuedAt: String,
    @SerialName("v") val version: Int? = null,
    @SerialName("tx") val transactionId: String? = null,
    @SerialName("device_key") val deviceKey: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
) {
    /** True for a complete version 2 payload. Anything else reads as version 1 and never lapses. */
    val isDeviceBound: Boolean
        get() = version == DEVICE_BOUND_VERSION &&
            !transactionId.isNullOrBlank() &&
            !deviceKey.isNullOrBlank() &&
            expiresAtEpochMillis != null

    /** [expiresAt] in epoch milliseconds, or null when it is absent or not an ISO-8601 instant. */
    val expiresAtEpochMillis: Long?
        get() = expiresAt?.let { raw ->
            runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
        }

    companion object {
        const val DEVICE_BOUND_VERSION = 2
    }
}

/** Why a license that is on the phone does not count right now. */
enum class LicenseLapse {
    /** Offline for longer than the license lasts, or the clock was turned back. One renewal brings it back. */
    EXPIRED,
    /** The license is bound to another phone's key, so this phone holds a copy. */
    OTHER_DEVICE,
    /** The donor moved the license to another phone. */
    MOVED,
    /** The license was withdrawn on the server. */
    REVOKED,
}
