package id.monev.widget.ui.setup

import id.monev.widget.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.domain.usecase.ReadinessReport
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.theme.MonevTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

private const val SHOT_PREFIX = "id.monev.widget.ui.setup.SetupScreenshotTest."

/** The reminder checklist at three stages of setup, plus the missed-alarm card, in both themes. Animations are off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1550dp-xxhdpi")
class SetupShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    private lateinit var previousZone: TimeZone

    /** The missed-alarm time is shown in the phone's zone; pin it so the pictures do not depend on the machine. */
    @Before
    fun pinTimeZone() {
        previousZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jakarta"))
    }

    @After
    fun restoreTimeZone() {
        TimeZone.setDefault(previousZone)
    }

    @Test
    fun zeroOfFourLight() = captureSetup(SetupFixtures.zeroOfFour, darkTheme = false)

    @Test
    fun twoOfFourLight() = captureSetup(SetupFixtures.twoOfFourWithMissedAlarm, darkTheme = false)

    @Test
    fun fourOfFourLight() = captureSetup(SetupFixtures.fourOfFour, darkTheme = false)

    @Test
    fun twoOfFourDark() = captureSetup(SetupFixtures.twoOfFourWithMissedAlarm, darkTheme = true)

    /** Large system font: every line wraps, nothing clips, and the action buttons stay inside their cards. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2450dp-xxhdpi", fontScale = 1.5f)
    fun zeroOfFourLargeFont() = captureSetup(SetupFixtures.zeroOfFourWithMissedAlarm, darkTheme = false)

    /** Both "Pelajari"-style toggles opened, to see the Hiber note and the vendor instruction. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1700dp-xxhdpi")
    fun twoOfFourExpandedLight() {
        setSetupContent(SetupFixtures.twoOfFour, darkTheme = false)
        composeRule.onNodeWithText("Pelajari").performClick()
        composeRule.onNodeWithText("Cara mengaturnya").performClick()
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h280dp-xxhdpi")
    fun missedAlarmCardLight() = captureCard(darkTheme = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h280dp-xxhdpi")
    fun missedAlarmCardDark() = captureCard(darkTheme = true)

    private fun captureSetup(report: ReadinessReport, darkTheme: Boolean) {
        setSetupContent(report, darkTheme)
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun setSetupContent(report: ReadinessReport, darkTheme: Boolean) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                SetupContent(
                    report = report,
                    onStepAction = {},
                    onConfirmAutostart = {},
                    onFinish = {},
                    animate = false,
                )
            }
        }
    }

    private fun captureCard(darkTheme: Boolean) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(MonevSpacing.Lg),
                ) {
                    AlarmMissedContent(whenText = SetupFixtures.MISSED_AT_TEXT, onOpen = {})
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }
}
