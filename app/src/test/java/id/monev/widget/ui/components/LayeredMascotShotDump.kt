package id.monev.widget.ui.components

import id.monev.widget.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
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

private const val SHOT_PREFIX = "id.monev.widget.ui.components.LayeredMascotScreenshotTest."

/**
 * Frozen poses of the layered cat at the angles the joints were checked for: at rest, head 15 and tail 25 degrees to each
 * side, and each face. The rows sit on the light and dark alert-hero colours so a gap or a seam shows against both.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h340dp-xxhdpi")
class LayeredMascotShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun extremesLight() = capture(darkTheme = false, surface = Color(0xFFFFDAD9))

    @Test
    fun extremesDark() = capture(darkTheme = true, surface = Color(0xFF4A1219))

    @Test
    fun facesLight() {
        val spec = LayeredMascots.forTheme("chlowie")!!
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                Row(Modifier.background(Color(0xFFD8F1E2)).padding(8.dp)) {
                    for (state in WidgetMascotState.entries) {
                        LayeredMascotCanvas(
                            spec = spec,
                            face = spec.faces.getValue(state),
                            tailDegrees = { 0f },
                            headDegrees = { 0f },
                            hopDp = { 0f },
                            desaturate = state == WidgetMascotState.EXPIRED_GRAY,
                            size = 168.dp,
                        )
                    }
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun capture(darkTheme: Boolean, surface: Color) {
        val spec = LayeredMascots.forTheme("chlowie")!!
        val poses = listOf(0f to 0f, 0f to 15f, 0f to -15f, 25f to 0f, -25f to 0f)
        composeRule.setContent {
            MonevTheme(darkTheme = darkTheme) { Poses(spec, poses, surface) }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Poses(spec: LayeredMascotSpec, poses: List<Pair<Float, Float>>, surface: Color) {
        Row(Modifier.background(surface).padding(8.dp)) {
            for ((tail, head) in poses) {
                LayeredMascotCanvas(
                    spec = spec,
                    face = spec.faces.getValue(WidgetMascotState.ALERT_RED),
                    tailDegrees = { tail },
                    headDegrees = { head },
                    hopDp = { 0f },
                    desaturate = false,
                    size = 168.dp,
                )
            }
        }
    }
}
