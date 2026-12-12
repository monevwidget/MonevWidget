package id.monev.widget.ui.autosubmit

import id.monev.widget.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.autosubmit.AutoSubmitScreenshotTest."

/** The redesigned Auto-Input screen in its main states. Animations are off; spinners are never captured. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi")
class AutoSubmitShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun fixturesAreWhatTheirNamesSay() {
        assertTrue(AutoSubmitFixtures.validDraft.draftIsValid)
        assertTrue(AutoSubmitFixtures.validDraft.canSendNow)
        assertTrue(!AutoSubmitFixtures.enabledEmptyDraft.draftIsValid)
        assertTrue(!AutoSubmitFixtures.partialDraft.draftIsValid)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1700dp-xxhdpi")
    fun disabledLight() = capture(AutoSubmitFixtures.disabled, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1800dp-xxhdpi")
    fun enabledEmptyDraftLight() = capture(AutoSubmitFixtures.enabledEmptyDraft, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1900dp-xxhdpi")
    fun partialDraftLight() = capture(AutoSubmitFixtures.partialDraft, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1900dp-xxhdpi")
    fun validDraftLight() = capture(AutoSubmitFixtures.validDraft, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2700dp-xxhdpi")
    fun dryRunResultLight() = capture(AutoSubmitFixtures.dryRunPassed, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi")
    fun sendFailedLight() = capture(AutoSubmitFixtures.sendFailed, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi")
    fun sendSubmittedLight() = capture(AutoSubmitFixtures.sendSubmitted, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi")
    fun dryRunSkippedLight() = capture(AutoSubmitFixtures.dryRunSkipped, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1900dp-xxhdpi")
    fun exactAlarmMissingLight() = capture(AutoSubmitFixtures.noExactAlarm, darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xxhdpi")
    fun sendFailedDark() = capture(AutoSubmitFixtures.sendFailed, darkTheme = true)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1800dp-xxhdpi")
    fun enabledEmptyDraftDark() = capture(AutoSubmitFixtures.enabledEmptyDraft, darkTheme = true)

    /** Large system font: fields, counters, chips and both action cards must wrap and stay readable. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h3400dp-xxhdpi", fontScale = 1.5f)
    fun sendFailedLargeFont() = capture(AutoSubmitFixtures.sendFailed, darkTheme = false)

    /** The "Pelajari" expander opened on the summary card. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1900dp-xxhdpi")
    fun summaryExpandedLight() {
        composeRule.setContent { MonevTheme(darkTheme = false) { Content(AutoSubmitFixtures.disabled) } }
        composeRule.onNodeWithText("Pelajari").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    /** Dialogs are separate windows, so their bodies are captured on a dialog-sized surface. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h720dp-xxhdpi")
    fun sendConfirmBodyLight() = captureDialogBody(darkTheme = false) {
        SendConfirmBody(
            today = AutoSubmitFixtures.TODAY,
            activityLog = AutoSubmitFixtures.ACTIVITY,
            lessonLearned = AutoSubmitFixtures.LESSON,
            obstacles = AutoSubmitFixtures.OBSTACLES,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h680dp-xxhdpi")
    fun enableNoticeBodyLight() = captureDialogBody(darkTheme = false) { EnableNoticeBody() }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1700dp-xxhdpi", fontScale = 1.5f)
    fun enableNoticeBodyLargeFont() = captureDialogBody(darkTheme = false) { EnableNoticeBody() }

    private fun capture(state: AutoSubmitUiState, darkTheme: Boolean) {
        composeRule.setContent { MonevTheme(darkTheme = darkTheme) { Content(state) } }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun captureDialogBody(darkTheme: Boolean, body: @Composable () -> Unit) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(MonevSpacing.Xl),
                ) {
                    Text(text = "Dialog", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    body()
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Content(state: AutoSubmitUiState) {
        AutoSubmitContent(
            state = state,
            snackbarHostState = remember { SnackbarHostState() },
            actions = AutoSubmitActions(),
            animate = false,
        )
    }
}
