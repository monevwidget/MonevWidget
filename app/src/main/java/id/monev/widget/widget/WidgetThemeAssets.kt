package id.monev.widget.widget

import androidx.annotation.DrawableRes
import id.monev.widget.R
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Dynamic mascot expression states for the homescreen widget. */
enum class WidgetMascotState(
    val colorArgb: Long,
    val badgeLabel: String,
    val defaultHeadline: String,
    val drawableSuffix: String,
) {
    ALERT_RED(
        colorArgb = DayStatus.ABSENT_OR_REJECTED.colorArgb,
        badgeLabel = "BELUM ABSEN",
        defaultHeadline = "Belum Absen",
        drawableSuffix = "alert",
    ),
    HAPPY_GREEN(
        colorArgb = DayStatus.APPROVED.colorArgb,
        badgeLabel = "SUDAH ABSEN",
        defaultHeadline = "Sudah Absen",
        drawableSuffix = "happy",
    ),
    CHILL_HOLIDAY(
        colorArgb = DayStatus.HOLIDAY.colorArgb,
        badgeLabel = "LIBUR",
        defaultHeadline = "Hari Libur",
        drawableSuffix = "holiday",
    ),
    FIX_REVISION(
        colorArgb = DayStatus.NEEDS_REVISION.colorArgb,
        badgeLabel = "PERLU REVISI",
        defaultHeadline = "Perlu Perbaikan",
        drawableSuffix = "revision",
    ),
    EXPIRED_GRAY(
        colorArgb = DayStatus.NOT_FILLED.colorArgb,
        badgeLabel = "SESI HABIS",
        defaultHeadline = "Perlu Login",
        drawableSuffix = "expired",
    ),
}

/** Resolved theme + state visual bundle consumed by [MonevWidget]. */
data class WidgetAppearance(
    val themeId: String,
    val themeName: String,
    val state: WidgetMascotState,
    @param:DrawableRes val mascotDrawableRes: Int,
    val statusColorArgb: Long,
    val badgeLabel: String,
    val headline: String,
    val subtext: String,
)

/** Maps domain snapshots and theme packs to crisp VectorDrawable mascot sprites & status tokens. */
object WidgetThemeAssets {
    private val WIB_ZONE = ZoneId.of("Asia/Jakarta")
    private val WITA_ZONE = ZoneId.of("Asia/Makassar")
    private val WIT_ZONE = ZoneId.of("Asia/Jayapura")

    private val TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm", Locale.forLanguageTag("id-ID"))
    private val DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.forLanguageTag("id-ID"))

    private val WITA_PREFIXES = setOf("51", "52", "53", "63", "64", "65", "71", "72", "73", "74", "75", "76")
    private val WIT_PREFIXES = setOf("81", "82", "91", "92", "93", "94", "95", "96")

    fun supportedThemeIds(): List<String> = ThemeCatalog.allThemes.map { it.id }

    fun resolveThemeId(themeId: String?): String {
        val normalized = themeId?.trim().orEmpty()
        return ThemeCatalog.findById(normalized)?.id ?: ThemeCatalog.DEFAULT_THEME_ID
    }

    fun resolveUnlockedThemeId(preferences: ThemePreferences?): String {
        if (preferences == null) return ThemeCatalog.DEFAULT_THEME_ID
        val pack = ThemeCatalog.findById(preferences.activeThemeId) ?: return ThemeCatalog.DEFAULT_THEME_ID
        return if (preferences.isUnlocked(pack)) pack.id else ThemeCatalog.DEFAULT_THEME_ID
    }

    fun getMascotDrawableName(
        themeId: String,
        state: WidgetMascotState,
    ): String = "widget_${resolveThemeId(themeId)}_${state.drawableSuffix}"

    @DrawableRes
    fun getMascotDrawable(
        themeId: String,
        state: WidgetMascotState,
    ): Int = when (resolveThemeId(themeId)) {
        "pixel_cat" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_pixel_cat_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_pixel_cat_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_pixel_cat_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_pixel_cat_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_pixel_cat_expired
        }
        "retro_bot" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_retro_bot_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_retro_bot_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_retro_bot_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_retro_bot_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_retro_bot_expired
        }
        "cyber_shiba" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_cyber_shiba_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_cyber_shiba_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_cyber_shiba_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_cyber_shiba_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_cyber_shiba_expired
        }
        "kawaii_blob" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_kawaii_blob_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_kawaii_blob_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_kawaii_blob_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_kawaii_blob_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_kawaii_blob_expired
        }
        // 256 px on its own cream disc: small enough for RemoteViews, and the widget surface is tinted per state.
        "moci" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_moci_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_moci_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_moci_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_moci_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_moci_expired
        }
        "chlowie" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_chlowie_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_chlowie_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_chlowie_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_chlowie_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_chlowie_expired
        }
        "mbul" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_mbul_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_mbul_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_mbul_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_mbul_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_mbul_expired
        }
        "cimol" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_cimol_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_cimol_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_cimol_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_cimol_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_cimol_expired
        }
        "supri" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_supri_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_supri_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_supri_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_supri_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_supri_expired
        }
        "bejo" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_bejo_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_bejo_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_bejo_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_bejo_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_bejo_expired
        }
        "bleki" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_bleki_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_bleki_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_bleki_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_bleki_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_bleki_expired
        }
        else -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.widget_default_cat_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.widget_default_cat_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.widget_default_cat_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.widget_default_cat_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.widget_default_cat_expired
        }
    }

    /**
     * Larger art for roomy places such as the dashboard hero (512 px, no disc). Themes that only have one set of
     * drawables, the vector ones, use the same drawable as the widget.
     */
    @DrawableRes
    fun getLargeMascotDrawable(
        themeId: String,
        state: WidgetMascotState,
    ): Int = when (resolveThemeId(themeId)) {
        "moci" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.moci_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.moci_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.moci_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.moci_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.moci_expired
        }
        "chlowie" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.chlowie_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.chlowie_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.chlowie_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.chlowie_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.chlowie_expired
        }
        "mbul" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.mbul_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.mbul_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.mbul_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.mbul_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.mbul_expired
        }
        "cimol" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.cimol_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.cimol_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.cimol_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.cimol_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.cimol_expired
        }
        "supri" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.supri_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.supri_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.supri_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.supri_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.supri_expired
        }
        "bejo" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.bejo_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.bejo_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.bejo_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.bejo_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.bejo_expired
        }
        "bleki" -> when (state) {
            WidgetMascotState.ALERT_RED -> R.drawable.bleki_alert
            WidgetMascotState.HAPPY_GREEN -> R.drawable.bleki_happy
            WidgetMascotState.CHILL_HOLIDAY -> R.drawable.bleki_holiday
            WidgetMascotState.FIX_REVISION -> R.drawable.bleki_revision
            WidgetMascotState.EXPIRED_GRAY -> R.drawable.bleki_expired
        }
        else -> getMascotDrawable(themeId, state)
    }

    /**
     * Resolves the widget visual state from [snapshot] and [sessionValid].
     * When [currentDateStr] (`YYYY-MM-DD`) is provided and differs from `snapshot.today?.date`,
     * a cached previous-day check-in will NOT falsely render as today's green check-in.
     */
    fun resolveState(
        snapshot: DashboardSnapshot?,
        sessionValid: Boolean,
        currentDateStr: String? = null,
    ): WidgetMascotState {
        if (snapshot == null || !sessionValid || snapshot.sessionExpired) {
            return WidgetMascotState.EXPIRED_GRAY
        }

        val status = snapshot.profile.participantStatus
        val snapshotDate = snapshot.today?.date
        if (currentDateStr != null && snapshotDate != null && snapshotDate != currentDateStr) {
            if (status.equals("INACTIVE", ignoreCase = true)) {
                return WidgetMascotState.EXPIRED_GRAY
            }
            if (status.equals("UPCOMING", ignoreCase = true)) {
                return WidgetMascotState.CHILL_HOLIDAY
            }
            val currentDayOfWeek = runCatching { LocalDate.parse(currentDateStr).dayOfWeek.name }.getOrNull()
            if (currentDayOfWeek != null && snapshot.profile.offDays.any { it.equals(currentDayOfWeek, ignoreCase = true) }) {
                return WidgetMascotState.CHILL_HOLIDAY
            }
            return WidgetMascotState.ALERT_RED
        }

        val todayStatus = snapshot.today?.status
        return when {
            todayStatus == DayStatus.NEEDS_REVISION -> WidgetMascotState.FIX_REVISION
            snapshot.isTodayHoliday || todayStatus == DayStatus.HOLIDAY -> WidgetMascotState.CHILL_HOLIDAY
            todayStatus == DayStatus.ABSENT_OR_REJECTED -> WidgetMascotState.ALERT_RED
            snapshot.hasCheckedInToday ||
                todayStatus == DayStatus.APPROVED ||
                snapshot.today?.isSubmitted == true -> WidgetMascotState.HAPPY_GREEN
            status.equals("INACTIVE", ignoreCase = true) -> WidgetMascotState.EXPIRED_GRAY
            status.equals("UPCOMING", ignoreCase = true) -> WidgetMascotState.CHILL_HOLIDAY
            else -> WidgetMascotState.ALERT_RED
        }
    }

    fun resolveAppearance(
        snapshot: DashboardSnapshot?,
        themePreferences: ThemePreferences?,
        sessionValid: Boolean,
        currentDateStr: String? = null,
    ): WidgetAppearance {
        val themeId = resolveUnlockedThemeId(themePreferences)
        val themeName = ThemeCatalog.findById(themeId)?.name ?: "Kucing Magang"
        val state = resolveState(snapshot, sessionValid, currentDateStr)
        val drawableRes = getMascotDrawable(themeId, state)

        val (badge, headline, subtext) = buildLabels(
            snapshot = snapshot,
            sessionValid = sessionValid,
            state = state,
            currentDateStr = currentDateStr,
        )

        return WidgetAppearance(
            themeId = themeId,
            themeName = themeName,
            state = state,
            mascotDrawableRes = drawableRes,
            statusColorArgb = state.colorArgb,
            badgeLabel = badge,
            headline = headline,
            subtext = subtext,
        )
    }

    fun resolveParticipantZoneId(provinceCode: String?): ZoneId {
        val cleaned = provinceCode?.replace(".", "")?.trim().orEmpty()
        val prefix = if (cleaned.length >= 2) cleaned.substring(0, 2) else ""
        return when (prefix) {
            in WITA_PREFIXES -> WITA_ZONE
            in WIT_PREFIXES -> WIT_ZONE
            else -> WIB_ZONE
        }
    }

    fun formatSyncTimestamp(
        lastSyncedEpochMillis: Long,
        isFromCache: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        if (lastSyncedEpochMillis <= 0L) return "Belum sync"
        val syncZdt = Instant.ofEpochMilli(lastSyncedEpochMillis).atZone(zoneId)
        val nowDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val formatted = if (syncZdt.toLocalDate() == nowDate) {
            syncZdt.format(TIME_FORMATTER)
        } else {
            syncZdt.format(DATE_TIME_FORMATTER)
        }
        return if (isFromCache) "$formatted (Cache)" else formatted
    }

    private fun buildLabels(
        snapshot: DashboardSnapshot?,
        sessionValid: Boolean,
        state: WidgetMascotState,
        currentDateStr: String?,
    ): Triple<String, String, String> {
        if (snapshot == null) {
            return if (!sessionValid) {
                Triple("BELUM LOGIN", "Masuk SiapKerja", "Ketuk untuk login")
            } else {
                Triple("BELUM SYNC", "Ketuk Refresh", "Ketuk untuk muat data")
            }
        }
        if (snapshot.sessionExpired || !sessionValid) {
            return Triple("SESI HABIS", "Sesi Habis", "Ketuk untuk login ulang")
        }

        val isStaleDay = currentDateStr != null &&
            snapshot.today?.date != null &&
            snapshot.today.date != currentDateStr

        val firstName = snapshot.profile.fullName
            .trim()
            .substringBefore(" ")
            .takeIf { it.isNotBlank() }

        return when (state) {
            WidgetMascotState.ALERT_RED -> {
                val title = when {
                    isStaleDay -> "Belum Absen"
                    snapshot.today?.status == DayStatus.ABSENT_OR_REJECTED -> "Ditolak / Absen"
                    else -> "Belum Absen"
                }
                val detail = if (isStaleDay) {
                    "Data kemarin • ketuk refresh"
                } else {
                    firstName?.let { "$it • Segera isi laporan" } ?: "Segera isi absen hari ini"
                }
                Triple(state.badgeLabel, title, detail)
            }
            WidgetMascotState.HAPPY_GREEN -> {
                val approvalRaw = snapshot.today?.approvalStatusRaw.orEmpty()
                val sub = when {
                    approvalRaw.equals("APPROVED", ignoreCase = true) -> "Hadir disetujui"
                    approvalRaw.equals("SUBMITTED", ignoreCase = true) -> "Menunggu persetujuan"
                    else -> "Laporan hari ini tercatat"
                }
                Triple(state.badgeLabel, "Sudah Absen", firstName?.let { "$it • $sub" } ?: sub)
            }
            WidgetMascotState.CHILL_HOLIDAY -> {
                val isUpcoming = snapshot.profile.participantStatus.equals("UPCOMING", ignoreCase = true)
                val holidayTitle = when {
                    isUpcoming -> "Belum Dimulai"
                    !snapshot.today?.holidayName.isNullOrBlank() -> snapshot.today?.holidayName.orEmpty()
                    else -> "Hari Libur"
                }
                Triple(
                    if (isUpcoming) "TERJADWAL" else state.badgeLabel,
                    holidayTitle,
                    if (isUpcoming) "Mulai ${snapshot.profile.startDate}" else "Santai, tidak perlu absen",
                )
            }
            WidgetMascotState.FIX_REVISION -> Triple(
                state.badgeLabel,
                "Perlu Perbaikan",
                "Logbook dikembalikan mentor",
            )
            WidgetMascotState.EXPIRED_GRAY -> {
                val isInactive = snapshot.profile.participantStatus.equals("INACTIVE", ignoreCase = true)
                if (isInactive) {
                    Triple("NONAKTIF", "Magang Nonaktif", "Periode ${snapshot.profile.endDate}")
                } else {
                    Triple(state.badgeLabel, "Sesi Habis", "Ketuk untuk login ulang")
                }
            }
        }
    }
}
