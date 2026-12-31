package de.crysxd.pocketknife.settings.gcode

/**
 * Plain string helpers for the G-code editor (AC15 to AC17). All O(n) at worst, no regex, no line lists: a 10k line
 * text (about 300 KB) is counted in microseconds. Cursor positions are UTF-16 offsets (what NSString and Android
 * `EditText` use).
 */
internal object GcodeText {
    /** "" = 0 lines, otherwise newlines + 1 (a trailing newline starts an empty last line, as editors show it). */
    fun lineCount(text: String): Int {
        if (text.isEmpty()) return 0
        var n = 1
        for (c in text) if (c == '\n') n++
        return n
    }

    /** First [max] lines, scanning only as far as needed. */
    fun preview(text: String, max: Int): List<String> {
        if (text.isEmpty() || max <= 0) return emptyList()
        val out = ArrayList<String>(max)
        var start = 0
        while (out.size < max) {
            val end = text.indexOf('\n', start)
            if (end < 0) {
                out += text.substring(start)
                break
            }
            out += text.substring(start, end)
            start = end + 1
        }
        return out
    }

    class Inserted(val text: String, val cursor: Int)

    /** Inserts [insert] at [cursor] (clamped into the text); the new cursor sits after the inserted text. */
    fun insert(text: String, insert: String, cursor: Int): Inserted {
        val at = cursor.coerceIn(0, text.length)
        return Inserted(text = text.substring(0, at) + insert + text.substring(at), cursor = at + insert.length)
    }
}
