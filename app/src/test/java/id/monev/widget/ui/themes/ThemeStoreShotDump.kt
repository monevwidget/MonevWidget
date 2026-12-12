package id.monev.widget.ui.themes

import id.monev.widget.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.ui.theme.MonevTheme
import id.monev.widget.widget.WidgetMascotState
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.themes.ThemeStoreScreenshotTest."

/** The theme store before and after the unlock, its preview dialog content and the no-key banner. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1000dp-xxhdpi")
class ThemeStoreShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun lockedLight() = captureStore(ThemeStoreFixtures.locked, darkTheme = false)

    @Test
    fun lockedDark() = captureStore(ThemeStoreFixtures.locked, darkTheme = true)

    /** Large system font: tiles, the price line and the button must wrap, never clip. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1700dp-xxhdpi", fontScale = 1.5f)
    fun lockedLargeFont() = captureStore(ThemeStoreFixtures.locked, darkTheme = false)

    @Test
    fun lockedLearnMoreLight() {
        composeRule.setContent { MonevTheme(darkTheme = false) { Store(ThemeStoreFixtures.locked) } }
        composeRule.onNodeWithText("Pelajari").performClick()
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2600dp-xxhdpi")
    fun unlockedLight() = captureStore(ThemeStoreFixtures.unlocked, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h700dp-xxhdpi")
    fun lockedRowLight() = captureStore(ThemeStoreFixtures.lockedRowInList, darkTheme = false)

    /** A bound license: the thank-you card carries the code that moves it, next to the copy button. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1500dp-xxhdpi")
    fun unlockedBoundLight() = captureStore(ThemeStoreFixtures.unlockedBound, darkTheme = false)

    /** The license ran out: one card says how to renew, and the bundle stays away because it was paid for. */
    @Test
    fun lapsedExpiredLight() = captureStore(ThemeStoreFixtures.lapsedExpired, darkTheme = false)

    /** Large system font: the message and the renew button must wrap inside the card. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1400dp-xxhdpi", fontScale = 1.5f)
    fun lapsedExpiredLargeFont() = captureStore(ThemeStoreFixtures.lapsedExpired, darkTheme = false)

    @Test
    fun lapsedOtherDeviceLight() = captureStore(ThemeStoreFixtures.lapsedOtherDevice, darkTheme = false)

    /** A refused move: the server's reason sits under the button, in the warning tone. */
    @Test
    fun lapsedOtherDeviceRefusedLight() = captureStore(ThemeStoreFixtures.lapsedOtherDeviceRefused, darkTheme = false)

    /** The only lapse that offers the bundle again, below the warning card. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi")
    fun lapsedRevokedLight() = captureStore(ThemeStoreFixtures.lapsedRevoked, darkTheme = false)

    @Test
    fun noKeyLight() = captureStore(ThemeStoreFixtures.noKey, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
    fun previewLight() = capturePreview(WidgetMascotState.HAPPY_GREEN, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
    fun previewDark() = capturePreview(WidgetMascotState.ALERT_RED, darkTheme = true)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1000dp-xxhdpi", fontScale = 1.5f)
    fun previewLargeFont() = capturePreview(WidgetMascotState.FIX_REVISION, darkTheme = false)

    private fun captureStore(state: ThemeStoreUiState, darkTheme: Boolean) {
        composeRule.setContent { MonevTheme(darkTheme = darkTheme) { Store(state) } }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun capturePreview(pose: WidgetMascotState, darkTheme: Boolean) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                // The dialog window is not captured, so its content sits on the dimmed page it would float over.
                val scrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)
                    .compositeOver(MaterialTheme.colorScheme.background)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scrim)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ThemePreviewContent(
                        pack = ThemeStoreFixtures.previewPack,
                        onOpenDonation = {},
                        onDismiss = {},
                        animate = false,
                        initialPose = pose,
                    )
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Store(state: ThemeStoreUiState) {
        ThemeStoreContent(
            uiState = state,
            snackbarHostState = remember { SnackbarHostState() },
            onNavigateBack = {},
            onPreviewTheme = {},
            onOpenDonation = {},
            onSelectTheme = {},
            // The release build ships Tracking Teman, so the goldens show what users get, not the bare local default.
            buddyEnabled = true,
        )
    }
}
