package id.monev.widget.ui.components

import id.monev.widget.widget.WidgetMascotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredMascotTest {
    private val layeredCats = listOf("chlowie", "moci", "mbul", "cimol", "supri", "bejo", "bleki")
    private val stillThemes = listOf("default_cat", "pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob")

    @Test
    fun `every cat of the new set has layers and the older themes keep their still poses`() {
        for (id in layeredCats) assertNotNull("$id has layers", LayeredMascots.forTheme(id))
        for (id in stillThemes) assertNull("$id has no layers", LayeredMascots.forTheme(id))
    }

    @Test
    fun `each spec has distinct images, a face for every state and pivots inside the square`() {
        for (id in layeredCats) {
            val spec = LayeredMascots.forTheme(id)!!
            val images = listOfNotNull(spec.tail, spec.body, spec.head, spec.arm) + spec.faces.values + spec.blinkFace
            assertTrue("$id: a layer resource is missing", images.all { it != 0 })
            assertEquals("$id: a face is shared by several states", spec.faces.values.toSet().size, spec.faces.size)
            assertEquals(id, WidgetMascotState.entries.toSet(), spec.faces.keys)
            val pivots = listOfNotNull(spec.tailPivot, spec.head?.let { spec.headPivot }, spec.arm?.let { spec.armPivot })
            for (pivot in pivots) assertTrue("$id: pivot $pivot", pivot.x in 0f..1f && pivot.y in 0f..1f)
        }
    }

    @Test
    fun `every state moves each cat within what its joints were tested for`() {
        for (id in layeredCats) {
            val spec = LayeredMascots.forTheme(id)!!
            for (state in WidgetMascotState.entries) {
                val m = layeredMotionFor(state)
                // The layers were checked at 25 degrees for the tail and 15 for the head (20 for an arm); a tap adds a kick on top.
                assertTrue("$id $state tail swing", m.tailDegrees * spec.tailScale <= 25f)
                assertTrue("$id $state tail kick", (m.tailDegrees + KICK_TAIL_DEGREES) * spec.tailScale <= 50f)
                if (spec.head != null) {
                    assertTrue("$id $state head swing", (m.headDegrees + KICK_HEAD_DEGREES) * spec.headScale <= 15f)
                }
                if (spec.arm != null) {
                    assertTrue("$id $state arm swing", (m.armDegrees + KICK_ARM_DEGREES) * spec.armScale <= 20f)
                }
                assertTrue(m.tailMillis > 0 && m.headMillis > 0 && m.hopMillis > 0 && m.armMillis > 0 && m.breathMillis > 0)
            }
        }
        assertTrue("a sleeping cat does not blink", !layeredMotionFor(WidgetMascotState.CHILL_HOLIDAY).blinks)
    }

    @Test
    fun `only Bejo has an arm and only Moci has no head`() {
        assertEquals(listOf("bejo"), layeredCats.filter { LayeredMascots.forTheme(it)!!.arm != null })
        val headless = layeredCats.filter { LayeredMascots.forTheme(it)!!.head == null }
        assertEquals(listOf("moci"), headless)
        // A head-less cat has to breathe, otherwise nothing but its tail would move.
        assertTrue(LayeredMascots.forTheme("moci")!!.breath > 0f)
    }
}
