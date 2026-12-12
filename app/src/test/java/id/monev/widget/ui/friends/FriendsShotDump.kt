package id.monev.widget.ui.friends

import id.monev.widget.ui.shot

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.friends.FriendsScreenshotTest."

/** The redesigned Tracking Teman screen in its main states, both themes and a large font. Animations are off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h900dp-xxhdpi")
class FriendsShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h720dp-xxhdpi")
    fun notEnabledLight() = capture(FriendsFixtures.notEnabled, darkTheme = false)

    /** "Pelajari" opened: exactly which status is sent, and that both people must agree. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h900dp-xxhdpi")
    fun notEnabledExpandedLight() {
        composeRule.setContent { MonevTheme(darkTheme = false) { Content(FriendsFixtures.notEnabled) } }
        composeRule.onNodeWithText("Pelajari").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h900dp-xxhdpi")
    fun enabledNoFriendsLight() = capture(FriendsFixtures.enabledNoFriends, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1200dp-xxhdpi")
    fun withFriendsLight() = capture(FriendsFixtures.withFriends, darkTheme = false)

    /** A failed request keeps the list on screen and says so in the snackbar, like the real screen does. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1250dp-xxhdpi")
    fun serverErrorLight() {
        val message = FriendsViewModel.friendlyMessage(BuddyApiException(503, "temporarily_unavailable", "busy"))
        val host = SnackbarHostState()
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                LaunchedEffect(Unit) { host.showSnackbar(message, duration = SnackbarDuration.Indefinite) }
                Content(FriendsFixtures.withFriends, host)
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1200dp-xxhdpi")
    fun withFriendsDark() = capture(FriendsFixtures.withFriends, darkTheme = true)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h720dp-xxhdpi")
    fun notEnabledDark() = capture(FriendsFixtures.notEnabled, darkTheme = true)

    /** Large system font: names, chips and buttons must wrap and stay readable, never clip or overlap. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1500dp-xxhdpi", fontScale = 1.5f)
    fun withFriendsLargeFont() = capture(FriendsFixtures.withFriends, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1300dp-xxhdpi", fontScale = 1.5f)
    fun notEnabledExpandedLargeFont() {
        composeRule.setContent { MonevTheme(darkTheme = false) { Content(FriendsFixtures.notEnabled) } }
        composeRule.onNodeWithText("Pelajari").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun capture(state: FriendsUiState, darkTheme: Boolean) {
        composeRule.setContent { MonevTheme(darkTheme = darkTheme) { Content(state) } }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Content(state: FriendsUiState, host: SnackbarHostState = remember { SnackbarHostState() }) {
        FriendsContent(
            uiState = state,
            snackbarHostState = host,
            actions = FriendsActions(),
            now = FriendsFixtures.now,
            animate = false,
        )
    }
}
