package id.monev.widget.domain.model

import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.ThemeCatalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `dayStatus palette matches official Monev colors`() {
        assertEquals("#18A05E", DayStatus.APPROVED.colorHex)
        assertEquals(0xFF18A05EL, DayStatus.APPROVED.colorArgb)

        assertEquals("#D72638", DayStatus.ABSENT_OR_REJECTED.colorHex)
        assertEquals(0xFFD72638L, DayStatus.ABSENT_OR_REJECTED.colorArgb)

        assertEquals("#B85C00", DayStatus.NEEDS_REVISION.colorHex)
        assertEquals(0xFFB85C00L, DayStatus.NEEDS_REVISION.colorArgb)

        assertEquals("#253858", DayStatus.HOLIDAY.colorHex)
        assertEquals(0xFF253858L, DayStatus.HOLIDAY.colorArgb)

        assertEquals("#7C889B", DayStatus.NOT_FILLED.colorHex)
        assertEquals(0xFF7C889BL, DayStatus.NOT_FILLED.colorArgb)

        assertEquals(DayStatus.NEEDS_REVISION, DayStatus.fromColorHex("#b85c00"))
        assertTrue(DayStatus.APPROVED.isCompleted)
        assertFalse(DayStatus.HOLIDAY.requiresAction)
        assertTrue(DayStatus.NOT_FILLED.requiresAction)
    }

    @Test
    fun `dashboardSnapshot and licensePayload serialize cleanly`() {
        val profile = ParticipantProfile(
            id = "p-123",
            fullName = "Budi Santoso",
            startDate = "2026-09-01",
            endDate = "2026-12-31",
            participantStatus = "ACTIVE",
            provinceCode = "31",
            regencyCode = "3171",
            offDays = listOf("SATURDAY", "SUNDAY"),
        )
        val today = AttendanceDay(
            date = "2026-12-08",
            status = DayStatus.APPROVED,
            attendanceStatusRaw = "PRESENT",
            approvalStatusRaw = "APPROVED",
            isSubmitted = true,
            checkInTime = "08:05",
        )
        val snapshot = DashboardSnapshot(
            profile = profile,
            today = today,
            hasCheckedInToday = true,
            progressPercent = 72.5f,
            completedDays = 70,
            totalInternshipDays = 96,
            remainingDays = 26,
            currentStreak = 12,
            recentDays = listOf(today),
            lastSyncedEpochMillis = 1_765_200_000_000L,
        )

        val encodedSnapshot = json.encodeToString(snapshot)
        val decodedSnapshot = json.decodeFromString<DashboardSnapshot>(encodedSnapshot)
        assertEquals(snapshot, decodedSnapshot)

        val rawLicense = """
            {
              "user_hash": "abc123",
              "tier": "kopi_10k",
              "unlocked_themes": ["default", "cat_intern"],
              "issued_at": "2026-12-08T13:00:00Z"
            }
        """.trimIndent()
        val decodedLicense = json.decodeFromString<LicensePayload>(rawLicense)
        assertEquals("abc123", decodedLicense.userHash)
        assertEquals("kopi_10k", decodedLicense.tier)
        assertEquals(listOf("default", "cat_intern"), decodedLicense.unlockedThemes)
    }

    @Test
    fun `themeCatalog and donation DTOs align with backend contract`() {
        val ids = ThemeCatalog.allThemes.map { it.id }
        assertEquals(
            listOf("default_cat", "pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob", "moci", "chlowie", "mbul", "cimol", "supri", "bejo", "bleki"),
            ids,
        )
        val resolved = ThemeCatalog.resolveWithUnlocked(setOf("pixel_cat"))
        assertTrue(resolved.first { it.id == "default_cat" }.isUnlocked)
        assertTrue(resolved.first { it.id == "pixel_cat" }.isUnlocked)
        assertFalse(resolved.first { it.id == "retro_bot" }.isUnlocked)

        // Single supporter bundle: every paid theme uses the one Rp10.000 tier and a supporter unlocks all.
        assertEquals(ThemeTier.KOPI_10K, ThemeCatalog.SUPPORTER_TIER)
        assertEquals(
            setOf("pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob", "moci", "chlowie", "mbul", "cimol", "supri", "bejo", "bleki"),
            ThemeCatalog.paidThemeIds,
        )
        assertTrue(ThemeCatalog.allThemes.filter { it.id != "default_cat" }.all { it.tier == ThemeTier.KOPI_10K })
        assertTrue(ThemeCatalog.resolveWithUnlocked(emptySet(), isSupporter = true).all { it.isUnlocked })

        // Legacy tiers still parse so tokens issued before the bundle remain readable.
        assertEquals(5_000, ThemeTier.ESTEH_5K.priceIdr)
        assertEquals(25_000, ThemeTier.PAKET_25K.priceIdr)

        val rawOrder = """
            {
              "transaction_id": "tx-12345678",
              "tier": "esteh_5k",
              "amount": 5000,
              "currency": "IDR",
              "status": "PENDING",
              "qris_payload": "000201...",
              "expires_at": "2026-12-08T14:00:00Z"
            }
        """.trimIndent()
        val order = json.decodeFromString<DonationOrder>(rawOrder)
        assertEquals("tx-12345678", order.transactionId)
        assertEquals(5000, order.amount)

        val rawStatus = """
            {
              "transaction_id": "tx-12345678",
              "tier": "esteh_5k",
              "amount": 5000,
              "status": "PAID",
              "unlocked_themes": ["pixel_cat"],
              "license_token": "abc.def"
            }
        """.trimIndent()
        val statusResult = json.decodeFromString<DonationStatusResult>(rawStatus)
        assertEquals(DonationPaymentStatus.PAID, statusResult.status)
        assertEquals(listOf("pixel_cat"), statusResult.unlockedThemes)
        assertEquals("abc.def", statusResult.licenseToken)
    }
}
