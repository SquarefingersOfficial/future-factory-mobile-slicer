package de.crysxd.pocketknife.core

/**
 * Catalog search (printer and filament add flows): the query is split on whitespace and every word must occur, case-insensitively,
 * somewhere in the searchable text. A blank query matches everything. [haystackLower] must already be lower case.
 * Filtering a list: build [SearchWords] once and call [SearchWords.matches] per row (this splits the query on every call).
 */
fun matchesAllWords(haystackLower: String, query: String): Boolean = SearchWords(query).matches(haystackLower)

/** The words of a search query, lower case, split once (no regex: a list of a few hundred rows is filtered on every keystroke). */
class SearchWords(query: String) {
    private val words: List<String> = query.lowercase().split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }

    /** [haystackLower] must already be lower case. */
    fun matches(haystackLower: String): Boolean = words.all { it in haystackLower }
}
