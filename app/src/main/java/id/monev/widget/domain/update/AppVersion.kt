package id.monev.widget.domain.update

/** Compares dotted version names: "1.0.3", a release tag such as "v1.1.0", or a build named "1.0.3-dbg". */
object AppVersion {
    /** The numbers of the leading dotted part, or null when the name does not start with one. */
    fun parse(raw: String): List<Int>? {
        val lead = raw.trim().removePrefix("v").removePrefix("V").takeWhile { it.isDigit() || it == '.' }
        if (lead.isEmpty() || lead.startsWith('.')) return null
        val parts = lead.trimEnd('.').split('.')
        if (parts.any { it.isEmpty() || it.length > MAX_PART_DIGITS }) return null
        return parts.map { it.toInt() }
    }

    /** True only when both names are readable and [candidate] is strictly newer; anything unreadable is never an update. */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private const val MAX_PART_DIGITS = 6
}
