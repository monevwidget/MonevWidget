package id.monev.widget.ui.themes

import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.ui.FakeDonationRepository
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.FakeThemePreferenceRepository
import id.monev.widget.ui.FakeWidgetUpdater
import id.monev.widget.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemeStoreViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    @Test
    fun `selectTheme applies unlocked theme and updates widgets`() = runTest(testDispatcher) {
        val monevRepo = FakeMonevRepository()
        val themeRepo = FakeThemePreferenceRepository(
            ThemePreferences(
                activeThemeId = "default_cat",
                unlockedThemeIds = setOf("default_cat", "pixel_cat"),
            ),
        )
        val donationRepo = FakeDonationRepository()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = ThemeStoreViewModel(
            monevRepository = monevRepo,
            themeRepository = themeRepo,
            donationRepository = donationRepo,
            widgetUpdater = widgetUpdater,
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()

        viewModel.selectTheme("pixel_cat")
        runCurrent()

        assertEquals(listOf("pixel_cat"), themeRepo.selectedThemeCalls)
        assertEquals("pixel_cat", viewModel.uiState.value.activeThemeId)
        assertEquals(1, widgetUpdater.updateCount)
    }

    @Test
    fun `selectTheme on locked theme opens the single supporter donation sheet`() = runTest(testDispatcher) {
        val monevRepo = FakeMonevRepository()
        val themeRepo = FakeThemePreferenceRepository()
        val donationRepo = FakeDonationRepository()
        donationRepo.createResult = Result.success(
            DonationOrder(
                transactionId = "tx-locked",
                tier = "kopi_10k",
                amount = 10_000,
                qrisPayload = "000201010211",
                expiresAt = "2026-12-08T15:00:00Z",
            ),
        )
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = ThemeStoreViewModel(
            monevRepository = monevRepo,
            themeRepository = themeRepo,
            donationRepository = donationRepo,
            widgetUpdater = widgetUpdater,
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()

        viewModel.selectTheme("retro_bot")
        runCurrent()

        assertTrue(themeRepo.selectedThemeCalls.isEmpty())
        val sheet = viewModel.uiState.value.donationSheet
        assertNotNull(sheet)
        assertEquals(ThemeTier.KOPI_10K, sheet?.selectedTier)
        assertEquals("tx-locked", sheet?.order?.transactionId)
    }

    @Test
    fun `openDonationSheet refuses order creation when public key is not configured`() = runTest(testDispatcher) {
        val monevRepo = FakeMonevRepository()
        val themeRepo = FakeThemePreferenceRepository()
        val donationRepo = FakeDonationRepository()
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = ThemeStoreViewModel(
            monevRepository = monevRepo,
            themeRepository = themeRepo,
            donationRepository = donationRepo,
            widgetUpdater = widgetUpdater,
            ed25519PublicKeyConfigured = false,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()

        viewModel.openDonationSheet()
        runCurrent()

        assertFalse(viewModel.uiState.value.isPublicKeyConfigured)
        assertTrue(donationRepo.createCalls.isEmpty())
        val sheet = viewModel.uiState.value.donationSheet
        assertNotNull(sheet)
        assertNotNull(sheet?.errorMessage)
        assertNull(sheet?.order)
    }

    @Test
    fun `donation polling verifies Ed25519 license unlocks themes and updates widgets`() = runTest(testDispatcher) {
        val expectedHash = "b".repeat(64)
        val monevRepo = FakeMonevRepository(userHash = expectedHash)
        val themeRepo = FakeThemePreferenceRepository()
        val donationRepo = FakeDonationRepository()
        donationRepo.createResult = Result.success(
            DonationOrder(
                transactionId = "tx-100",
                tier = "kopi_10k",
                amount = 10_000,
                qrisPayload = "00020101021226",
                expiresAt = "2026-12-08T15:00:00Z",
            ),
        )
        donationRepo.statusQueue.addLast(
            Result.success(
                DonationStatusResult(
                    transactionId = "tx-100",
                    tier = "kopi_10k",
                    amount = 10_000,
                    status = DonationPaymentStatus.PENDING,
                ),
            ),
        )
        donationRepo.statusQueue.addLast(
            Result.success(
                DonationStatusResult(
                    transactionId = "tx-100",
                    tier = "kopi_10k",
                    amount = 10_000,
                    status = DonationPaymentStatus.PAID,
                    unlockedThemes = listOf("pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"),
                    licenseToken = "payload_b64.sig_b64",
                ),
            ),
        )
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = ThemeStoreViewModel(
            monevRepository = monevRepo,
            themeRepository = themeRepo,
            donationRepository = donationRepo,
            widgetUpdater = widgetUpdater,
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
            maxPollAttempts = 5,
        )
        runCurrent()

        viewModel.openDonationSheet()
        runCurrent()
        assertEquals("tx-100", viewModel.uiState.value.donationSheet?.order?.transactionId)

        // First poll -> PENDING
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(DonationPaymentStatus.PENDING, viewModel.uiState.value.donationSheet?.status)

        // Second poll -> PAID + license verified
        advanceTimeBy(1_000L)
        runCurrent()
        val sheet = viewModel.uiState.value.donationSheet
        assertEquals(DonationPaymentStatus.PAID, sheet?.status)
        assertNotNull(sheet?.unlockedSuccessMessage)
        assertNull(sheet?.errorMessage)
        assertEquals(1, widgetUpdater.updateCount)

        assertEquals(listOf(ThemeTier.KOPI_10K), donationRepo.createCalls.map { it.second })
        assertTrue(viewModel.uiState.value.isSupporter)
        viewModel.uiState.value.themes.forEach { assertTrue("${it.id} should be unlocked", it.isUnlocked) }
    }

    @Test
    fun `grandfathered Rp5k donor sees every theme unlocked and no donation sheet when selecting one`() = runTest(testDispatcher) {
        val themeRepo = FakeThemePreferenceRepository(
            ThemePreferences(
                activeThemeId = "pixel_cat",
                unlockedThemeIds = setOf("default_cat", "pixel_cat"),
                licenseToken = "payload.sig",
                licensedUserHash = "c".repeat(64),
            ),
        )
        val viewModel = ThemeStoreViewModel(
            monevRepository = FakeMonevRepository(),
            themeRepository = themeRepo,
            donationRepository = FakeDonationRepository(),
            widgetUpdater = FakeWidgetUpdater(),
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()

        assertTrue(viewModel.uiState.value.isSupporter)
        assertTrue(viewModel.uiState.value.themes.all { it.isUnlocked })

        viewModel.selectTheme("kawaii_blob")
        runCurrent()

        assertNull(viewModel.uiState.value.donationSheet)
        assertEquals(listOf("kawaii_blob"), themeRepo.selectedThemeCalls)
        assertEquals("kawaii_blob", viewModel.uiState.value.activeThemeId)
    }

    @Test
    fun `without a license the store is not in supporter state and paid themes stay locked`() = runTest(testDispatcher) {
        val viewModel = ThemeStoreViewModel(
            monevRepository = FakeMonevRepository(),
            themeRepository = FakeThemePreferenceRepository(),
            donationRepository = FakeDonationRepository(),
            widgetUpdater = FakeWidgetUpdater(),
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()

        assertFalse(viewModel.uiState.value.isSupporter)
        assertEquals(
            setOf("default_cat"),
            viewModel.uiState.value.themes.filter { it.isUnlocked }.map { it.id }.toSet(),
        )
    }

    @Test
    fun `expired status stops polling and displays error`() = runTest(testDispatcher) {
        val monevRepo = FakeMonevRepository()
        val themeRepo = FakeThemePreferenceRepository()
        val donationRepo = FakeDonationRepository()
        donationRepo.createResult = Result.success(
            DonationOrder(
                transactionId = "tx-exp",
                tier = "kopi_10k",
                amount = 10_000,
                qrisPayload = "000201",
                expiresAt = "2026-12-08T15:00:00Z",
            ),
        )
        donationRepo.statusQueue.addLast(
            Result.success(
                DonationStatusResult(
                    transactionId = "tx-exp",
                    tier = "kopi_10k",
                    amount = 10_000,
                    status = DonationPaymentStatus.EXPIRED,
                ),
            ),
        )
        val widgetUpdater = FakeWidgetUpdater()

        val viewModel = ThemeStoreViewModel(
            monevRepository = monevRepo,
            themeRepository = themeRepo,
            donationRepository = donationRepo,
            widgetUpdater = widgetUpdater,
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
            maxPollAttempts = 5,
        )
        runCurrent()

        viewModel.openDonationSheet()
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()

        val sheet = viewModel.uiState.value.donationSheet
        assertEquals(DonationPaymentStatus.EXPIRED, sheet?.status)
        assertNotNull(sheet?.errorMessage)
        assertEquals(0, widgetUpdater.updateCount)
    }

    @Test
    fun `before the unlock the paid themes are one bundle and only the free theme is listed on its own`() = runTest(testDispatcher) {
        val viewModel = ThemeStoreViewModel(
            monevRepository = FakeMonevRepository(),
            themeRepository = FakeThemePreferenceRepository(),
            donationRepository = FakeDonationRepository(),
            widgetUpdater = FakeWidgetUpdater(),
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()
        val state = viewModel.uiState.value

        assertEquals(listOf("default_cat"), state.visibleThemes.map { it.id })
        assertEquals(
            listOf("pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob", "moci", "chlowie", "mbul", "cimol", "supri", "bejo", "bleki"),
            state.bundleThemes.map { it.id },
        )
        assertTrue(state.bundleThemes.none { it.isUnlocked })
    }

    @Test
    fun `after the unlock every theme is listed so the supporter can pick any`() = runTest(testDispatcher) {
        val themeRepo = FakeThemePreferenceRepository(
            ThemePreferences(licenseToken = "payload.sig", licensedUserHash = "d".repeat(64)),
        )
        val viewModel = ThemeStoreViewModel(
            monevRepository = FakeMonevRepository(),
            themeRepository = themeRepo,
            donationRepository = FakeDonationRepository(),
            widgetUpdater = FakeWidgetUpdater(),
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
        runCurrent()

        assertEquals(ThemeCatalog.allThemes.size, viewModel.uiState.value.visibleThemes.size)
        assertTrue(viewModel.uiState.value.visibleThemes.all { it.isUnlocked })
    }
}
