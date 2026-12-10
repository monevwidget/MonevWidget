package id.monev.widget.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {

    @Test
    fun `strips headings, author names and links from generated notes`() {
        val raw = """
            ## What's Changed
            * feat(update): cek pembaruan by @someone in https://github.com/monevwidget/MonevWidget/pull/12
            * fix(widget): ekor kucing by @other in https://github.com/monevwidget/MonevWidget/pull/13


            **Full Changelog**: https://github.com/monevwidget/MonevWidget/compare/v1.0.3...v1.1.0
        """.trimIndent()
        assertEquals("feat(update): cek pembaruan\nfix(widget): ekor kucing", ReleaseNotes.preview(raw))
    }

    @Test
    fun `handwritten notes pass through`() {
        assertEquals("Kucing baru dan cek pembaruan.", ReleaseNotes.preview("Kucing baru dan cek pembaruan."))
    }

    @Test
    fun `empty notes give an empty preview`() {
        assertEquals("", ReleaseNotes.preview(""))
        assertEquals("", ReleaseNotes.preview("**Full Changelog**: https://github.com/a/b/compare/v1...v2"))
    }

    @Test
    fun `long notes are cut to a few lines and a limit`() {
        val many = (1..20).joinToString("\n") { "* baris $it" }
        assertEquals(5, ReleaseNotes.preview(many).lines().size)
        val long = "x".repeat(1000)
        val cut = ReleaseNotes.preview(long, maxChars = 100)
        assertEquals(100, cut.length)
        assertTrue(cut.endsWith("…"))
    }
}
