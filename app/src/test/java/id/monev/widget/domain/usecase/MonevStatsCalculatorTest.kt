package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonevStatsCalculatorTest {

    private val calculator = MonevStatsCalculator()

    @Test
    fun `maps province codes to Indonesian timezones accurately`() {
        assertEquals(ZoneId.of("Asia/Jakarta"), MonevStatsCalculator.resolveZoneId("31"))
        assertEquals(ZoneId.of("Asia/Jakarta"), MonevStatsCalculator.resolveZoneId("35.78"))
        assertEquals(ZoneId.of("Asia/Jakarta"), MonevStatsCalculator.resolveZoneId(null))

        assertEquals(ZoneId.of("Asia/Makassar"), MonevStatsCalculator.resolveZoneId("51"))
        assertEquals(ZoneId.of("Asia/Makassar"), MonevStatsCalculator.resolveZoneId("64.71"))
        assertEquals(ZoneId.of("Asia/Makassar"), MonevStatsCalculator.resolveZoneId("73"))

        assertEquals(ZoneId.of("Asia/Jayapura"), MonevStatsCalculator.resolveZoneId("81"))
        assertEquals(ZoneId.of("Asia/Jayapura"), MonevStatsCalculator.resolveZoneId("91.71"))
        assertEquals(ZoneId.of("Asia/Jayapura"), MonevStatsCalculator.resolveZoneId("96"))
    }

    @Test
    fun `resolves participant lifecycle per BRLUDiND rules`() {
        val today = LocalDate.of(2026, 12, 8)
        assertEquals(
            "UPCOMING",
            MonevStatsCalculator.resolveParticipantLifecycle(
                startDate = "2027-01-01",
                endDate = "2027-03-01",
                activeInternship = false,
                statusReason = null,
                today = today,
            ),
        )
        assertEquals(
            "INACTIVE",
            MonevStatsCalculator.resolveParticipantLifecycle(
                startDate = "2027-01-01",
                endDate = "2027-03-01",
                activeInternship = false,
                statusReason = "WITHDRAWAL",
                today = today,
            ),
        )
        assertEquals(
            "INACTIVE",
            MonevStatsCalculator.resolveParticipantLifecycle(
                startDate = "2026-09-01",
                endDate = "2026-12-01",
                activeInternship = true,
                statusReason = null,
                today = today,
            ),
        )
        assertEquals(
            "ACTIVE",
            MonevStatsCalculator.resolveParticipantLifecycle(
                startDate = "2026-09-01",
                endDate = "2026-12-31",
                activeInternship = true,
                statusReason = null,
                today = today,
            ),
        )
    }

    @Test
    fun `filters regional holidays and resolves scope and type precedence`() {
        val holidays = listOf(
            HolidayRecord("2026-12-01", "Nasional A", "NATIONAL", "NATIONAL"),
            HolidayRecord("2026-12-01", "Provinsi A", "REGIONAL", "PROVINCE", provinceCode = "31"),
            HolidayRecord("2026-12-01", "Kabupaten Force", "FORCE_MAJEURE", "REGENCY", regencyCode = "31.71"),
            HolidayRecord("2026-12-01", "Kabupaten Regional", "REGIONAL", "REGENCY", regencyCode = "3171"),
            HolidayRecord("2026-12-02", "Provinsi Lain", "REGIONAL", "PROVINCE", provinceCode = "32"),
            HolidayRecord("2026-12-03", "Provinsi Force", "FORCE_MAJEURE", "PROVINCE", provinceCode = "31"),
            HolidayRecord("2026-12-03", "Provinsi Regional", "REGIONAL", "PROVINCE", provinceCode = "31"),
        )

        val resolved = MonevStatsCalculator.filterAndResolveHolidays(
            holidays = holidays,
            provinceCode = "31",
            regencyCode = "31.71",
        )
        assertEquals(2, resolved.size)
        assertEquals("Kabupaten Force", resolved["2026-12-01"]?.name)
        assertEquals("Provinsi Force", resolved["2026-12-03"]?.name)
        assertFalse(resolved.containsKey("2026-12-02"))

        // When user has empty region codes, drop all non-NATIONAL holidays.
        val nationalOnly = MonevStatsCalculator.filterAndResolveHolidays(holidays, null, "")
        assertEquals(1, nationalOnly.size)
        assertEquals("Nasional A", nationalOnly["2026-12-01"]?.name)
    }

    @Test
    fun `applies Dj-UBjbN day status precedence and calculates metrics and streak`() {
        // Range: Mon 2026-11-30 .. Fri 2026-12-11 (2 weeks = 10 weekdays, minus 1 holiday on Wed 12-02 = 9 workdays)
        val profile = ParticipantProfile(
            id = "p-1",
            fullName = "Dewi Lestari",
            startDate = "2026-11-30",
            endDate = "2026-12-11",
            participantStatus = "ACTIVE",
            provinceCode = "31",
            regencyCode = "3171",
            offDays = listOf("SATURDAY", "SUNDAY"),
        )
        val today = LocalDate.of(2026, 12, 8) // Tuesday

        val attendances = listOf(
            AttendanceRecord("2026-11-30", "PRESENT", "APPROVED"), // Mon: APPROVED
            AttendanceRecord("2026-12-01", "ABSENT", null), // Tue: ABSENT_OR_REJECTED (breaks older streak)
            AttendanceRecord("2026-12-02", "PRESENT", "APPROVED"), // Wed: overridden by holiday -> HOLIDAY
            AttendanceRecord("2026-12-03", "PRESENT", "APPROVED"), // Thu: overridden by NEEDS_REVISION log -> NEEDS_REVISION
            AttendanceRecord("2026-12-04", "ON_LEAVE", "APPROVED"), // Fri: APPROVED (streak 1)
            AttendanceRecord("2026-12-07", "PRESENT", "SUBMITTED"), // Mon: SUBMITTED -> APPROVED (streak 2)
        )
        val dailyLogs = listOf(
            DailyLogRecord("2026-12-03", "NEEDS_REVISION", "Perlu detail"),
            DailyLogRecord("2026-12-04", "COMPLETED", "Izin disetujui"),
            DailyLogRecord("2026-12-07", "COMPLETED", "Implementasi fitur"),
        )
        val holidays = listOf(
            HolidayRecord("2026-12-02", "Cuti Bersama", "NATIONAL", "NATIONAL"),
        )

        // Case 1: Tuesday 2026-12-08 NOT checked in yet -> streak stays 2 from Fri + Mon!
        val beforeCheckIn = calculator.calculate(
            profile = profile,
            homeStatus = HomeStatusRecord(date = "2026-12-08", hasAttendance = false),
            attendances = attendances,
            dailyLogs = dailyLogs,
            holidays = holidays,
            todayOverride = today,
            lastSyncedEpochMillis = 1_765_200_000_000L,
        )

        assertEquals(9, beforeCheckIn.totalInternshipDays)
        assertEquals(3, beforeCheckIn.completedDays) // Nov 30, Dec 4, Dec 7
        assertEquals(4, beforeCheckIn.remainingDays) // Dec 8, 9, 10, 11
        assertEquals(2, beforeCheckIn.currentStreak) // Dec 4 + Dec 7 (skipped Sat/Sun, Dec 8 unfilled doesn't break)
        assertFalse(beforeCheckIn.hasCheckedInToday)
        assertFalse(beforeCheckIn.isTodayHoliday)
        assertEquals(DayStatus.NOT_FILLED, beforeCheckIn.today?.status)
        assertEquals(7, beforeCheckIn.recentDays.size)
        assertEquals("2026-12-02", beforeCheckIn.recentDays.first().date)
        assertEquals(DayStatus.HOLIDAY, beforeCheckIn.recentDays[0].status)
        assertEquals(DayStatus.NEEDS_REVISION, beforeCheckIn.recentDays[1].status)
        assertEquals(DayStatus.APPROVED, beforeCheckIn.recentDays[2].status)
        assertEquals(DayStatus.HOLIDAY, beforeCheckIn.recentDays[3].status)
        assertEquals(DayStatus.HOLIDAY, beforeCheckIn.recentDays[4].status)
        assertEquals(DayStatus.APPROVED, beforeCheckIn.recentDays[5].status)
        assertEquals(DayStatus.NOT_FILLED, beforeCheckIn.recentDays[6].status)
        assertTrue(beforeCheckIn.progressPercent in 33.3f..33.4f)

        // Case 2: Tuesday 2026-12-08 checked in -> streak becomes 3, remaining becomes 3
        val afterCheckIn = calculator.calculate(
            profile = profile,
            homeStatus = HomeStatusRecord(date = "2026-12-08", hasAttendance = true),
            attendances = attendances + AttendanceRecord("2026-12-08", "PRESENT", "SUBMITTED"),
            dailyLogs = dailyLogs + DailyLogRecord("2026-12-08", "COMPLETED"),
            holidays = holidays,
            todayOverride = today,
            lastSyncedEpochMillis = 1_765_200_000_000L,
        )
        assertTrue(afterCheckIn.hasCheckedInToday)
        assertEquals(4, afterCheckIn.completedDays)
        assertEquals(3, afterCheckIn.remainingDays)
        assertEquals(3, afterCheckIn.currentStreak)
        assertEquals(DayStatus.APPROVED, afterCheckIn.today?.status)
    }
}
