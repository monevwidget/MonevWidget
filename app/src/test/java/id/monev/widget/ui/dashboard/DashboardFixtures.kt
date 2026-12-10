package id.monev.widget.ui.dashboard

import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.usecase.ReadinessId
import id.monev.widget.domain.usecase.ReadinessItem
import id.monev.widget.domain.usecase.ReadinessReport

/** Fixed data for screenshot tests, so every picture is deterministic and readable at a glance. */
internal object DashboardFixtures {
    val profile = ParticipantProfile(
        id = "p-1",
        fullName = "Gymnastiar Al Khoarizmy",
        companyName = "Set. BNSP",
        positionName = "Data Science",
        startDate = "2026-11-16",
        endDate = "2027-05-15",
        participantStatus = "ACTIVE",
    )

    private val week = listOf(
        AttendanceDay("2026-12-03", DayStatus.APPROVED),
        AttendanceDay("2026-12-04", DayStatus.APPROVED),
        AttendanceDay("2026-12-05", DayStatus.HOLIDAY),
        AttendanceDay("2026-12-06", DayStatus.HOLIDAY),
        AttendanceDay("2026-12-07", DayStatus.APPROVED),
        AttendanceDay("2026-12-08", DayStatus.NEEDS_REVISION),
        AttendanceDay("2026-12-09", DayStatus.NOT_FILLED),
    )

    fun snapshot(
        today: DayStatus = DayStatus.APPROVED,
        checkedIn: Boolean = today == DayStatus.APPROVED,
        holiday: Boolean = false,
        fromCache: Boolean = false,
        expired: Boolean = false,
    ) = DashboardSnapshot(
        profile = profile,
        today = AttendanceDay("2026-12-09", today, holidayName = if (holiday) "Hari Natal" else null),
        hasCheckedInToday = checkedIn,
        isTodayHoliday = holiday,
        progressPercent = 15.5f,
        completedDays = 18,
        totalInternshipDays = 116,
        remainingDays = 98,
        currentStreak = 18,
        recentDays = week,
        lastSyncedEpochMillis = 1_796_821_000_000L,
        isFromCache = fromCache,
        sessionExpired = expired,
    )

    val readinessOpen = ReadinessReport(
        items = listOf(
            ReadinessItem(ReadinessId.NOTIFICATIONS, "Notifikasi", "", done = true),
            ReadinessItem(ReadinessId.EXACT_ALARMS, "Alarm tepat waktu", "", done = true),
            ReadinessItem(ReadinessId.BATTERY, "Baterai tanpa pembatasan", "", done = false),
            ReadinessItem(ReadinessId.AUTOSTART, "Berjalan di latar belakang", "", done = false, verifiable = false),
        ),
    )

    val readinessDone = ReadinessReport(
        items = listOf(ReadinessItem(ReadinessId.NOTIFICATIONS, "Notifikasi", "", done = true)),
    )
}
