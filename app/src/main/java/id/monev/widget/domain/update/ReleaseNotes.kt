package id.monev.widget.domain.update

/** Turns GitHub's generated release notes (markdown with links and author names) into a few plain lines. */
object ReleaseNotes {
    private val authorAndLink = Regex("""\s+by\s+@\S+\s+in\s+https?://\S+""")
    private val link = Regex("""https?://\S+""")

    fun preview(raw: String, maxLines: Int = 5, maxChars: Int = 320): String {
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("**Full Changelog**", ignoreCase = true) }
            .map { line ->
                line.trimStart('#', '*', '-', ' ')
                    .replace(authorAndLink, "")
                    .replace(link, "")
                    .replace("**", "")
                    .trim()
            }
            .filter { it.isNotEmpty() && !it.equals("What's Changed", ignoreCase = true) }
            .take(maxLines)
            .toList()
        val text = lines.joinToString("\n")
        return if (text.length <= maxChars) text else text.take(maxChars - 1).trimEnd() + "…"
    }
}
