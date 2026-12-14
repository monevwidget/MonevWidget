package id.monev.widget.ui.friends

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.GroupMember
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1800dp-xxhdpi")
class FriendsContentBehaviourTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val enabled = mutableListOf<String>()
    private val created = mutableListOf<String>()
    private val joined = mutableListOf<String>()
    private val left = mutableListOf<String>()
    private val rotated = mutableListOf<String>()
    private val notified = mutableListOf<Pair<String, Boolean>>()
    private var disabled = 0
    private var refreshed = 0
    private var shared = 0
    private var copied = 0
    private val nudged = mutableListOf<GroupMember>()

    private fun show(state: FriendsUiState, now: ZonedDateTime = FriendsFixtures.now) {
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                FriendsContent(
                    uiState = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    actions = FriendsActions(
                        onRefresh = { refreshed += 1 },
                        onEnable = { enabled += it },
                        onCreateGroup = { created += it },
                        onJoinGroup = { joined += it },
                        onLeaveGroup = { left += it },
                        onRotateGroupCode = { rotated += it },
                        onToggleGroupNotify = { id, on -> notified += id to on },
                        onDisable = { disabled += 1 },
                        onShareGroupCode = { shared += 1 },
                        onCopyGroupCode = { copied += 1 },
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
        composeRule.onNodeWithText("Aktifkan Tracking Grup").assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextInput("a".repeat(30))
        composeRule.onNode(hasSetTextAction()).assertTextContains("a".repeat(24))
        composeRule.onNode(hasSetTextAction()).assert(!hasText("a".repeat(25), substring = true))

        composeRule.onNodeWithText("Aktifkan Tracking Grup").assertIsEnabled().performClick()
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
        composeRule.onNodeWithContentDescription("Perbarui").assertExists().performClick()
        assertEquals(1, refreshed)
    }

    @Test
    fun pullToRefreshInvokesOnRefreshWhenFeatureIsOn() {
        show(FriendsFixtures.withFriends)
        composeRule.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(1, refreshed)
    }

    @Test
    fun shareAndCopyGroupCodeAreWired() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Bagikan").performClick()
        composeRule.onNodeWithText("Salin").performClick()
        assertEquals(1, shared)
        assertEquals(1, copied)
    }

    @Test
    fun joinAndCreateGroupActionsWork() {
        show(FriendsFixtures.enabledNoFriends)
        composeRule.onNodeWithText("Gabung grup").assertIsNotEnabled()
        composeRule.onNodeWithText("Buat grup").assertIsNotEnabled()

        val textFields = composeRule.onAllNodes(hasSetTextAction())
        textFields[0].performTextInput("GR-ABCD-EFGHIJKLMNOP")
        composeRule.onNodeWithText("Gabung grup").assertIsEnabled().performClick()
        assertEquals(listOf("GR-ABCD-EFGHIJKL"), joined)

        textFields[1].performTextInput("Tim Magang Beta")
        composeRule.onNodeWithText("Buat grup").assertIsEnabled().performClick()
        assertEquals(listOf("Tim Magang Beta"), created)
    }

    @Test
    fun toggleGroupNotificationsWiresCallback() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Pengingat grup per jam (mulai 19:30)").performClick()
        assertEquals(listOf("T7MN4P9K" to false), notified)
    }

    @Test
    fun rotateCodeAsksFirstBeforeCallingRepository() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Ganti kode").performClick()
        composeRule.onNodeWithText("Ganti kode grup Tim Magang Data?").assertExists()
        assertTrue(rotated.isEmpty())

        composeRule.onNodeWithText("Batal").performClick()
        assertTrue(rotated.isEmpty())

        composeRule.onNodeWithText("Ganti kode").performClick()
        composeRule.onAllNodesWithText("Ganti kode")[1].performClick()
        assertEquals(listOf("T7MN4P9K"), rotated)
    }

    @Test
    fun leaveGroupAsksFirst() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Tutup & hapus grup").performClick()
        composeRule.onNodeWithText("Keluar dari Tim Magang Data?").assertExists()
        assertTrue(left.isEmpty())

        composeRule.onNodeWithText("Batal").performClick()
        assertTrue(left.isEmpty())

        composeRule.onNodeWithText("Tutup & hapus grup").performClick()
        composeRule.onNodeWithText("Keluar").performClick()
        assertEquals(listOf("T7MN4P9K"), left)
    }

    @Test
    fun disablingAsksFirstAndOnlyThenDisables() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Nonaktifkan & hapus data saya").performClick()
        composeRule.onNodeWithText("Nonaktifkan Tracking Grup?").assertExists()
        assertEquals(0, disabled)

        composeRule.onNodeWithText("Batal").performClick()
        assertEquals(0, disabled)

        composeRule.onNodeWithText("Nonaktifkan & hapus data saya").performClick()
        composeRule.onNodeWithText("Nonaktifkan").performClick()
        assertEquals(1, disabled)
    }

    @Test
    fun onlyAnUnfilledPeerIsNudgedAndNeverSelf() {
        show(FriendsFixtures.withFriends)
        composeRule.onNodeWithText("Colek WA").performClick()
        assertEquals(listOf(FriendsFixtures.waitingFriend), nudged)
    }

    @Test
    fun noNudgeBeforeHalfPastFive() {
        show(FriendsFixtures.withFriends, now = FriendsFixtures.now.withHour(10))
        composeRule.onNodeWithText("Colek WA").assertDoesNotExist()
    }

    @Test
    fun noNudgeOnAHoliday() {
        show(FriendsFixtures.withFriends.copy(isWorkDay = false))
        composeRule.onNodeWithText("Colek WA").assertDoesNotExist()
    }
}
