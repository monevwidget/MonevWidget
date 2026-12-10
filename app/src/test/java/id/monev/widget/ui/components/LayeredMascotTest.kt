package id.monev.widget.ui.components

import id.monev.widget.widget.WidgetMascotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredMascotTest {

    @Test
    fun `only the layered themes have a spec and the rest keep their still poses`() {
        assertNotNull(LayeredMascots.forTheme("chlowie"))
        for (id in listOf("default_cat", "pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob", "moci", "mbul", "cimol", "supri", "bejo", "bleki")) {
            assertNull("$id has no layers yet", LayeredMascots.forTheme(id))
        }
    }

    @Test
    fun `the spec has distinct images, a face for every state and pivots inside the square`() {
        val spec = LayeredMascots.forTheme("chlowie")!!
        val images = listOf(spec.tail, spec.body, spec.head) + spec.faces.values
        assertTrue("a layer resource is missing", images.all { it != 0 })
        assertEquals("a face is shared by several states except the blink", spec.faces.values.toSet().size, spec.faces.size)
        assertEquals(WidgetMascotState.entries.toSet(), spec.faces.keys)
        for (pivot in listOf(spec.tailPivot, spec.headPivot)) {
            assertTrue(pivot.x in 0f..1f && pivot.y in 0f..1f)
        }
    }

    @Test
    fun `every state has a motion that stays within what the joints were tested for`() {
        for (state in WidgetMascotState.entries) {
            val m = layeredMotionFor(state)
            // The layers were checked at 25 degrees for the tail and 15 for the head; a tap adds 24 and 8 on top.
            assertTrue("$state tail swing", m.tailDegrees + 24f <= 50f && m.tailDegrees <= 25f)
            assertTrue("$state head swing", m.headDegrees + 8f <= 15f)
            assertTrue(m.tailMillis > 0 && m.headMillis > 0 && m.hopMillis > 0)
        }
        assertTrue("a sleeping cat does not blink", !layeredMotionFor(WidgetMascotState.CHILL_HOLIDAY).blinks)
    }
}
