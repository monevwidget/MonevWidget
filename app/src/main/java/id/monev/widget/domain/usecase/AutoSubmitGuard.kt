package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitSettings
import java.time.LocalTime
import java.time.ZonedDateTime

/** Why an automatic submission was not made. None of these is an error: the app simply stays out of it. */
enum class SkipReason(val message: String) {
    NOT_ENABLED("Auto-input belum diaktifkan."),
    SKIPPED_BY_USER("Dilewati untuk hari ini atas permintaanmu."),
    ALREADY_ATTEMPTED("Sudah pernah dicoba hari ini, tidak dikirim ulang otomatis."),
    INACTIVE("Status magang tidak aktif."),
    HOLIDAY("Hari ini libur."),
    OFF_DAY("Hari ini bukan hari kerjamu."),
    ALREADY_FILLED("Absen dan laporan hari ini sudah tercatat."),
    SURVEY_BLOCKS("Ada survei yang harus diisi dulu di portal sebelum bisa absen."),
    NO_DRAFT("Belum ada draft laporan untuk hari ini."),
    DRAFT_NOT_TODAY("Draft yang tersimpan bukan untuk hari ini."),
    DRAFT_TOO_SHORT("Draft belum memenuhi minimal 100 karakter di setiap kolom."),
    DRAFT_DUPLICATE("Teks draft sama dengan laporan yang terakhir dikirim."),
    TOO_EARLY("Belum waktunya mengirim."),
}

/** What triggered a run; it decides which time window applies. */
enum class AutoSubmitTrigger {
    /** The 23:50 alarm. */
    SCHEDULED,

    /** "Kirim sekarang" on the last-call notification. */
    MANUAL,

    /** "Uji coba": runs every check and builds the request but never sends it. */
    DRY_RUN,
}

/** Everything the guard looks at, collected at execution time (not when the alarm was scheduled). */
data class AutoSubmitInputs(
    val now: ZonedDateTime,
    val trigger: AutoSubmitTrigger,
    val settings: AutoSubmitSettings,
    val draft: AutoInputDraft?,
    /** The server's own "today" (participant timezone), from `GET /users/me/home`. */
    val serverToday: String,
    val hasAttendance: Boolean,
    val isHoliday: Boolean,
    val isScheduledOffDay: Boolean,
    val participantActive: Boolean,
    val surveyBlocksAttendance: Boolean,
)

/** Pure decision rules for the 23:50 safety net. A null result means every check passed. */
object AutoSubmitGuard {
    const val MIN_FIELD_LENGTH = 100

    /** Monev closes the day at 23:59; starting later than this leaves no room for the request. */
    val LATEST_START: LocalTime = LocalTime.of(23, 57)

    /** A scheduled run before the dynamic tolerance window is an early alarm and is ignored. */
    val EARLIEST_SCHEDULED: LocalTime = LocalTime.of(23, 40)

    fun evaluate(i: AutoSubmitInputs): SkipReason? {
        if (i.trigger != AutoSubmitTrigger.DRY_RUN && !i.settings.enabled) return SkipReason.NOT_ENABLED
        if (i.settings.skipDate == i.serverToday) return SkipReason.SKIPPED_BY_USER
        if (i.trigger != AutoSubmitTrigger.DRY_RUN && i.settings.attempt?.date == i.serverToday) {
            return SkipReason.ALREADY_ATTEMPTED
        }
        if (!i.participantActive) return SkipReason.INACTIVE
        if (i.isHoliday) return SkipReason.HOLIDAY
        if (i.isScheduledOffDay) return SkipReason.OFF_DAY
        if (i.hasAttendance) return SkipReason.ALREADY_FILLED
        if (i.surveyBlocksAttendance) return SkipReason.SURVEY_BLOCKS

        val draft = i.draft ?: return SkipReason.NO_DRAFT
        if (draft.date != i.serverToday) return SkipReason.DRAFT_NOT_TODAY
        if (listOf(draft.activityLog, draft.lessonLearned, draft.obstacles).any { it.trim().length < MIN_FIELD_LENGTH }) {
            return SkipReason.DRAFT_TOO_SHORT
        }
        if (draft.fingerprint() == i.settings.lastSubmittedFingerprint) return SkipReason.DRAFT_DUPLICATE

        if (i.trigger == AutoSubmitTrigger.SCHEDULED &&
            i.now.toLocalTime() < AutoSubmitSchedule.earliestScheduled(i.settings)
        ) {
            return SkipReason.TOO_EARLY
        }
        return null
    }

    /** True when it is already too late to start a submission today. */
    fun isTooLate(now: ZonedDateTime): Boolean = now.toLocalTime() >= LATEST_START

    /** Seconds until the 23:59 cutoff, never negative. Shown in failure notifications. */
    fun secondsLeft(now: ZonedDateTime): Long {
        val cutoff = now.toLocalDate().atTime(23, 59).atZone(now.zone)
        return (cutoff.toEpochSecond() - now.toEpochSecond()).coerceAtLeast(0L)
    }

    /** A retry is only worth trying while at least this much time is left. */
    const val MIN_SECONDS_LEFT_FOR_RETRY = 60L
}

/** Pure clock math for the two daily alarms; always computed in the participant's own timezone. */
object AutoSubmitSchedule {
    val MIN_SUBMIT: LocalTime = LocalTime.of(17, 0)
    val MAX_SUBMIT: LocalTime = LocalTime.of(23, 55)
    const val LAST_CALL_OFFSET_MINUTES = 20L
    const val EARLY_TOLERANCE_MINUTES = 10L

    val LAST_CALL: LocalTime = LocalTime.of(23, 30)
    val SUBMIT: LocalTime = LocalTime.of(23, 50)

    fun clampSubmitTime(hour: Int, minute: Int): LocalTime {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val candidate = LocalTime.of(safeHour, safeMinute)
        return when {
            candidate.isBefore(MIN_SUBMIT) -> MIN_SUBMIT
            candidate.isAfter(MAX_SUBMIT) -> MAX_SUBMIT
            else -> candidate
        }
    }

    fun submitTime(settings: AutoSubmitSettings): LocalTime =
        clampSubmitTime(settings.submitHour, settings.submitMinute)

    fun lastCallTime(settings: AutoSubmitSettings): LocalTime =
        submitTime(settings).minusMinutes(LAST_CALL_OFFSET_MINUTES)

    fun earliestScheduled(settings: AutoSubmitSettings): LocalTime =
        submitTime(settings).minusMinutes(EARLY_TOLERANCE_MINUTES)

    fun formatTime(time: LocalTime): String =
        "%02d:%02d".format(time.hour, time.minute)

    /** Next occurrence of [time] strictly after [now], as epoch millis. */
    fun nextTriggerMillis(now: ZonedDateTime, time: LocalTime): Long {
        val today = now.toLocalDate().atTime(time).atZone(now.zone)
        val target = if (now.isBefore(today)) today else today.plusDays(1)
        return target.toInstant().toEpochMilli()
    }
}
