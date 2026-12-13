package id.monev.widget.worker

import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.MonevException
import java.time.LocalTime
import java.time.ZonedDateTime

/** Pure-Kotlin scheduling math and adaptive reminder decision engine. */
object ReminderDecisionEngine {
    const val DAILY_REMINDER_HOUR = 17
    const val DAILY_REMINDER_MINUTE = 0
    const val RETRY_START_HOUR = 18
    const val RETRY_END_HOUR = 23

    // Allows a small early-wakeup margin when AlarmManager delivers the 17:00 alarm a few minutes early.
    private val EARLY_ALARM_GRACE_TIME = LocalTime.of(16, 55)

    sealed interface AttendanceCheckDecision {
        data object CheckedInOrHoliday : AttendanceCheckDecision

        data object InactiveOrNotStarted : AttendanceCheckDecision

        data object Unauthenticated : AttendanceCheckDecision

        data class RemindAndScheduleRetry(
            val title: String,
            val message: String,
            val nextRetryHour: Int?,
            val isRevisionReminder: Boolean = false,
            val isUrgent: Boolean = false,
        ) : AttendanceCheckDecision

        data class RetryLaterSilently(
            val nextRetryHour: Int?,
            val reason: String,
        ) : AttendanceCheckDecision

        data class NotifySessionExpired(
            val shouldPostNotification: Boolean,
        ) : AttendanceCheckDecision
    }

    /**
     * Computes epoch millis for the next 17:00 local trigger.
     * If [now] is strictly before 17:00:00 today, schedules today at 17:00:00;
     * otherwise schedules tomorrow at 17:00:00.
     */
    fun computeNextDailyReminderTriggerMillis(now: ZonedDateTime): Long {
        val todayReminder = now.toLocalDate()
            .atTime(DAILY_REMINDER_HOUR, DAILY_REMINDER_MINUTE)
            .atZone(now.zone)
        val target = if (now.isBefore(todayReminder)) {
            todayReminder
        } else {
            now.toLocalDate()
                .plusDays(1)
                .atTime(DAILY_REMINDER_HOUR, DAILY_REMINDER_MINUTE)
                .atZone(now.zone)
        }
        return target.toInstant().toEpochMilli()
    }

    /**
     * Computes epoch millis for today's hourly retry at [hour]:00 (allowed range 18..23).
     * Returns `null` if [hour] is outside `18..23` or if that target time has already passed.
     */
    fun computeHourlyRetryTriggerMillis(
        now: ZonedDateTime,
        hour: Int,
    ): Long? {
        if (hour !in RETRY_START_HOUR..RETRY_END_HOUR) return null
        val target = now.toLocalDate()
            .atTime(hour, 0)
            .atZone(now.zone)
        return if (target.isAfter(now)) {
            target.toInstant().toEpochMilli()
        } else {
            null
        }
    }

    /**
     * Returns the next retry hour in `18..23` given [now], or `null` when retries are finished
     * for the day (`>= 23:00`) or before the daily reminder window.
     */
    fun nextRetryHourFor(now: ZonedDateTime): Int? {
        val localTime = now.toLocalTime()
        if (localTime < EARLY_ALARM_GRACE_TIME) {
            return null
        }
        return when {
            now.hour < RETRY_START_HOUR -> RETRY_START_HOUR
            now.hour < RETRY_END_HOUR -> now.hour + 1
            else -> null
        }
    }

    fun isInEveningRetryWindow(now: ZonedDateTime): Boolean =
        now.hour in DAILY_REMINDER_HOUR..RETRY_END_HOUR

    fun evaluate(
        syncResult: Result<DashboardSnapshot>,
        now: ZonedDateTime,
        sessionExpiredAlreadyNotified: Boolean,
        isAlarmTrigger: Boolean = true,
    ): AttendanceCheckDecision {
        val error = syncResult.exceptionOrNull()
        if (error != null) {
            return when (error) {
                is MonevException.SessionExpiredException -> AttendanceCheckDecision.NotifySessionExpired(
                    shouldPostNotification = !sessionExpiredAlreadyNotified,
                )
                is MonevException.UnauthenticatedException -> AttendanceCheckDecision.Unauthenticated
                else -> AttendanceCheckDecision.RetryLaterSilently(
                    nextRetryHour = nextRetryHourFor(now),
                    reason = error.message ?: error::class.java.simpleName,
                )
            }
        }

        val snapshot = syncResult.getOrNull()
            ?: return AttendanceCheckDecision.RetryLaterSilently(
                nextRetryHour = nextRetryHourFor(now),
                reason = "empty_snapshot",
            )

        if (snapshot.sessionExpired) {
            return AttendanceCheckDecision.NotifySessionExpired(
                shouldPostNotification = !sessionExpiredAlreadyNotified,
            )
        }

        val participantStatus = snapshot.profile.participantStatus
        if (participantStatus.equals("INACTIVE", ignoreCase = true) ||
            participantStatus.equals("UPCOMING", ignoreCase = true)
        ) {
            return AttendanceCheckDecision.InactiveOrNotStarted
        }

        val todayStr = now.toLocalDate().toString()
        val snapshotDate = snapshot.today?.date
        val isStaleOfflineCache = snapshot.isFromCache && snapshotDate != null && snapshotDate != todayStr

        val isHoliday = snapshot.isTodayHoliday || snapshot.today?.status == DayStatus.HOLIDAY
        val isRevision = snapshot.today?.status == DayStatus.NEEDS_REVISION
        if (!isStaleOfflineCache && (isHoliday || (!isRevision && snapshot.hasCheckedInToday))) {
            return AttendanceCheckDecision.CheckedInOrHoliday
        }

        if (!isAlarmTrigger && now.toLocalTime() < EARLY_ALARM_GRACE_TIME) {
            return AttendanceCheckDecision.RetryLaterSilently(
                nextRetryHour = null,
                reason = "outside_reminder_window",
            )
        }

        if (isStaleOfflineCache) {
            val dayName = now.dayOfWeek.name
            val isScheduledOffDay = snapshot.profile.offDays.any { it.equals(dayName, ignoreCase = true) }
            if (isScheduledOffDay) {
                return AttendanceCheckDecision.CheckedInOrHoliday
            }
            return AttendanceCheckDecision.RemindAndScheduleRetry(
                title = "Cek Absen MagangHub",
                message = "Belum bisa menyinkronkan absen hari ini (offline). Pastikan kamu sudah absen di Monev.",
                nextRetryHour = nextRetryHourFor(now),
                isUrgent = now.hour >= 21,
            )
        }

        val (title, message) = when {
            isRevision -> "Logbook Perlu Perbaikan" to
                "Mentor meminta perbaikan pada laporan hari ini. Segera perbarui di Monev MagangHub!"
            now.hour >= 21 -> "Absen MagangHub Belum Diisi!" to
                "Sudah pukul ${now.hour}:00 — segera isi absen & logbook sebelum hari berakhir."
            else -> "Jangan Lupa Absen MagangHub" to
                "Kamu belum tercatat absen hari ini. Yuk isi absen dan logbook harianmu!"
        }

        return AttendanceCheckDecision.RemindAndScheduleRetry(
            title = title,
            message = message,
            nextRetryHour = nextRetryHourFor(now),
            isRevisionReminder = isRevision,
            isUrgent = now.hour >= 21 || isRevision,
        )
    }
}
