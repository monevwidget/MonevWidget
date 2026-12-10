package id.monev.widget.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Widget text must stay readable on every state's surface, day and night, including on the metrics strip. */
class WidgetPaletteTest {
    private fun ratio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    @Test
    fun contentIsReadableOnEveryStateSurface() {
        WidgetMascotState.entries.forEach { state ->
            val p = widgetPaletteFor(state)
            assertTrue("$state day", ratio(p.content, p.container) >= 4.5)
            assertTrue("$state night", ratio(p.contentNight, p.containerNight) >= 4.5)
            assertTrue("$state day on strip", ratio(p.content, p.chipOverContainer(night = false)) >= 4.5)
            assertTrue("$state night on strip", ratio(p.contentNight, p.chipOverContainer(night = true)) >= 4.5)
        }
    }
}
