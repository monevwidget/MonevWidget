package id.monev.widget.ui.welcome

import id.monev.widget.ui.shot

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.ui.theme.MonevTheme
import org.junit.Rule
import org.junit.rules.TestName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT_PREFIX = "id.monev.widget.ui.welcome.WelcomeScreenshotTest."

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xxhdpi")
class WelcomeShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun welcomeLight() = capture(darkTheme = false)

    @Test
    fun welcomeDark() = capture(darkTheme = true)

    /** Large font: the points scroll and the start button stays reachable. */
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 1.5f)
    fun welcomeLargeFont() = capture(darkTheme = false)

    private fun capture(darkTheme: Boolean) {
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.background) { WelcomeScreen(onStart = {}, animate = false) }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }
}
