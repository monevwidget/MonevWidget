package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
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
    fun `maps a filled day to FILLED with the streak and active cat theme`() {
        val payload = BuddyStatusLogic.payloadFrom(
            snapshot(todayStatus = DayStatus.APPROVED, checkedIn = true),
            wed,
            themeId = "moci",
        )
        assertEquals(BuddyStatusPayload("2026-12-09", FriendStatus.FILLED, 4, "moci"), payload)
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
    fun `sends any changed report including initial and new-day NOT_FILLED while skipping duplicates`() {
        val notFilled = BuddyStatusPayload("2026-12-09", FriendStatus.NOT_FILLED, 4, "default_cat")
        val filled = BuddyStatusPayload("2026-12-09", FriendStatus.FILLED, 5, "default_cat")

        // First report of a new day (even NOT_FILLED) is sent so groups show "Belum absen" instead of "Belum ada kabar".
        assertTrue(BuddyStatusLogic.shouldPush(notFilled, null))
        assertTrue(BuddyStatusLogic.shouldPush(notFilled, filled.copy(date = "2026-12-08")))
        assertFalse(BuddyStatusLogic.shouldPush(notFilled, notFilled))
        assertTrue(BuddyStatusLogic.shouldPush(notFilled.copy(themeId = "moci"), notFilled))
        // Status transitions and theme changes within the day are sent once.
        assertTrue(BuddyStatusLogic.shouldPush(filled, notFilled))
        assertTrue(BuddyStatusLogic.shouldPush(filled, filled.copy(status = FriendStatus.REVISION)))
        assertTrue(BuddyStatusLogic.shouldPush(filled.copy(themeId = "chlowie"), filled))
        // Identical report is skipped.
        assertFalse(BuddyStatusLogic.shouldPush(filled, filled))
        // Retracting an earlier same-day report is allowed.
        assertTrue(BuddyStatusLogic.shouldPush(notFilled, filled.copy(streak = 4)))
    }

    @Test
    fun `a report from another day counts as unknown`() {
        val member = GroupMember("ABCDEFGH", "Dina", status = FriendStatus.FILLED, statusDate = "2026-12-08", streak = 3)
        assertEquals(FriendStatus.UNKNOWN, BuddyStatusLogic.effectiveStatus(member, LocalDate.of(2026, 12, 9)))
        assertEquals(FriendStatus.FILLED, BuddyStatusLogic.effectiveStatus(member, LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun `nudges only unfilled members other than self after 17_30 on a work day`() {
        val unknown = GroupMember("ABCDEFGH", "Dina")
        val self = GroupMember("SELF1234", "Raka", status = FriendStatus.NOT_FILLED, statusDate = "2026-12-09")
        val filled = GroupMember("ABCDEFGH", "Dina", status = FriendStatus.FILLED, statusDate = "2026-12-09")
        val holiday = GroupMember("ABCDEFGH", "Dina", status = FriendStatus.HOLIDAY, statusDate = "2026-12-09")
        val revision = GroupMember("ABCDEFGH", "Dina", status = FriendStatus.REVISION, statusDate = "2026-12-09")

        assertTrue(BuddyStatusLogic.shouldNudge(unknown, wed.withHour(17).withMinute(30), isWorkDay = true, selfHandle = "SELF1234"))
        assertFalse(BuddyStatusLogic.shouldNudge(self, wed.withHour(18), isWorkDay = true, selfHandle = "SELF1234"))
        assertFalse(BuddyStatusLogic.shouldNudge(unknown, wed.withHour(17).withMinute(29), isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(unknown, wed, isWorkDay = false))
        assertFalse(BuddyStatusLogic.shouldNudge(filled, wed, isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(holiday, wed, isWorkDay = true))
        assertFalse(BuddyStatusLogic.shouldNudge(revision, wed, isWorkDay = true))
        assertTrue(BuddyStatusLogic.nudgeText(unknown).contains("Dina"))
    }

    @Test
    fun `hourly alerts include only confirmed NOT_FILLED members in opted-in groups and ignore UNKNOWN`() {
        val today = LocalDate.of(2026, 12, 9)
        val group1 = BuddyGroup(
            groupId = "GR123456",
            name = "Tim A",
            ownerHandle = "SELF1234",
            members = listOf(
                GroupMember("SELF1234", "Raka", status = FriendStatus.NOT_FILLED, statusDate = "2026-12-09"),
                GroupMember("MEMB2222", "Budi", status = FriendStatus.NOT_FILLED, statusDate = "2026-12-09"),
                GroupMember("MEMB3333", "Citra", status = FriendStatus.UNKNOWN, statusDate = "2026-12-09"),
                GroupMember("MEMB4444", "Dina", status = FriendStatus.FILLED, statusDate = "2026-12-08"), // stale -> UNKNOWN
                GroupMember("MEMB5555", "Eka", status = FriendStatus.FILLED, statusDate = "2026-12-09"),
            ),
        )
        val group2 = BuddyGroup(
            groupId = "GR654321",
            name = "Tim B",
            ownerHandle = "MEMB2222",
            members = listOf(
                GroupMember("MEMB6666", "Farah", status = FriendStatus.NOT_FILLED, statusDate = "2026-12-09"),
            ),
        )

        val alerts = BuddyStatusLogic.collectNotFilledAlerts(
            groups = listOf(group1, group2),
            notifyGroupIds = setOf("GR123456"),
            selfHandle = "SELF1234",
            today = today,
            isWorkDay = true,
        )
        assertEquals(1, alerts.size)
        assertEquals(listOf("Budi"), alerts[0].missingMembers.map { it.nickname })
        val summary = BuddyStatusLogic.formatGroupAlertSummary(alerts)!!
        assertEquals("1 teman di Tim A belum absen", summary.first)
        assertTrue(summary.second.contains("Budi"))

        assertTrue(
            BuddyStatusLogic.collectNotFilledAlerts(
                groups = listOf(group1, group2),
                notifyGroupIds = setOf("GR123456", "GR654321"),
                selfHandle = "SELF1234",
                today = today,
                isWorkDay = false,
            ).isEmpty(),
        )
    }

    @Test
    fun `group codes and nicknames normalize like the backend`() {
        assertEquals("ABCD2345", BuddyGroupCode.normalize("GR-ABCD-2345"))
        assertEquals("ABCD2345", BuddyGroupCode.normalize("abcd 2345"))
        assertEquals("GR-ABCD-2345", BuddyGroupCode.format("ABCD2345"))
        assertNull(BuddyGroupCode.normalize("ABCD0IO1"))
        assertNull(BuddyGroupCode.normalize("short"))

        assertEquals("Tim Data", BuddyGroupCode.normalizeGroupName("  Tim   Data "))
        assertNull(BuddyGroupCode.normalizeGroupName(""))
        assertNull(BuddyGroupCode.normalizeGroupName("<script>"))

        assertEquals("Bad name", BuddyInvite.normalizeNickname("  Bad \n  name "))
        assertEquals("Rizki_1", BuddyInvite.normalizeNickname("Rizki_1"))
        assertNull(BuddyInvite.normalizeNickname(""))
        assertNull(BuddyInvite.normalizeNickname("<b>"))
        assertNull(BuddyInvite.normalizeNickname("x".repeat(25)))
    }
}
