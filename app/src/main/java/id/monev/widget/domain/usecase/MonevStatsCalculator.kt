package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class AttendanceRecord(
    val date: String,
    val status: String,
    val approvalStatus: String? = null,
    val activitySummary: String? = null,
    val createdAt: String? = null,
)

data class DailyLogRecord(
    val date: String,
    val state: String,
    val activityLog: String? = null,
    val createdAt: String? = null,
)

data class HolidayRecord(
    val date: String,
    val name: String,
    val type: String,
    val scope: String,
    val provinceCode: String? = null,
    val regencyCode: String? = null,
)

data class HomeStatusRecord(
    val date: String,
    val hasAttendance: Boolean = false,
    val isHoliday: Boolean = false,
    val isScheduledOffDay: Boolean = false,
    val holidayName: String? = null,
)

/**
 * Pure domain calculator for Monev timezone resolution, holiday region filtering/precedence,
 * per-day status merging (`Dj-UBjbN.js` / `Cpr9fSlH.js`), progress %, countdown, and streak.
 */
class MonevStatsCalculator {

    fun calculate(
        profile: ParticipantProfile,
        homeStatus: HomeStatusRecord? = null,
        attendances: List<AttendanceRecord> = emptyList(),
        dailyLogs: List<DailyLogRecord> = emptyList(),
        holidays: List<HolidayRecord> = emptyList(),
        todayOverride: LocalDate? = null,
        lastSyncedEpochMillis: Long = System.currentTimeMillis(),
        isFromCache: Boolean = false,
        sessionExpired: Boolean = false,
    ): DashboardSnapshot {
        val zoneId = resolveZoneId(profile.provinceCode)
        val clockMillis = if (lastSyncedEpochMillis > 0L) lastSyncedEpochMillis else System.currentTimeMillis()
        val today = todayOverride
            ?: parseLocalDate(homeStatus?.date)
            ?: LocalDate.ofInstant(Instant.ofEpochMilli(clockMillis), zoneId)

        val offDays = profile.offDays.mapNotNull { raw ->
            runCatching { DayOfWeek.valueOf(raw.trim().uppercase()) }.getOrNull()
        }.toSet()

        val filteredHolidays = filterAndResolveHolidays(
            holidays = holidays,
            provinceCode = profile.provinceCode,
            regencyCode = profile.regencyCode,
        ).mapNotNull { (dateKey, record) ->
            parseLocalDate(dateKey)?.let { it to record }
        }.toMap()

        val attendanceByDate = indexLatestByDate(attendances, { it.date }, { it.createdAt })
        val dailyLogByDate = indexLatestByDate(dailyLogs, { it.date }, { it.createdAt })

        val startDate = parseLocalDate(profile.startDate)
        val endDate = parseLocalDate(profile.endDate)

        val dayMap = linkedMapOf<LocalDate, AttendanceDay>()
        if (startDate != null && endDate != null && !endDate.isBefore(startDate)) {
            val totalSpan = ChronoUnit.DAYS.between(startDate, endDate).coerceAtMost(MAX_CALENDAR_SPAN_DAYS)
            for (offset in 0..totalSpan) {
                val date = startDate.plusDays(offset)
                dayMap[date] = resolveDayStatus(
                    date = date,
                    offDays = offDays,
                    holiday = filteredHolidays[date],
                    attendance = attendanceByDate[date],
                    dailyLog = dailyLogByDate[date],
                )
            }
        }

        val rawToday = dayMap[today] ?: resolveDayStatus(
            date = today,
            offDays = offDays,
            holiday = filteredHolidays[today],
            attendance = attendanceByDate[today],
            dailyLog = dailyLogByDate[today],
        )

        val matchingHome = homeStatus?.takeIf { parseLocalDate(it.date) == today }
        val isTodayHoliday = if (matchingHome != null) {
            matchingHome.isScheduledOffDay || matchingHome.isHoliday || rawToday.status == DayStatus.HOLIDAY
        } else {
            rawToday.status == DayStatus.HOLIDAY
        }
        val hasCheckedInToday = if (matchingHome != null) {
            !isTodayHoliday && (matchingHome.hasAttendance || rawToday.isSubmitted)
        } else {
            !isTodayHoliday && rawToday.isSubmitted
        }

        val resolvedToday = when {
            isTodayHoliday && rawToday.status != DayStatus.HOLIDAY -> {
                rawToday.copy(
                    status = DayStatus.HOLIDAY,
                    isHoliday = true,
                    holidayName = rawToday.holidayName ?: matchingHome?.holidayName,
                    holidayScope = rawToday.holidayScope ?: if (matchingHome?.isScheduledOffDay == true) {
                        SCOPE_SCHEDULED_OFF_DAY
                    } else {
                        null
                    },
                )
            }

            hasCheckedInToday && rawToday.status == DayStatus.NOT_FILLED -> {
                rawToday.copy(
                    status = DayStatus.APPROVED,
                    isSubmitted = true,
                )
            }

            else -> rawToday
        }

        if (today in dayMap) {
            dayMap[today] = resolvedToday
        }

        val orderedDays = dayMap.values.toList()
        val workdays = orderedDays.filter { it.status != DayStatus.HOLIDAY }
        val totalInternshipDays = workdays.size
        val completedDays = workdays.count { it.status.isCompleted }

        val remainingDays = when {
            startDate == null || endDate == null || endDate.isBefore(startDate) -> 0
            today.isBefore(startDate) -> totalInternshipDays
            today.isAfter(endDate) -> 0
            else -> workdays.count { day ->
                val dayDate = LocalDate.parse(day.date)
                dayDate.isAfter(today) || (dayDate == today && !hasCheckedInToday)
            }
        }

        val progressPercent = if (totalInternshipDays > 0) {
            ((completedDays.toFloat() / totalInternshipDays.toFloat()) * 100f).coerceIn(0f, 100f)
        } else {
            0f
        }

        val currentStreak = calculateStreak(
            dayMap = dayMap,
            startDate = startDate,
            endDate = endDate,
            today = today,
            hasCheckedInToday = hasCheckedInToday,
        )

        val recentDays = buildRecentDays(
            dayMap = dayMap,
            startDate = startDate,
            endDate = endDate,
            today = today,
        )

        return DashboardSnapshot(
            profile = profile,
            today = resolvedToday,
            hasCheckedInToday = hasCheckedInToday,
            isTodayHoliday = isTodayHoliday,
            progressPercent = progressPercent,
            completedDays = completedDays,
            totalInternshipDays = totalInternshipDays,
            remainingDays = remainingDays,
            currentStreak = currentStreak,
            recentDays = recentDays,
            lastSyncedEpochMillis = lastSyncedEpochMillis,
            isFromCache = isFromCache,
            sessionExpired = sessionExpired,
        )
    }

    private fun calculateStreak(
        dayMap: Map<LocalDate, AttendanceDay>,
        startDate: LocalDate?,
        endDate: LocalDate?,
        today: LocalDate,
        hasCheckedInToday: Boolean,
    ): Int {
        if (startDate == null || endDate == null || endDate.isBefore(startDate) || today.isBefore(startDate)) {
            return 0
        }
        var streak = 0
        var cursor = minOf(today, endDate)
        while (!cursor.isBefore(startDate)) {
            val day = dayMap[cursor]
            if (day == null || day.status == DayStatus.HOLIDAY) {
                cursor = cursor.minusDays(1)
                continue
            }
            if (cursor == today && !hasCheckedInToday && day.status == DayStatus.NOT_FILLED) {
                cursor = cursor.minusDays(1)
                continue
            }
            if (day.status.isCompleted) {
                streak++
                cursor = cursor.minusDays(1)
            } else {
                break
            }
        }
        return streak
    }

    private fun buildRecentDays(
        dayMap: Map<LocalDate, AttendanceDay>,
        startDate: LocalDate?,
        endDate: LocalDate?,
        today: LocalDate,
    ): List<AttendanceDay> {
        if (startDate == null || endDate == null || endDate.isBefore(startDate) || today.isBefore(startDate)) {
            return emptyList()
        }
        val windowEnd = minOf(today, endDate)
        val windowStart = maxOf(windowEnd.minusDays(RECENT_DAYS_COUNT - 1L), startDate)
        val result = mutableListOf<AttendanceDay>()
        var cursor = windowStart
        while (!cursor.isAfter(windowEnd)) {
            dayMap[cursor]?.let(result::add)
            cursor = cursor.plusDays(1)
        }
        return result
    }

    companion object {
        private const val MAX_CALENDAR_SPAN_DAYS = 1500L
        private const val RECENT_DAYS_COUNT = 7
        private const val SCOPE_SCHEDULED_OFF_DAY = "SCHEDULED_OFF_DAY"

        private val WITA_PROVINCE_PREFIXES = setOf(
            "51", "52", "53",
            "63", "64", "65",
            "71", "72", "73", "74", "75", "76",
        )
        private val WIT_PROVINCE_PREFIXES = setOf(
            "81", "82",
            "91", "92", "93", "94", "95", "96",
        )
        private val INACTIVE_REASONS = setOf(
            "ABSENCE_DEACTIVATION",
            "WITHDRAWAL",
            "DROPOUT",
            "TERMINATED",
        )

        /** Resolves Indonesian IANA timezone from BPS province code (`CHeyQD39.js`). */
        fun resolveZoneId(provinceCode: String?): ZoneId {
            val prefix = normalizeRegionCode(provinceCode).take(2)
            return when (prefix) {
                in WITA_PROVINCE_PREFIXES -> ZoneId.of("Asia/Makassar")
                in WIT_PROVINCE_PREFIXES -> ZoneId.of("Asia/Jayapura")
                else -> ZoneId.of("Asia/Jakarta")
            }
        }

        /** Computes participant lifecycle (`ACTIVE` / `UPCOMING` / `INACTIVE`) per `BRLUDiND.js`. */
        fun resolveParticipantLifecycle(
            startDate: String?,
            endDate: String?,
            activeInternship: Boolean?,
            statusReason: String?,
            today: LocalDate,
        ): String {
            val start = parseLocalDate(startDate) ?: return "INACTIVE"
            val end = parseLocalDate(endDate) ?: return "INACTIVE"
            val normalizedReason = statusReason?.trim()?.uppercase()
            return when {
                today.isBefore(start) && normalizedReason !in INACTIVE_REASONS -> "UPCOMING"
                normalizedReason in INACTIVE_REASONS || activeInternship == false || today.isAfter(end) -> "INACTIVE"
                else -> "ACTIVE"
            }
        }

        /**
         * Filters holidays by participant region (`Cpr9fSlH.js`) and deduplicates by date
         * using precedence: scope `NATIONAL < PROVINCE < REGENCY`, tie-break `NATIONAL < REGIONAL < FORCE_MAJEURE`.
         */
        fun filterAndResolveHolidays(
            holidays: List<HolidayRecord>,
            provinceCode: String?,
            regencyCode: String?,
        ): Map<String, HolidayRecord> {
            val userProv = normalizeRegionCode(provinceCode)
            val userReg = normalizeRegionCode(regencyCode)
            val resolved = linkedMapOf<String, HolidayRecord>()

            for (holiday in holidays) {
                val dateKey = parseLocalDate(holiday.date)?.toString() ?: continue
                val scope = holiday.scope.trim().uppercase()
                val matchesRegion = when (scope) {
                    "NATIONAL" -> true
                    "PROVINCE" -> userProv.isNotEmpty() && normalizeRegionCode(holiday.provinceCode) == userProv
                    "REGENCY" -> userReg.isNotEmpty() && normalizeRegionCode(holiday.regencyCode) == userReg
                    else -> false
                }
                if (!matchesRegion) continue

                val existing = resolved[dateKey]
                if (existing == null || compareHolidayPrecedence(holiday, existing) > 0) {
                    resolved[dateKey] = holiday.copy(date = dateKey, scope = scope, type = holiday.type.trim().uppercase())
                }
            }
            return resolved
        }

        /** Merges off-day, holiday, attendance, and daily log into [AttendanceDay] per `Dj-UBjbN.js`. */
        fun resolveDayStatus(
            date: LocalDate,
            offDays: Set<DayOfWeek>,
            holiday: HolidayRecord?,
            attendance: AttendanceRecord?,
            dailyLog: DailyLogRecord?,
        ): AttendanceDay {
            val attStatus = attendance?.status?.trim()?.uppercase()
            val appStatus = attendance?.approvalStatus?.trim()?.uppercase()
            val logState = dailyLog?.state?.trim()?.uppercase()
            val summary = dailyLog?.activityLog?.takeIf { it.isNotBlank() } ?: attendance?.activitySummary

            if (date.dayOfWeek in offDays || holiday != null) {
                return AttendanceDay(
                    date = date.toString(),
                    status = DayStatus.HOLIDAY,
                    attendanceStatusRaw = attStatus,
                    approvalStatusRaw = appStatus,
                    dailyLogStatusRaw = logState,
                    isSubmitted = false,
                    activitySummary = summary,
                    isHoliday = true,
                    holidayName = holiday?.name,
                    holidayScope = holiday?.scope ?: SCOPE_SCHEDULED_OFF_DAY,
                )
            }

            val hasAttendanceRecord = attStatus == "PRESENT" || attStatus == "ON_LEAVE"
            val status: DayStatus
            val isSubmitted: Boolean
            val isDayOff: Boolean

            when {
                attStatus == "DAYOFF" -> {
                    status = DayStatus.HOLIDAY
                    isSubmitted = false
                    isDayOff = true
                }

                attStatus == "ABSENT" -> {
                    status = DayStatus.ABSENT_OR_REJECTED
                    isSubmitted = false
                    isDayOff = false
                }

                logState == "NEEDS_REVISION" -> {
                    status = DayStatus.NEEDS_REVISION
                    isSubmitted = hasAttendanceRecord
                    isDayOff = false
                }

                appStatus == "REJECTED" || logState == "REJECTED" -> {
                    status = DayStatus.ABSENT_OR_REJECTED
                    isSubmitted = false
                    isDayOff = false
                }

                logState == "REVISION_SUBMITTED" ||
                    logState == "COMPLETED" ||
                    logState == "APPROVED" ||
                    logState == "SUBMITTED" ||
                    appStatus == "APPROVED" ||
                    appStatus == "SUBMITTED" -> {
                    status = DayStatus.APPROVED
                    isSubmitted = true
                    isDayOff = false
                }

                else -> {
                    status = DayStatus.NOT_FILLED
                    isSubmitted = hasAttendanceRecord
                    isDayOff = false
                }
            }

            return AttendanceDay(
                date = date.toString(),
                status = status,
                attendanceStatusRaw = attStatus,
                approvalStatusRaw = appStatus,
                dailyLogStatusRaw = logState,
                isSubmitted = isSubmitted,
                activitySummary = summary,
                isHoliday = isDayOff,
            )
        }

        fun normalizeRegionCode(code: String?): String =
            code?.replace(".", "")?.trim().orEmpty()

        fun parseLocalDate(raw: String?): LocalDate? {
            val trimmed = raw?.trim()?.take(10) ?: return null
            if (trimmed.length != 10) return null
            return runCatching { LocalDate.parse(trimmed) }.getOrNull()
        }

        private fun compareHolidayPrecedence(candidate: HolidayRecord, current: HolidayRecord): Int {
            val scopeDiff = scopeRank(candidate.scope) - scopeRank(current.scope)
            if (scopeDiff != 0) return scopeDiff
            return typeRank(candidate.type) - typeRank(current.type)
        }

        private fun scopeRank(scope: String): Int = when (scope.trim().uppercase()) {
            "NATIONAL" -> 1
            "PROVINCE" -> 2
            "REGENCY" -> 3
            else -> 0
        }

        private fun typeRank(type: String): Int = when (type.trim().uppercase()) {
            "NATIONAL" -> 1
            "REGIONAL" -> 2
            "FORCE_MAJEURE" -> 3
            else -> 0
        }

        private fun <T> indexLatestByDate(
            items: List<T>,
            dateSelector: (T) -> String,
            createdAtSelector: (T) -> String?,
        ): Map<LocalDate, T> {
            val map = linkedMapOf<LocalDate, T>()
            for (item in items) {
                val date = parseLocalDate(dateSelector(item)) ?: continue
                val existing = map[date]
                if (existing == null) {
                    map[date] = item
                } else {
                    val existingCreated = createdAtSelector(existing).orEmpty()
                    val candidateCreated = createdAtSelector(item).orEmpty()
                    if (candidateCreated >= existingCreated) {
                        map[date] = item
                    }
                }
            }
            return map
        }
    }
}
