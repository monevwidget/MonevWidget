package id.monev.widget.ui.components

import id.monev.widget.ui.shot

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

private const val SHOT_PREFIX = "id.monev.widget.ui.components.ComponentScreenshotTest."

/** One image per theme of every shared component. Animations are off so the picture is deterministic. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h900dp-xxhdpi")
class ComponentShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun galleryLight() = capture(darkTheme = false)

    @Test
    fun galleryDark() = capture(darkTheme = true)

    private fun capture(darkTheme: Boolean) {
        composeRule.setContent { MonevTheme(darkTheme = darkTheme) { ComponentGallery(animate = false) } }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }
}
