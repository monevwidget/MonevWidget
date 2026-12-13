package id.monev.widget.worker

import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.MonevException
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderDecisionEngineTest {

    private val wibZone = ZoneId.of("Asia/Jakarta")

    @Test
    fun `computeNextDailyReminderTriggerMillis schedules today before 1700 and tomorrow from 1700 onward`() {
        val before1700 = ZonedDateTime.of(2026, 12, 8, 16, 45, 0, 0, wibZone)
        val expectedToday = ZonedDateTime.of(2026, 12, 8, 17, 0, 0, 0, wibZone).toInstant().toEpochMilli()
        assertEquals(
            expectedToday,
            ReminderDecisionEngine.computeNextDailyReminderTriggerMillis(before1700),
        )

        val exact1700 = ZonedDateTime.of(2026, 12, 8, 17, 0, 0, 0, wibZone)
        val expectedTomorrow = ZonedDateTime.of(2026, 12, 9, 17, 0, 0, 0, wibZone).toInstant().toEpochMilli()
        assertEquals(
            expectedTomorrow,
            ReminderDecisionEngine.computeNextDailyReminderTriggerMillis(exact1700),
        )

        val after1700 = ZonedDateTime.of(2026, 12, 8, 21, 10, 0, 0, wibZone)
        assertEquals(
            expectedTomorrow,
            ReminderDecisionEngine.computeNextDailyReminderTriggerMillis(after1700),
        )
    }

    @Test
    fun `computeHourlyRetryTriggerMillis enforces 1800 to 2300 window`() {
        val at1701 = ZonedDateTime.of(2026, 12, 8, 17, 1, 0, 0, wibZone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 8, 18, 0, 0, 0, wibZone).toInstant().toEpochMilli(),
            ReminderDecisionEngine.computeHourlyRetryTriggerMillis(at1701, 18),
        )

        val at2205 = ZonedDateTime.of(2026, 12, 8, 22, 5, 0, 0, wibZone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 8, 23, 0, 0, 0, wibZone).toInstant().toEpochMilli(),
            ReminderDecisionEngine.computeHourlyRetryTriggerMillis(at2205, 23),
        )

        assertNull(ReminderDecisionEngine.computeHourlyRetryTriggerMillis(at1701, 17))
        assertNull(ReminderDecisionEngine.computeHourlyRetryTriggerMillis(at2205, 24))

        val at1810 = ZonedDateTime.of(2026, 12, 8, 18, 10, 0, 0, wibZone)
        assertNull(ReminderDecisionEngine.computeHourlyRetryTriggerMillis(at1810, 18))
    }

    @Test
    fun `nextRetryHourFor advances hourly from 1700 up to 2300 and stops afterwards`() {
        assertNull(ReminderDecisionEngine.nextRetryHourFor(ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, wibZone)))
        assertEquals(18, ReminderDecisionEngine.nextRetryHourFor(ZonedDateTime.of(2026, 12, 8, 16, 59, 0, 0, wibZone)))
        assertEquals(18, ReminderDecisionEngine.nextRetryHourFor(ZonedDateTime.of(2026, 12, 8, 17, 0, 0, 0, wibZone)))
        assertEquals(19, ReminderDecisionEngine.nextRetryHourFor(ZonedDateTime.of(2026, 12, 8, 18, 2, 0, 0, wibZone)))
        assertEquals(23, ReminderDecisionEngine.nextRetryHourFor(ZonedDateTime.of(2026, 12, 8, 22, 15, 0, 0, wibZone)))
        assertNull(ReminderDecisionEngine.nextRetryHourFor(ZonedDateTime.of(2026, 12, 8, 23, 0, 0, 0, wibZone)))
    }

    @Test
    fun `evaluate reminds and schedules retry when active workday and not checked in`() {
        val notCheckedIn = sampleSnapshot(hasCheckedInToday = false, isTodayHoliday = false)

        val at1700 = ZonedDateTime.of(2026, 12, 8, 17, 0, 0, 0, wibZone)
        val decision17 = ReminderDecisionEngine.evaluate(
            syncResult = Result.success(notCheckedIn),
            now = at1700,
            sessionExpiredAlreadyNotified = false,
        )
        assertTrue(decision17 is ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry)
        decision17 as ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry
        assertEquals(18, decision17.nextRetryHour)
        assertFalse(decision17.isRevisionReminder)
        assertFalse(decision17.isUrgent)

        val at2000 = ZonedDateTime.of(2026, 12, 8, 20, 0, 0, 0, wibZone)
        val decision20 = ReminderDecisionEngine.evaluate(
            syncResult = Result.success(notCheckedIn),
            now = at2000,
            sessionExpiredAlreadyNotified = false,
        ) as ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry
        assertFalse(decision20.isUrgent)

        val at2100 = ZonedDateTime.of(2026, 12, 8, 21, 0, 0, 0, wibZone)
        val decision21 = ReminderDecisionEngine.evaluate(
            syncResult = Result.success(notCheckedIn),
            now = at2100,
            sessionExpiredAlreadyNotified = false,
        ) as ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry
        assertTrue(decision21.isUrgent)

        val at2300 = ZonedDateTime.of(2026, 12, 8, 23, 0, 0, 0, wibZone)
        val decision23 = ReminderDecisionEngine.evaluate(
            syncResult = Result.success(notCheckedIn),
            now = at2300,
            sessionExpiredAlreadyNotified = false,
        )
        assertTrue(decision23 is ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry)
        decision23 as ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry
        assertNull(decision23.nextRetryHour)
        assertTrue(decision23.isUrgent)
    }

    @Test
    fun `evaluate stops retries when checked in or holiday`() {
        val at1800 = ZonedDateTime.of(2026, 12, 8, 18, 0, 0, 0, wibZone)

        val checkedIn = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.APPROVED)
        assertEquals(
            ReminderDecisionEngine.AttendanceCheckDecision.CheckedInOrHoliday,
            ReminderDecisionEngine.evaluate(Result.success(checkedIn), at1800, sessionExpiredAlreadyNotified = false),
        )

        val holiday = sampleSnapshot(hasCheckedInToday = false, isTodayHoliday = true, todayStatus = DayStatus.HOLIDAY)
        assertEquals(
            ReminderDecisionEngine.AttendanceCheckDecision.CheckedInOrHoliday,
            ReminderDecisionEngine.evaluate(Result.success(holiday), at1800, sessionExpiredAlreadyNotified = false),
        )
    }

    @Test
    fun `evaluate handles revision, inactive participant, session expiry, and offline fallback`() {
        val at1700 = ZonedDateTime.of(2026, 12, 8, 17, 0, 0, 0, wibZone)

        val revision = sampleSnapshot(hasCheckedInToday = false, todayStatus = DayStatus.NEEDS_REVISION)
        val revDecision = ReminderDecisionEngine.evaluate(Result.success(revision), at1700, false)
        assertTrue(revDecision is ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry)
        assertTrue((revDecision as ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry).isRevisionReminder)

        // Regression: MonevStatsCalculator sets hasCheckedInToday=true even when logbook NEEDS_REVISION
        val checkedInNeedsRevision = sampleSnapshot(hasCheckedInToday = true, todayStatus = DayStatus.NEEDS_REVISION)
        val checkedInRevDecision = ReminderDecisionEngine.evaluate(Result.success(checkedInNeedsRevision), at1700, false)
        assertTrue(checkedInRevDecision is ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry)
        checkedInRevDecision as ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry
        assertTrue(checkedInRevDecision.isRevisionReminder)
        assertEquals(18, checkedInRevDecision.nextRetryHour)

        val inactive = sampleSnapshot(participantStatus = "INACTIVE")
        assertEquals(
            ReminderDecisionEngine.AttendanceCheckDecision.InactiveOrNotStarted,
            ReminderDecisionEngine.evaluate(Result.success(inactive), at1700, false),
        )

        // SessionExpiredException notifies only once
        val firstExpired = ReminderDecisionEngine.evaluate(
            syncResult = Result.failure(MonevException.SessionExpiredException()),
            now = at1700,
            sessionExpiredAlreadyNotified = false,
        )
        assertEquals(
            ReminderDecisionEngine.AttendanceCheckDecision.NotifySessionExpired(shouldPostNotification = true),
            firstExpired,
        )

        val secondExpired = ReminderDecisionEngine.evaluate(
            syncResult = Result.failure(MonevException.SessionExpiredException()),
            now = at1700,
            sessionExpiredAlreadyNotified = true,
        )
        assertEquals(
            ReminderDecisionEngine.AttendanceCheckDecision.NotifySessionExpired(shouldPostNotification = false),
            secondExpired,
        )

        // Transient network error schedules retry silently
        val networkErr = ReminderDecisionEngine.evaluate(
            syncResult = Result.failure(MonevException.NetworkUnavailableException()),
            now = at1700,
            sessionExpiredAlreadyNotified = false,
        )
        assertTrue(networkErr is ReminderDecisionEngine.AttendanceCheckDecision.RetryLaterSilently)
        assertEquals(18, (networkErr as ReminderDecisionEngine.AttendanceCheckDecision.RetryLaterSilently).nextRetryHour)

        // Stale yesterday cache when offline on Tuesday must still remind & retry
        val staleCache = sampleSnapshot(
            date = "2026-12-07",
            hasCheckedInToday = true,
            isFromCache = true,
        )
        val staleDecision = ReminderDecisionEngine.evaluate(Result.success(staleCache), at1700, false)
        assertTrue(staleDecision is ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry)

        // Boot reboot in the morning (10:00) must not trigger morning alarm notification
        val morning = ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, wibZone)
        val morningBoot = ReminderDecisionEngine.evaluate(
            syncResult = Result.success(sampleSnapshot(hasCheckedInToday = false)),
            now = morning,
            sessionExpiredAlreadyNotified = false,
            isAlarmTrigger = false,
        )
        assertEquals(
            ReminderDecisionEngine.AttendanceCheckDecision.RetryLaterSilently(
                nextRetryHour = null,
                reason = "outside_reminder_window",
            ),
            morningBoot,
        )
    }

    private fun sampleSnapshot(
        date: String = "2026-12-08",
        hasCheckedInToday: Boolean = false,
        isTodayHoliday: Boolean = false,
        todayStatus: DayStatus = DayStatus.NOT_FILLED,
        participantStatus: String = "ACTIVE",
        isFromCache: Boolean = false,
    ): DashboardSnapshot {
        return DashboardSnapshot(
            profile = ParticipantProfile(
                id = "p-1",
                fullName = "Budi Santoso",
                startDate = "2026-09-01",
                endDate = "2026-12-31",
                participantStatus = participantStatus,
                provinceCode = "31",
                offDays = listOf("SATURDAY", "SUNDAY"),
            ),
            today = AttendanceDay(
                date = date,
                status = todayStatus,
                isSubmitted = hasCheckedInToday,
                isHoliday = isTodayHoliday,
            ),
            hasCheckedInToday = hasCheckedInToday,
            isTodayHoliday = isTodayHoliday,
            isFromCache = isFromCache,
        )
    }
}
