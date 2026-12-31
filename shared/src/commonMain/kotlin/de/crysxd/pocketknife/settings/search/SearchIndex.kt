package de.crysxd.pocketknife.settings.search

import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Field

/** Where the best match of a result sits; lower ranks first (AC18). */
internal object SearchTier {
    const val LABEL = 0
    const val GROUP = 1
    const val HELP = 2
}

private const val SNIPPET_LENGTH = 120
private const val SNIPPET_LEAD = 30

/**
 * Precomputed, pre-folded search texts of every setting of a schema (built once, lazily, by [CompiledSchema]).
 * A query is split into terms; every term must match, the result tier is the worst tier over the terms
 * (label < group or section < help). Ties keep schema order. A keystroke is one linear `indexOf` scan.
 */
internal class SearchIndex(schema: CompiledSchema) {
    class Entry(
        val field: Field,
        val label: String,
        val labelFolded: String,
        val group: String?,
        val groupFolded: String,
        val section: String,
        val sectionFolded: String,
        /** Help text, line breaks flattened (same length as [helpFolded]). */
        val help: String?,
        val helpFolded: String?,
    )

    /** Help excerpt (about two lines) with flat start / end pairs of the matches inside it. */
    class Snippet(val text: String, val matches: IntArray)

    class Hit(val entry: Entry, val tier: Int, val labelMatches: IntArray, val snippet: Snippet?)

    /** Settings with an Orca key (the profile name field is not a setting). */
    val entries: List<Entry> = schema.fields.filter { it.key != null }.map { f ->
        val group = schema.groupOf(f).title
        val section = schema.tabOf(f).title
        val help = f.help?.text?.replace('\n', ' ')
        Entry(
            field = f,
            label = f.label,
            labelFolded = TextFold.fold(f.label),
            group = group,
            groupFolded = group?.let { TextFold.fold(it) }.orEmpty(),
            section = section,
            sectionFolded = TextFold.fold(section),
            help = help,
            helpFolded = help?.let { TextFold.fold(it) },
        )
    }

    val size: Int get() = entries.size

    fun terms(query: String): List<String> = TextFold.fold(query).split(' ', '\t', '\n').filter { it.isNotEmpty() }.distinct()

    fun search(query: String): List<Hit> {
        val terms = terms(query)
        if (terms.isEmpty()) return emptyList()
        val hits = ArrayList<Hit>()
        for (e in entries) {
            var tier = SearchTier.LABEL
            var helpTerm: String? = null
            var matched = true
            for (t in terms) {
                val at = when {
                    e.labelFolded.contains(t) -> SearchTier.LABEL
                    e.groupFolded.contains(t) || e.sectionFolded.contains(t) -> SearchTier.GROUP
                    e.helpFolded?.contains(t) == true -> SearchTier.HELP
                    else -> -1
                }
                if (at < 0) {
                    matched = false
                    break
                }
                if (at > tier) tier = at
                if (at == SearchTier.HELP && helpTerm == null) helpTerm = t
            }
            if (!matched) continue
            hits += Hit(
                entry = e,
                tier = tier,
                labelMatches = ranges(text = e.labelFolded, terms = terms),
                snippet = if (tier == SearchTier.HELP && helpTerm != null) snippet(e, helpTerm, terms) else null,
            )
        }
        return hits.sortedBy { it.tier } // stable: schema order within a tier
    }

    private fun snippet(e: Entry, firstTerm: String, terms: List<String>): Snippet? {
        val help = e.help ?: return null
        val folded = e.helpFolded ?: return null
        val at = folded.indexOf(firstTerm)
        if (at < 0) return null
        var start = (at - SNIPPET_LEAD).coerceAtLeast(0)
        if (start > 0) {
            val space = help.indexOf(' ', start)
            if (space in start until at) start = space + 1
        }
        var end = (start + SNIPPET_LENGTH).coerceAtMost(help.length)
        if (end < help.length) {
            val space = help.lastIndexOf(' ', end)
            if (space > at + firstTerm.length) end = space
        }
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < help.length) "…" else ""
        val window = folded.substring(start, end)
        val inner = ranges(text = window, terms = terms)
        val matches = IntArray(inner.size) { inner[it] + prefix.length }
        return Snippet(text = prefix + help.substring(start, end) + suffix, matches = matches)
    }

    /** Flat start / end pairs (end exclusive) of every occurrence of [terms] in [text], sorted and merged. */
    private fun ranges(text: String, terms: List<String>): IntArray {
        val found = ArrayList<IntArray>()
        for (t in terms) {
            var from = 0
            while (true) {
                val i = text.indexOf(t, from)
                if (i < 0) break
                found += intArrayOf(i, i + t.length)
                from = i + t.length
            }
        }
        if (found.isEmpty()) return IntArray(0)
        found.sortBy { it[0] }
        val merged = ArrayList<IntArray>()
        for (r in found) {
            val last = merged.lastOrNull()
            if (last != null && r[0] <= last[1]) last[1] = maxOf(last[1], r[1]) else merged += r
        }
        return IntArray(merged.size * 2) { if (it % 2 == 0) merged[it / 2][0] else merged[it / 2][1] }
    }
}
