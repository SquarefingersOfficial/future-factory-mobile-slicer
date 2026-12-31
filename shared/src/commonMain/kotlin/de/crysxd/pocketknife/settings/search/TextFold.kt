package de.crysxd.pocketknife.settings.search

/**
 * Case and diacritics folding for search, common Kotlin (no java.text / NSString). **Length preserving**: every char
 * maps to exactly one char, so indexes found in the folded text are valid in the original (match highlighting).
 * Covers Latin-1 Supplement and Latin Extended-A; everything else is only lower cased.
 */
internal object TextFold {
    private const val TABLE_SIZE = 0x180

    private val groups = listOf(
        'a' to "ÀÁÂÃÄÅÆàáâãäåæĀāĂăĄą",
        'c' to "ÇçĆćĈĉĊċČč",
        'd' to "ÐðĎďĐđ",
        'e' to "ÈÉÊËèéêëĒēĔĕĖėĘęĚě",
        'g' to "ĜĝĞğĠġĢģ",
        'h' to "ĤĥĦħ",
        'i' to "ÌÍÎÏìíîïĨĩĪīĬĭĮįİıĲĳ",
        'j' to "Ĵĵ",
        'k' to "Ķķĸ",
        'l' to "ĹĺĻļĽľĿŀŁł",
        'n' to "ÑñŃńŅņŇňŉŊŋ",
        'o' to "ÒÓÔÕÖØòóôõöøŌōŎŏŐőŒœ",
        'r' to "ŔŕŖŗŘř",
        's' to "ßŚśŜŝŞşŠšſ",
        't' to "ŢţŤťŦŧ",
        'u' to "ÙÚÛÜùúûüŨũŪūŬŭŮůŰűŲų",
        'w' to "Ŵŵ",
        'y' to "ÝýÿŶŷŸ",
        'z' to "ŹźŻżŽž",
    )

    private val table: CharArray = CharArray(TABLE_SIZE) { it.toChar().lowercaseChar() }.also { t ->
        for ((base, chars) in groups) for (c in chars) t[c.code] = base
    }

    fun foldChar(c: Char): Char = if (c.code < TABLE_SIZE) table[c.code] else c.lowercaseChar()

    fun fold(text: String): String {
        val out = CharArray(text.length)
        for (i in text.indices) out[i] = foldChar(text[i])
        return out.concatToString()
    }
}
