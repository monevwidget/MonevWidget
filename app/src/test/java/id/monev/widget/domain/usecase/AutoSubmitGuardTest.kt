package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitSettings
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSubmitGuardTest {

    private val jakarta = ZoneId.of("Asia/Jakarta")
    private fun at(h: Int, m: Int, s: Int = 0, zone: ZoneId = jakarta) = ZonedDateTime.of(2026, 12, 9, h, m, s, 0, zone)

    private val text = "x".repeat(100)
    private val draft = AutoInputDraft("2026-12-09", text, text + "a", text + "b")

    private fun inputs(
        now: ZonedDateTime = at(23, 50),
        trigger: AutoSubmitTrigger = AutoSubmitTrigger.SCHEDULED,
        settings: AutoSubmitSettings = AutoSubmitSettings(enabled = true),
        draft: AutoInputDraft? = this.draft,
    ) = AutoSubmitInputs(
        now = now,
        trigger = trigger,
        settings = settings,
        draft = draft,
        serverToday = "2026-12-09",
        hasAttendance = false,
        isHoliday = false,
        isScheduledOffDay = false,
        participantActive = true,
        surveyBlocksAttendance = false,
    )

    @Test
    fun `passes when everything is in order`() {
        assertNull(AutoSubmitGuard.evaluate(inputs()))
    }

    @Test
    fun `exactly 100 characters is enough and 99 is not, ignoring surrounding spaces`() {
        assertNull(AutoSubmitGuard.evaluate(inputs(draft = draft.copy(obstacles = "  " + "y".repeat(100) + "  "))))
        assertEquals(
            SkipReason.DRAFT_TOO_SHORT,
            AutoSubmitGuard.evaluate(inputs(draft = draft.copy(activityLog = "y".repeat(99) + "   "))),
        )
    }

    @Test
    fun `the draft must be for the servers today, not the devices`() {
        assertEquals(
            SkipReason.DRAFT_NOT_TODAY,
            AutoSubmitGuard.evaluate(inputs(draft = draft.copy(date = "2026-12-10"))),
        )
    }

    @Test
    fun `the same text is refused even with different case and spacing`() {
        val sent = draft.copy(activityLog = "  " + draft.activityLog.uppercase() + "  ")
        val settings = AutoSubmitSettings(enabled = true, lastSubmittedFingerprint = draft.copy(date = "2026-12-08").fingerprint())
        assertEquals(SkipReason.DRAFT_DUPLICATE, AutoSubmitGuard.evaluate(inputs(settings = settings, draft = draft)))
        assertEquals(draft.fingerprint(), sent.fingerprint())
        assertNotEquals(draft.fingerprint(), draft.copy(obstacles = text + "c").fingerprint())
    }

    @Test
    fun `dry run ignores opt-in and the attempt marker but still respects the day state`() {
        val off = AutoSubmitSettings(enabled = false)
        assertNull(AutoSubmitGuard.evaluate(inputs(trigger = AutoSubmitTrigger.DRY_RUN, settings = off)))
        assertEquals(SkipReason.NOT_ENABLED, AutoSubmitGuard.evaluate(inputs(settings = off)))

        val attempted = AutoSubmitSettings(
            enabled = true,
            attempt = id.monev.widget.domain.model.AutoSubmitAttempt("2026-12-09", 1L),
        )
        assertNull(AutoSubmitGuard.evaluate(inputs(trigger = AutoSubmitTrigger.DRY_RUN, settings = attempted)))
        assertEquals(SkipReason.ALREADY_ATTEMPTED, AutoSubmitGuard.evaluate(inputs(settings = attempted)))
    }

    @Test
    fun `scheduled runs only start inside the window, manual runs any time before the cutoff`() {
        assertEquals(SkipReason.TOO_EARLY, AutoSubmitGuard.evaluate(inputs(now = at(23, 39, 59))))
        assertNull(AutoSubmitGuard.evaluate(inputs(now = at(23, 40))))
        assertNull(AutoSubmitGuard.evaluate(inputs(now = at(12, 0), trigger = AutoSubmitTrigger.MANUAL)))

        assertFalse(AutoSubmitGuard.isTooLate(at(23, 56, 59)))
        assertTrue(AutoSubmitGuard.isTooLate(at(23, 57)))
        assertEquals(LocalTime.of(23, 57), AutoSubmitGuard.LATEST_START)
    }

    @Test
    fun `seconds left count down to the 23_59 cutoff in the participants own zone`() {
        assertEquals(540L, AutoSubmitGuard.secondsLeft(at(23, 50)))
        assertEquals(0L, AutoSubmitGuard.secondsLeft(at(23, 59, 30)))
        // 23:50 in WIT (Jayapura) is 21:50 in Jakarta, but the cutoff is still 23:59 local to the participant.
        assertEquals(540L, AutoSubmitGuard.secondsLeft(at(23, 50, zone = ZoneId.of("Asia/Jayapura"))))
    }

    @Test
    fun `the next alarm is always strictly in the future and uses the participants zone`() {
        val jakartaNow = at(23, 30)
        assertEquals(
            at(23, 50).toInstant().toEpochMilli(),
            AutoSubmitSchedule.nextTriggerMillis(jakartaNow, AutoSubmitSchedule.SUBMIT),
        )
        // Exactly at 23:30 the 23:30 alarm is not "next": tomorrow's is.
        assertEquals(
            jakartaNow.plusDays(1).toInstant().toEpochMilli(),
            AutoSubmitSchedule.nextTriggerMillis(jakartaNow, AutoSubmitSchedule.LAST_CALL),
        )
        val wit = ZoneId.of("Asia/Jayapura")
        val witNow = at(20, 0, zone = wit)
        assertEquals(
            at(23, 50, zone = wit).toInstant().toEpochMilli(),
            AutoSubmitSchedule.nextTriggerMillis(witNow, AutoSubmitSchedule.SUBMIT),
        )
    }

    @Test
    fun `configurable schedule clamps to 17_00 through 23_55 and derives lastCall and early tolerance`() {
        assertEquals(LocalTime.of(17, 0), AutoSubmitSchedule.clampSubmitTime(15, 30))
        assertEquals(LocalTime.of(23, 55), AutoSubmitSchedule.clampSubmitTime(23, 59))
        assertEquals(LocalTime.of(21, 15), AutoSubmitSchedule.clampSubmitTime(21, 15))

        val custom = AutoSubmitSettings(enabled = true, submitHour = 21, submitMinute = 0)
        assertEquals(LocalTime.of(21, 0), AutoSubmitSchedule.submitTime(custom))
        assertEquals(LocalTime.of(20, 40), AutoSubmitSchedule.lastCallTime(custom))
        assertEquals(LocalTime.of(20, 50), AutoSubmitSchedule.earliestScheduled(custom))

        // Early run relative to custom 21:00 window is blocked; 20:50+ passes.
        assertEquals(SkipReason.TOO_EARLY, AutoSubmitGuard.evaluate(inputs(now = at(20, 49, 59), settings = custom)))
        assertNull(AutoSubmitGuard.evaluate(inputs(now = at(20, 50), settings = custom)))
        // Same-day draft and duplicate rules still hold at custom hours.
        assertEquals(
            SkipReason.DRAFT_NOT_TODAY,
            AutoSubmitGuard.evaluate(inputs(now = at(21, 0), settings = custom, draft = draft.copy(date = "2026-12-08"))),
        )
    }
}
