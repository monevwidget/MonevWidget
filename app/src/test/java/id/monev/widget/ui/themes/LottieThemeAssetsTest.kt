package id.monev.widget.ui.themes

import id.monev.widget.domain.repository.ThemeCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LottieThemeAssetsTest {

    @Test
    fun `all theme catalog lottie assets exist under 15KB and parse as valid Lottie JSON`() {
        val assetsRoot = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.isDirectory }
        assertNotNull("Could not locate src/main/assets directory", assetsRoot)

        ThemeCatalog.allThemes.forEach { pack ->
            val assetRelPath = pack.lottieAssetName
            if (pack.id in BITMAP_ONLY_THEMES) {
                assertNull("Bitmap-only theme ${pack.id} must not point at a Lottie file", assetRelPath)
                return@forEach
            }
            assertNotNull("Theme ${pack.id} missing lottieAssetName", assetRelPath)

            val file = File(assetsRoot, assetRelPath!!)
            assertTrue("Missing asset ${file.path}", file.isFile)
            assertTrue(
                "Asset ${file.name} exceeds 15KB (${file.length()} bytes)",
                file.length() in 100L until 15_360L,
            )

            val jsonObj = Json.parseToJsonElement(file.readText()).jsonObject
            assertEquals("5.7.4", jsonObj["v"]?.jsonPrimitive?.content)
            assertEquals(pack.id, jsonObj["nm"]?.jsonPrimitive?.content)
            assertTrue((jsonObj["layers"]?.jsonArray?.size ?: 0) >= 1)
            assertFalse(jsonObj["w"] == null || jsonObj["h"] == null)
        }
    }

    private companion object {
        /** Themes made of bitmap poses (tools/mascot-pipeline) instead of a Lottie animation. */
        val BITMAP_ONLY_THEMES = setOf("moci", "chlowie", "mbul", "cimol", "supri", "bejo", "bleki")
    }
}
