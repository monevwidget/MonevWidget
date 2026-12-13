package id.monev.widget.ui.autosubmit

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The safety rules the Auto-Input screen had before the redesign. This flow can send a real report, so the rules that
 * decide what is tappable, what asks for confirmation and what is shown after a result are pinned here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h2600dp-xxhdpi")
class AutoSubmitContentBehaviourTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val toggles = mutableListOf<Boolean>()
    private val timesChanged = mutableListOf<Pair<Int, Int>>()
    private val skips = mutableListOf<Boolean>()
    private var saved = 0
    private var dryRuns = 0
    private var sendRequests = 0
    private var confirmedSends = 0
    private var dismissedSends = 0
    private var confirmedEnables = 0
    private var dismissedNotices = 0
    private var alarmSettings = 0
    private val copiedDetails = mutableListOf<String>()

    private fun show(state: AutoSubmitUiState) {
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                AutoSubmitContent(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    actions = AutoSubmitActions(
                        onToggleEnabled = { toggles += it },
                        onChangeSubmitTime = { hour, minute -> timesChanged += hour to minute },
                        onSkipTodayChange = { skips += it },
                        onSaveDraft = { saved += 1 },
                        onDryRun = { dryRuns += 1 },
                        onRequestSend = { sendRequests += 1 },
                        onConfirmSend = { confirmedSends += 1 },
                        onDismissSendConfirm = { dismissedSends += 1 },
                        onConfirmEnable = { confirmedEnables += 1 },
                        onDismissDisclaimer = { dismissedNotices += 1 },
                        onOpenAlarmSettings = { alarmSettings += 1 },
                        onCopyDetails = { copiedDetails += it },
                    ),
                    animate = false,
                )
            }
        }
    }

    @Test
    fun realSendIsTappableEvenWhenTheDraftIsNotReadySoTheViewModelCanExplainWhy() {
        show(AutoSubmitFixtures.enabledEmptyDraft)
        composeRule.onNodeWithText("Kirim sekarang (nyata)").assertIsEnabled().performClick()
        assertEquals(1, sendRequests)
    }

    @Test
    fun realSendIsTappableEvenWhenAutoInputIsOff() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("Kirim sekarang (nyata)").assertIsEnabled().performClick()
        assertEquals(1, sendRequests)
    }

    @Test
    fun realSendIsLockedWhileASendIsRunning() {
        show(AutoSubmitFixtures.validDraft.copy(isSending = true))
        composeRule.onNodeWithText("Mengirim...").assertIsNotEnabled()
        composeRule.onNodeWithText("Kirim sekarang (nyata)").assertDoesNotExist()
    }

    @Test
    fun dryRunIsLockedWhileOneIsRunning() {
        show(AutoSubmitFixtures.validDraft.copy(isRunningDryRun = true))
        composeRule.onNodeWithText("Memeriksa...").assertIsNotEnabled()
    }

    @Test
    fun dryRunAndSaveWorkEvenWhileAutoInputIsOff() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("Uji coba (tidak mengirim)").assertIsEnabled().performClick()
        composeRule.onNodeWithText("Simpan draft").assertIsEnabled().performClick()
        assertEquals(1, dryRuns)
        assertEquals(1, saved)
    }

    @Test
    fun theSwitchAsksForTheOppositeOfItsCurrentState() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("Aktifkan Auto-Input").performClick()
        assertEquals(listOf(true), toggles)
    }

    @Test
    fun turningItOffIsImmediate() {
        show(AutoSubmitFixtures.validDraft)
        composeRule.onNodeWithText("Aktifkan Auto-Input").performClick()
        assertEquals(listOf(false), toggles)
    }

    @Test
    fun skipTodayExistsOnlyWhenEnabledAndShowsTheDate() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("Lewati hari ini (2026-12-10)").assertDoesNotExist()
    }

    @Test
    fun skipTodayTogglesTheOppositeValue() {
        show(AutoSubmitFixtures.validDraft)
        composeRule.onNodeWithText("Lewati hari ini (2026-12-10)").performClick()
        assertEquals(listOf(true), skips)
    }

    @Test
    fun theExactAlarmWarningAppearsOnlyWithoutThePermission() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("Buka pengaturan alarm").assertDoesNotExist()
    }

    @Test
    fun theExactAlarmWarningLeadsToSettings() {
        show(AutoSubmitFixtures.noExactAlarm)
        composeRule.onNodeWithText("Buka pengaturan alarm").performClick()
        assertEquals(1, alarmSettings)
    }

    @Test
    fun countersSayWhatIsStillMissingInWords() {
        show(AutoSubmitFixtures.partialDraft)
        composeRule.onNodeWithText("Sudah cukup").assertExists()
        composeRule.onNodeWithText("Kurang 58 karakter").assertExists()
        composeRule.onNodeWithText("Kurang 100 karakter").assertExists()
        // No "159/100": a count over the minimum reads like a score out of 100.
        composeRule.onNode(hasText("/100")).assertDoesNotExist()
    }

    @Test
    fun theAlarmDelayNoteIsAlwaysShown() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("Alarm bisa tertunda di beberapa HP").assertExists()
    }

    @Test
    fun failedSendShowsTheServerMessageWithTheRequestIdAndTheKind() {
        show(AutoSubmitFixtures.sendFailed)
        composeRule.onNodeWithText("Gagal dikirim").assertExists()
        composeRule.onNodeWithText("HTTP 422: Uraian aktivitas tidak valid (request-id 7f3a9c21-4b6e-4d0a-9c1f-5e2b8a60d314)").assertExists()
        composeRule.onNodeWithText("Jenis: Ditolak Monev (REJECTED).").assertExists()
        composeRule.onNodeWithText("Sisa waktu hari ini: 9 menit.").assertExists()

        composeRule.onNodeWithText("Salin detail").performClick()
        assertEquals(1, copiedDetails.size)
        assertTrue(copiedDetails.single().contains("request-id 7f3a9c21-4b6e-4d0a-9c1f-5e2b8a60d314"))
        assertTrue(copiedDetails.single().contains("REJECTED"))
    }

    @Test
    fun submittedSendSaysVerifiedWhenItWas() {
        show(AutoSubmitFixtures.sendSubmitted)
        composeRule.onNodeWithText("Berhasil dikirim").assertExists()
        composeRule.onNodeWithText("Absen dan laporan 2026-12-10 tercatat di Monev (dipastikan dengan membaca ulang).").assertExists()
    }

    @Test
    fun dryRunResultListsTheChecksAndTheRequestBody() {
        show(AutoSubmitFixtures.dryRunPassed)
        composeRule.onNodeWithText("Uji coba lolos. Tidak ada yang dikirim.").assertExists()
        composeRule.onNodeWithText("Absen hari ini belum tercatat").assertExists()
        composeRule.onNodeWithText("Yang akan dikirim:").assertExists()
    }

    @Test
    fun theSendConfirmationShowsExactlyWhatWillBeSentAndAsksBeforeSending() {
        show(
            AutoSubmitFixtures.validDraft.copy(
                activityLog = "  ${AutoSubmitFixtures.ACTIVITY}  ",
                showSendConfirm = true,
            ),
        )
        composeRule.onNodeWithText("Kirim ke Monev sekarang?").assertExists()
        listOf(AutoSubmitFixtures.ACTIVITY, AutoSubmitFixtures.LESSON, AutoSubmitFixtures.OBSTACLES).forEach { text ->
            composeRule.onNode(hasText(text) and hasAnyAncestor(isDialog())).assertExists()
        }
        assertEquals(0, confirmedSends)

        composeRule.onNodeWithText("Batal").performClick()
        assertEquals(1, dismissedSends)
        assertEquals(0, confirmedSends)

        composeRule.onNodeWithText("Kirim sekarang").performClick()
        assertEquals(1, confirmedSends)
    }

    @Test
    fun theNoticeBeforeEnablingStatesTheDeclarationAndNeedsAnExplicitYes() {
        show(AutoSubmitFixtures.disabled.copy(showDisclaimer = true))
        composeRule.onNodeWithText("Baca dulu sebelum mengaktifkan").assertExists()
        composeRule.onNodeWithText(
            "Portal Monev meminta pernyataan: \"$DECLARATION\". Dengan mengaktifkan ini kamu menyatakan hal yang sama untuk draft yang kamu simpan.",
        ).assertExists()
        composeRule.onNodeWithText("draft untuk hari ini dan tiap kolom minimal 100 karakter").assertExists()
        assertEquals(0, confirmedEnables)

        composeRule.onNodeWithText("Batal").performClick()
        assertEquals(1, dismissedNotices)
        assertEquals(0, confirmedEnables)

        composeRule.onNodeWithText("Saya mengerti, aktifkan").performClick()
        assertEquals(1, confirmedEnables)
    }

    @Test
    fun presetScheduleChipsUpdateTriggerTime() {
        show(AutoSubmitFixtures.disabled)
        composeRule.onNodeWithText("22:00").performClick()
        assertEquals(listOf(22 to 0), timesChanged)
    }
}
