package id.monev.widget.ui.friends

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import id.monev.widget.domain.repository.Friend
import id.monev.widget.ui.theme.MonevTheme
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The rules the Tracking Teman screen had before the redesign: enabled states, limits and confirmations. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1400dp-xxhdpi")
class FriendsContentBehaviourTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val enabled = mutableListOf<String>()
    private val added = mutableListOf<String>()
    private val responses = mutableListOf<Pair<String, Boolean>>()
    private val unlinked = mutableListOf<String>()
    private var disabled = 0
    private var shared = 0
    private var copied = 0
    private val nudged = mutableListOf<Friend>()

    private fun show(state: FriendsUiState, now: ZonedDateTime = FriendsFixtures.now) {
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                FriendsContent(
                    uiState = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    actions = FriendsActions(
                        onEnable = { enabled += it },
                        onAddFriend = { added += it },
                        onRespond = { handle, accept -> responses += handle to accept },
                        onUnlink = { unlinked += it },
                        onDisable = { disabled += 1 },
                        onShareCode = { shared += 1 },
                        onCopyCode = { copied += 1 },
                        onNudge = { nudged += it },
                    ),
                    now = now,
                    animate = false,
                )
            }
        }
    }

    @Test
    fun enableNeedsANicknameAndKeepsItWithinTwentyFourCharacters() {
        show(FriendsFixtures.notEnabled)
        composeRule.onNodeWithText("Aktifkan Tracking Teman").assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextInput("a".repeat(30))
        composeRule.onNode(hasSetTextAction()).assertTextContains("a".repeat(24))
        composeRule.onNode(hasSetTextAction()).assert(!hasText("a".repeat(25), substring = true))

        composeRule.onNodeWithText("Aktifkan Tracking Teman").assertIsEnabled().performClick()
        assertEquals(listOf("a".repeat(24)), enabled)
    }

    @Test
    fun enableIsBlockedWhileWorking() {
        show(FriendsFixtures.notEnabled.copy(isWorking = true))
        composeRule.onNodeWithText("Mengaktifkan...").assertIsNotEnabled()
    }

    @Test
    fun refreshIsOnlyOfferedWhileTheFeatureIsOn() {
        show(FriendsFixtures.notEnabled)
        composeRule.onNodeWithContentDescription("Perbarui").assertDoesNotExist()
    }

    @Test
    fun refreshIsOfferedWhenTheFeatureIsOn() {
        show(FriendsFixtures.enabledNoFriends)
        composeRule.onNodeWithContentDescription("Perbarui").assertExists()
    }

    @Test
    fun shareAndCopyAreWired() {
        show(FriendsFixtures.enabledNoFriends)
        composeRule.onNodeWithText("Bagikan kode").performClick()
        composeRule.onNodeWithText("Salin").performClick()
        assertEquals(1, shared)
        assertEquals(1, copied)
    }

    @Test
    fun acceptAndDeclineSendTheRightAnswer() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Terima").performClick()
        composeRule.onNodeWithText("Tolak").performClick()
        assertEquals(listOf("D2YF7KQM" to true, "D2YF7KQM" to false), responses)
    }

    @Test
    fun requestsFriendsAndLeaveAreBlockedWhileWorking() {
        show(FriendsFixtures.withFriends.copy(isWorking = true))
        composeRule.onNodeWithText("Terima").assertIsNotEnabled()
        composeRule.onNodeWithText("Tolak").assertIsNotEnabled()
        composeRule.onNodeWithText("Kirim permintaan").assertIsNotEnabled()
        composeRule.onNodeWithText("Nonaktifkan & hapus data saya").assertIsNotEnabled()
    }

    @Test
    fun addFriendSendsTheCodeAndClearsTheField() {
        show(FriendsFixtures.enabledNoFriends)
        composeRule.onNodeWithText("Kirim permintaan").assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextInput("MN-ABCD-EFGHIJKLMNOP")
        composeRule.onNodeWithText("Kirim permintaan").assertIsEnabled().performClick()

        assertEquals(listOf("MN-ABCD-EFGHIJKL"), added) // cut at 16 characters like before
        composeRule.onNodeWithText("Kirim permintaan").assertIsNotEnabled()
    }

    @Test
    fun removingAFriendAsksFirst() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithContentDescription("Hapus Budi Santoso dari daftar teman").performClick()
        composeRule.onNodeWithText("Hapus Budi Santoso?").assertExists()
        assertTrue(unlinked.isEmpty())

        composeRule.onNodeWithText("Batal").performClick()
        assertTrue(unlinked.isEmpty())

        composeRule.onNodeWithContentDescription("Hapus Budi Santoso dari daftar teman").performClick()
        composeRule.onNodeWithText("Hapus").performClick()
        assertEquals(listOf("H3NR8T2A"), unlinked)
    }

    @Test
    fun leavingAsksFirstAndOnlyThenDisables() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Nonaktifkan & hapus data saya").performClick()
        composeRule.onNodeWithText("Nonaktifkan Tracking Teman?").assertExists()
        assertEquals(0, disabled)

        composeRule.onNodeWithText("Batal").performClick()
        assertEquals(0, disabled)

        composeRule.onNodeWithText("Nonaktifkan & hapus data saya").performClick()
        composeRule.onNodeWithText("Nonaktifkan").performClick()
        assertEquals(1, disabled)
    }

    @Test
    fun onlyAFriendWhoHasNotFilledIsNudgedAndOnlyFromHalfPastFive() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Colek via WhatsApp").performClick()
        assertEquals(listOf(FriendsFixtures.waitingFriend), nudged)
    }

    @Test
    fun noNudgeBeforeHalfPastFive() {
        show(FriendsFixtures.withFriends, now = FriendsFixtures.now.withHour(10))
        composeRule.onNodeWithText("Colek via WhatsApp").assertDoesNotExist()
    }

    @Test
    fun noNudgeOnAHoliday() {
        show(FriendsFixtures.withFriends.copy(isWorkDay = false))
        composeRule.onNodeWithText("Colek via WhatsApp").assertDoesNotExist()
    }
}
