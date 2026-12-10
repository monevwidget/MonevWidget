package id.monev.widget.widget

import id.monev.widget.R
import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetThemeAssetsTest {

    @Test
    fun `all 12 themes and 5 states map cleanly to 60 distinct mascot assets`() {
        val themeIds = ThemeCatalog.allThemes.map { it.id }
        assertEquals(
            listOf("default_cat", "pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob", "moci", "chlowie", "mbul", "cimol", "supri", "bejo", "bleki"),
            themeIds,
        )

        val expectedByThemeAndState = mapOf(
            ("default_cat" to WidgetMascotState.ALERT_RED) to R.drawable.widget_default_cat_alert,
            ("default_cat" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_default_cat_happy,
            ("default_cat" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_default_cat_holiday,
            ("default_cat" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_default_cat_revision,
            ("default_cat" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_default_cat_expired,
            ("pixel_cat" to WidgetMascotState.ALERT_RED) to R.drawable.widget_pixel_cat_alert,
            ("pixel_cat" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_pixel_cat_happy,
            ("pixel_cat" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_pixel_cat_holiday,
            ("pixel_cat" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_pixel_cat_revision,
            ("pixel_cat" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_pixel_cat_expired,
            ("retro_bot" to WidgetMascotState.ALERT_RED) to R.drawable.widget_retro_bot_alert,
            ("retro_bot" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_retro_bot_happy,
            ("retro_bot" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_retro_bot_holiday,
            ("retro_bot" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_retro_bot_revision,
            ("retro_bot" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_retro_bot_expired,
            ("cyber_shiba" to WidgetMascotState.ALERT_RED) to R.drawable.widget_cyber_shiba_alert,
            ("cyber_shiba" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_cyber_shiba_happy,
            ("cyber_shiba" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_cyber_shiba_holiday,
            ("cyber_shiba" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_cyber_shiba_revision,
            ("cyber_shiba" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_cyber_shiba_expired,
            ("kawaii_blob" to WidgetMascotState.ALERT_RED) to R.drawable.widget_kawaii_blob_alert,
            ("kawaii_blob" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_kawaii_blob_happy,
            ("kawaii_blob" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_kawaii_blob_holiday,
            ("kawaii_blob" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_kawaii_blob_revision,
            ("kawaii_blob" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_kawaii_blob_expired,
            ("moci" to WidgetMascotState.ALERT_RED) to R.drawable.widget_moci_alert,
            ("moci" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_moci_happy,
            ("moci" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_moci_holiday,
            ("moci" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_moci_revision,
            ("moci" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_moci_expired,
            ("chlowie" to WidgetMascotState.ALERT_RED) to R.drawable.widget_chlowie_alert,
            ("chlowie" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_chlowie_happy,
            ("chlowie" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_chlowie_holiday,
            ("chlowie" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_chlowie_revision,
            ("chlowie" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_chlowie_expired,
            ("mbul" to WidgetMascotState.ALERT_RED) to R.drawable.widget_mbul_alert,
            ("mbul" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_mbul_happy,
            ("mbul" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_mbul_holiday,
            ("mbul" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_mbul_revision,
            ("mbul" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_mbul_expired,
            ("cimol" to WidgetMascotState.ALERT_RED) to R.drawable.widget_cimol_alert,
            ("cimol" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_cimol_happy,
            ("cimol" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_cimol_holiday,
            ("cimol" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_cimol_revision,
            ("cimol" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_cimol_expired,
            ("supri" to WidgetMascotState.ALERT_RED) to R.drawable.widget_supri_alert,
            ("supri" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_supri_happy,
            ("supri" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_supri_holiday,
            ("supri" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_supri_revision,
            ("supri" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_supri_expired,
            ("bejo" to WidgetMascotState.ALERT_RED) to R.drawable.widget_bejo_alert,
            ("bejo" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_bejo_happy,
            ("bejo" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_bejo_holiday,
            ("bejo" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_bejo_revision,
            ("bejo" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_bejo_expired,
            ("bleki" to WidgetMascotState.ALERT_RED) to R.drawable.widget_bleki_alert,
            ("bleki" to WidgetMascotState.HAPPY_GREEN) to R.drawable.widget_bleki_happy,
            ("bleki" to WidgetMascotState.CHILL_HOLIDAY) to R.drawable.widget_bleki_holiday,
            ("bleki" to WidgetMascotState.FIX_REVISION) to R.drawable.widget_bleki_revision,
            ("bleki" to WidgetMascotState.EXPIRED_GRAY) to R.drawable.widget_bleki_expired,
        )

        val resolvedNames = mutableListOf<String>()
        val resolvedDrawables = mutableListOf<Int>()
        for (themeId in themeIds) {
            for (state in WidgetMascotState.entries) {
                resolvedNames.add(WidgetThemeAssets.getMascotDrawableName(themeId, state))
                val actualDrawable = WidgetThemeAssets.getMascotDrawable(themeId, state)
                assertEquals(
                    "Mismatch for ($themeId, $state)",
                    expectedByThemeAndState[themeId to state],
                    actualDrawable,
                )
                resolvedDrawables.add(actualDrawable)
            }
        }

        assertEquals(60, resolvedNames.size)
        assertEquals(60, resolvedNames.distinct().size)
        if (resolvedDrawables.any { it != 0 }) {
            assertEquals(60, resolvedDrawables.distinct().size)
        }
    }

    @Test
    fun `large mascot art exists for the bitmap themes and the other themes reuse the widget drawable`() {
        val bitmapThemes = listOf("moci", "chlowie", "mbul", "cimol", "supri", "bejo", "bleki")
        val allLarge = mutableListOf<Int>()
        for (themeId in bitmapThemes) {
            val large = WidgetMascotState.entries.map { WidgetThemeAssets.getLargeMascotDrawable(themeId, it) }
            val small = WidgetMascotState.entries.map { WidgetThemeAssets.getMascotDrawable(themeId, it) }
            assertEquals(5, large.distinct().size)
            assertTrue("large and widget art must be different files", large.intersect(small.toSet()).isEmpty())
            allLarge += large
        }
        assertEquals("every bitmap theme has its own large art", allLarge.size, allLarge.distinct().size)
        for (themeId in ThemeCatalog.allThemes.map { it.id }.filter { it !in bitmapThemes }) {
            for (state in WidgetMascotState.entries) {
                assertEquals(
                    WidgetThemeAssets.getMascotDrawable(themeId, state),
                    WidgetThemeAssets.getLargeMascotDrawable(themeId, state),
                )
            }
        }
    }

    @Test
    fun `unknown or locked theme falls back safely to default_cat`() {
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, WidgetThemeAssets.resolveThemeId(null))
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, WidgetThemeAssets.resolveThemeId("nonexistent"))
        assertEquals("pixel_cat", WidgetThemeAssets.resolveThemeId(" pixel_cat "))

        val lockedPrefs = ThemePreferences(
            activeThemeId = "cyber_shiba",
            unlockedThemeIds = setOf("default_cat", "pixel_cat"),
        )
        assertEquals(ThemeCatalog.DEFAULT_THEME_ID, WidgetThemeAssets.resolveUnlockedThemeId(lockedPrefs))

        val unlockedPrefs = lockedPrefs.copy(unlockedThemeIds = setOf("cyber_shiba"))
        assertEquals("cyber_shiba", WidgetThemeAssets.resolveUnlockedThemeId(unlockedPrefs))
    }

    @Test
    fun `resolveState maps official Monev colors and state precedence`() {
        assertEquals(
            WidgetMascotState.EXPIRED_GRAY,
            WidgetThemeAssets.resolveState(snapshot = null, sessionValid = false),
        )
        assertEquals(0xFF7C889BL, WidgetMascotState.EXPIRED_GRAY.colorArgb)

        val activeNotCheckedIn = sampleSnapshot(hasCheckedInToday = false, isTodayHoliday = false)
        assertEquals(
            WidgetMascotState.ALERT_RED,
            WidgetThemeAssets.resolveState(activeNotCheckedIn, sessionValid = true),
        )
        assertEquals(0xFFD72638L, WidgetMascotState.ALERT_RED.colorArgb)

        val checkedIn = sampleSnapshot(
            hasCheckedInToday = true,
            todayStatus = DayStatus.APPROVED,
        )
        assertEquals(
            WidgetMascotState.HAPPY_GREEN,
            WidgetThemeAssets.resolveState(checkedIn, sessionValid = true),
        )
        assertEquals(0xFF18A05EL, WidgetMascotState.HAPPY_GREEN.colorArgb)

        val holiday = sampleSnapshot(isTodayHoliday = true, todayStatus = DayStatus.HOLIDAY)
        assertEquals(
            WidgetMascotState.CHILL_HOLIDAY,
            WidgetThemeAssets.resolveState(holiday, sessionValid = true),
        )
        assertEquals(0xFF253858L, WidgetMascotState.CHILL_HOLIDAY.colorArgb)

        val needsRevision = sampleSnapshot(
            hasCheckedInToday = true,
            todayStatus = DayStatus.NEEDS_REVISION,
        )
        assertEquals(
            WidgetMascotState.FIX_REVISION,
            WidgetThemeAssets.resolveState(needsRevision, sessionValid = true),
        )
        assertEquals(0xFFB85C00L, WidgetMascotState.FIX_REVISION.colorArgb)

        val sessionExpiredSnapshot = checkedIn.copy(sessionExpired = true)
        assertEquals(
            WidgetMascotState.EXPIRED_GRAY,
            WidgetThemeAssets.resolveState(sessionExpiredSnapshot, sessionValid = true),
        )
    }

    @Test
    fun `resolveState prevents stale previous-day check-in from rendering green today`() {
        val yesterdayCheckedIn = sampleSnapshot(
            date = "2026-12-07",
            hasCheckedInToday = true,
            todayStatus = DayStatus.APPROVED,
            offDays = listOf("SATURDAY", "SUNDAY"),
        )

        // Tuesday 2026-12-08 (workday) -> must NOT stay green from 2026-12-07
        assertEquals(
            WidgetMascotState.ALERT_RED,
            WidgetThemeAssets.resolveState(
                snapshot = yesterdayCheckedIn,
                sessionValid = true,
                currentDateStr = "2026-12-08",
            ),
        )

        // Saturday 2026-12-12 (scheduled offDay) -> chill holiday
        assertEquals(
            WidgetMascotState.CHILL_HOLIDAY,
            WidgetThemeAssets.resolveState(
                snapshot = yesterdayCheckedIn,
                sessionValid = true,
                currentDateStr = "2026-12-12",
            ),
        )
    }

    @Test
    fun `resolveParticipantZoneId and formatSyncTimestamp behave deterministically`() {
        assertEquals(ZoneId.of("Asia/Jakarta"), WidgetThemeAssets.resolveParticipantZoneId("31.71"))
        assertEquals(ZoneId.of("Asia/Makassar"), WidgetThemeAssets.resolveParticipantZoneId("51.03"))
        assertEquals(ZoneId.of("Asia/Jayapura"), WidgetThemeAssets.resolveParticipantZoneId("91.71"))

        assertEquals(
            "Belum sync",
            WidgetThemeAssets.formatSyncTimestamp(0L, isFromCache = false),
        )

        val wib = ZoneId.of("Asia/Jakarta")
        val nowMillis = Instant.parse("2026-12-08T10:05:00Z").toEpochMilli() // 17:05 WIB
        val sameDaySync = Instant.parse("2026-12-08T10:00:00Z").toEpochMilli() // 17:00 WIB
        val prevDaySync = Instant.parse("2026-12-07T10:00:00Z").toEpochMilli() // 07/12 17:00 WIB

        assertEquals(
            "17:00",
            WidgetThemeAssets.formatSyncTimestamp(sameDaySync, isFromCache = false, zoneId = wib, nowMillis = nowMillis),
        )
        assertEquals(
            "17:00 (Cache)",
            WidgetThemeAssets.formatSyncTimestamp(sameDaySync, isFromCache = true, zoneId = wib, nowMillis = nowMillis),
        )
        assertTrue(
            WidgetThemeAssets.formatSyncTimestamp(prevDaySync, isFromCache = false, zoneId = wib, nowMillis = nowMillis)
                .startsWith("07/12 "),
        )
    }

    private fun sampleSnapshot(
        date: String = "2026-12-08",
        hasCheckedInToday: Boolean = false,
        isTodayHoliday: Boolean = false,
        todayStatus: DayStatus = DayStatus.NOT_FILLED,
        participantStatus: String = "ACTIVE",
        offDays: List<String> = listOf("SATURDAY", "SUNDAY"),
    ): DashboardSnapshot {
        return DashboardSnapshot(
            profile = ParticipantProfile(
                id = "p-1",
                fullName = "Budi Santoso",
                startDate = "2026-09-01",
                endDate = "2026-12-31",
                participantStatus = participantStatus,
                provinceCode = "31",
                offDays = offDays,
            ),
            today = AttendanceDay(
                date = date,
                status = todayStatus,
                isSubmitted = hasCheckedInToday,
                isHoliday = isTodayHoliday,
                holidayName = if (isTodayHoliday) "Hari Libur Nasional" else null,
            ),
            hasCheckedInToday = hasCheckedInToday,
            isTodayHoliday = isTodayHoliday,
            progressPercent = 68f,
            completedDays = 68,
            totalInternshipDays = 100,
            remainingDays = 32,
            currentStreak = 7,
            lastSyncedEpochMillis = 1_765_200_000_000L,
        )
    }
}
