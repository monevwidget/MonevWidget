package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendStatus
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuddyStatusLogicTest {

    private val zone = ZoneId.of("Asia/Jakarta")
    private val wed = ZonedDateTime.of(2026, 12, 9, 18, 0, 0, 0, zone)

    private fun snapshot(
        todayStatus: DayStatus = DayStatus.NOT_FILLED,
        date: String = "2026-12-09",
        checkedIn: Boolean = false,
        holiday: Boolean = false,
        lifecycle: String = "ACTIVE",
        expired: Boolean = false,
        streak: Int = 4,
    ) = DashboardSnapshot(
        profile = ParticipantProfile(
            id = "1",
            fullName = "Peserta",
            startDate = "2026-11-16",
            endDate = "2027-05-15",
            participantStatus = lifecycle,
        ),
        today = AttendanceDay(date = date, status = todayStatus),
        hasCheckedInToday = checkedIn,
        isTodayHoliday = holiday,
        currentStreak = streak,
        sessionExpired = expired,
    )

    @Test
    fun `maps a filled day to FILLED with the streak`() {
        val payload = BuddyStatusLogic.payloadFrom(
            snapshot(todayStatus = DayStatus.APPROVED, checkedIn = true),
            wed,
        )
        assertEquals(BuddyStatusPayload("2026-12-09", FriendStatus.FILLED, 4), payload)
    }

    @Test
    fun `maps holiday revision and not filled`() {
        assertEquals(
            FriendStatus.HOLIDAY,
            BuddyStatusLogic.payloadFrom(snapshot(todayStatus = DayStatus.HOLIDAY, holiday = true), wed)?.status,
        )
        assertEquals(
            FriendStatus.REVISION,
            BuddyStatusLogic.payloadFrom(snapshot(todayStatus = DayStatus.NEEDS_REVISION, checkedIn = true), wed)?.status,
        )
        assertEquals(FriendStatus.NOT_FILLED, BuddyStatusLogic.payloadFrom(snapshot(), wed)?.status)
    }

    @Test
    fun `reports nothing for a stale cache an expired session or an inactive participant`() {
        assertNull(BuddyStatusLogic.payloadFrom(snapshot(date = "2026-12-08"), wed))
        assertNull(BuddyStatusLogic.payloadFrom(snapshot(expired = true), wed))
        assertNull(BuddyStatusLogic.payloadFrom(snapshot(lifecycle = "INACTIVE"), wed))
        assertNull(BuddyStatusLogic.payloadFrom(snapshot(lifecycle = "UPCOMING"), wed))
        assertNull(BuddyStatusLogic.payloadFrom(snapshot().copy(today = null), wed))
    }

    @Test
    fun `only sends changes and never a plain not-filled report`() {
        val notFilled = BuddyStatusPayload("2026-12-09", FriendStatus.NOT_FILLED, 4)
        val filled = BuddyStatusPayload("2026-12-09", FriendStatus.FILLED, 5)

        // A plain "not filled yet" is silence, not a write.
        assertFalse(BuddyStatusLogic.shouldPush(notFilled, null))
        assertFalse(BuddyStatusLogic.shouldPush(notFilled, filled.copy(date = "2026-12-08")))
        // First real report of the day, and a change within the day.
        assertTrue(BuddyStatusLogic.shouldPush(filled, null))
        assertTrue(BuddyStatusLogic.shouldPush(filled, filled.copy(status = FriendStatus.REVISION)))
        // Identical report is skipped.
        assertFalse(BuddyStatusLogic.shouldPush(filled, filled))
        // Retracting an earlier same-day report is allowed.
        assertTrue(BuddyStatusLogic.shouldPush(notFilled, filled.copy(streak = 4)))
    }

    @Test
    fun `a report from another day counts as unknown`() {
        val friend = Friend("ABCDEFGH", "Dina", FriendStatus.FILLED, statusDate = "2026-12-08", streak = 3)
        assertEquals(FriendStatus.UNKNOWN, BuddyStatusLogic.effectiveStatus(friend, LocalDate.of(2026, 12, 9)))
        assertEquals(FriendStatus.FILLED, BuddyStatusLogic.effectiveStatus(friend, LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun `nudges only unfilled friends after 17_30 on a work day`() {
        val unknown = Friend("ABCDEFGH", "Dina")
        val filled = Friend("ABCDEFGH", "Dina", FriendStatus.FILLED, statusDate = "2026-12-09")
        val holiday = Friend("ABCDEFGH", "Dina", FriendStatus.HOLIDAY, statusDate = "2026-12-09")
        val revision = Friend("ABCDEFGH", "Dina", FriendStatus.REVISION, statusDate = "2026-12-09")

        assertTrue(BuddyStatusLogic.shouldNudge(unknown, wed.withHour(17).withMinute(30), isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(unknown, wed.withHour(17).withMinute(29), isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(unknown, wed, isWorkDay = false))
        assertFalse(BuddyStatusLogic.shouldNudge(filled, wed, isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(holiday, wed, isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(revision, wed, isWorkDay = true))
        assertTrue(BuddyStatusLogic.nudgeText(unknown).contains("Dina"))
    }

    @Test
    fun `invite codes normalize like the backend`() {
        assertEquals("ABCD2345", BuddyInvite.normalize("MN-ABCD-2345"))
        assertEquals("ABCD2345", BuddyInvite.normalize("abcd 2345"))
        assertEquals("ABCD2345", BuddyInvite.normalize("ABCD2345"))
        assertNull(BuddyInvite.normalize("ABCD0IO1"))
        assertNull(BuddyInvite.normalize("short"))
        assertNull(BuddyInvite.normalize(null))
        assertEquals("MN-ABCD-2345", BuddyInvite.format("ABCD2345"))
    }

    @Test
    fun `nicknames are trimmed collapsed and validated`() {
        assertEquals("Bad name", BuddyInvite.normalizeNickname("  Bad \n  name "))
        assertEquals("Rizki_1", BuddyInvite.normalizeNickname("Rizki_1"))
        assertNull(BuddyInvite.normalizeNickname(""))
        assertNull(BuddyInvite.normalizeNickname("<b>"))
        assertNull(BuddyInvite.normalizeNickname("x".repeat(25)))
    }
}
