package id.monev.widget.ui.components

import id.monev.widget.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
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

private const val SHOT_PREFIX = "id.monev.widget.ui.components.LayeredCatsScreenshotTest."

/**
 * Frozen poses of the six cats that got layers after Chlowie (whose own sheets are in [LayeredMascotScreenshotTest]): one row
 * per cat at rest and at the extremes its joints were checked for (head 15, tail 25, arm 20 degrees to each side), on the
 * light alert-hero colour, so a gap or a seam at a joint shows. One more sheet has every face of every cat.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h340dp-xhdpi")
class LayeredCatsShotDump {
    @get:Rule
    val composeRule = createComposeRule()
    @get:Rule val testName = TestName()

    @Test fun mociExtremes() = extremes("moci")

    @Test fun mbulExtremes() = extremes("mbul")

    @Test fun cimolExtremes() = extremes("cimol")

    @Test fun supriExtremes() = extremes("supri")

    @Test fun bejoExtremes() = extremes("bejo")

    @Test fun blekiExtremes() = extremes("bleki")

    @Test
    @Config(sdk = [35], qualifiers = "w700dp-h800dp-xhdpi")
    fun facesOfAllCats() {
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                Column(Modifier.background(Color(0xFFD8F1E2)).padding(8.dp)) {
                    for (id in listOf("moci", "mbul", "cimol", "supri", "bejo", "bleki")) {
                        val spec = LayeredMascots.forTheme(id)!!
                        Row {
                            for (state in WidgetMascotState.entries) {
                                Cat(spec, spec.faces.getValue(state), 0f, 0f, 0f, 118.dp, desaturate = state == WidgetMascotState.EXPIRED_GRAY)
                            }
                        }
                    }
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    private fun extremes(themeId: String) {
        val spec = LayeredMascots.forTheme(themeId)!!
        // tail, head, arm
        val poses = buildList {
            add(Triple(0f, 0f, 0f))
            add(Triple(0f, 15f, 0f))
            add(Triple(0f, -15f, 0f))
            add(Triple(25f, 0f, 0f))
            add(Triple(-25f, 0f, 0f))
            if (spec.arm != null) {
                add(Triple(0f, 0f, 20f))
                add(Triple(0f, 0f, -20f))
            }
        }
        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                Row(Modifier.background(Color(0xFFFFDAD9)).padding(8.dp)) {
                    for ((tail, head, arm) in poses) {
                        Cat(spec, spec.faces.getValue(WidgetMascotState.ALERT_RED), tail, if (spec.head != null) head else 0f, arm, 118.dp)
                    }
                }
            }
        }
        composeRule.onRoot().shot(SHOT_PREFIX + testName.methodName)
    }

    @Composable
    private fun Cat(spec: LayeredMascotSpec, face: Int, tail: Float, head: Float, arm: Float, size: Dp, desaturate: Boolean = false) {
        LayeredMascotCanvas(
            spec = spec,
            face = face,
            tailDegrees = { tail },
            headDegrees = { head },
            armDegrees = { arm },
            hopDp = { 0f },
            desaturate = desaturate,
            size = size,
        )
    }
}
