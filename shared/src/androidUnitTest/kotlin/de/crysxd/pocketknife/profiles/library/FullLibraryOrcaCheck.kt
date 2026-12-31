package de.crysxd.pocketknife.profiles.library

import de.crysxd.pocketknife.TestPaths
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * Full-library flattening check against Orca (`tools/profiles/full_check.sh`): flattens EVERY instantiable preset of the committed library and
 * compares key set and values with Orca's own flattened config like AC3. Skipped unless env `PK_ORCA_FULL_DIR` points at a `pk_dump_presets --all`
 * dump (JSONL per vendor, scratch dir, never committed). Writes `tools/profiles/dist/orca-full-check.txt` (committed, deterministic).
 *
 * Differences must be listed in `tools/profiles/library/orca_known_diffs.json` (kind, vendor, preset, key, reason); an unlisted difference and a
 * stale entry both fail the test.
 */
class FullLibraryOrcaCheck {
    @Serializable
    class KnownDiff(val kind: String, val vendor: String, val preset: String, val key: String, val reason: String)

    private class Diff(val id: String, val orca: String?, val ours: String?)

    private class KeyStat {
        var count = 0
        var explained = 0
        val examples = sortedMapOf<String, Diff>()
    }

    private class KindStat {
        var compared = 0
        var identical = 0
        var differing = 0
        val missingInOurs = mutableListOf<String>()
        val missingInOrca = mutableListOf<String>()
        val resolveFailed = mutableListOf<String>()
    }

    @Test
    fun `full library equals Orca`() {
        val dumpDir = System.getenv("PK_ORCA_FULL_DIR")
        assumeTrue("PK_ORCA_FULL_DIR not set, full library check skipped", !dumpDir.isNullOrBlank())
        val repo = File(TestPaths.REPO_ROOT)
        val known = Json.decodeFromString<List<KnownDiff>>(File(repo, "tools/profiles/library/orca_known_diffs.json").readText())
        val knownIds = known.associateBy { "${it.kind}|${it.vendor}|${it.preset}|${it.key}" }
        check(knownIds.size == known.size) { "duplicate entries in orca_known_diffs.json" }

        val library = Library(FileLibraryAssets("${TestPaths.REPO_ROOT}/tools/profiles/dist/library"))
        val table = library.presets().getOrThrow()
        val kinds = listOf(LibraryKind.Machine, LibraryKind.Filament, LibraryKind.Process).associateWith { KindStat() }
        val keyStats = sortedMapOf<String, KeyStat>()
        val seenRefs = HashSet<LibraryRef>()
        val usedKnown = mutableSetOf<String>()
        val unexplained = mutableListOf<String>()

        val files = File(dumpDir).listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }
        check(files.isNotEmpty()) { "no .jsonl files in $dumpDir" }
        for (file in files) {
            file.useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val root = Json.parseToJsonElement(line).jsonObject
                    val kind = LibraryKind.valueOf(root.getValue("kind").jsonPrimitive.content.replaceFirstChar { it.uppercase() })
                    val ref = LibraryRef(kind, root.getValue("vendor").jsonPrimitive.content, root.getValue("name").jsonPrimitive.content)
                    seenRefs += ref
                    val stat = kinds.getValue(kind)
                    val record = table.indexOf(ref)
                    if (record == null) {
                        stat.missingInOurs += ref.label()
                        continue
                    }
                    val actual = library.resolve(record).getOrElse {
                        stat.resolveFailed += "${ref.label()}: ${it.message}"
                        continue
                    }
                    stat.compared++
                    val orca = (root.getValue("config") as JsonObject).mapValues { it.value.jsonPrimitive.content }
                    var differs = false
                    for (key in (orca.keys + actual.keys).distinct()) {
                        val expected = orca[key]
                        val got = actual[key]
                        if (expected == got) continue
                        differs = true
                        val id = "${kind.name.lowercase()}|${ref.vendor}|${ref.name}|$key"
                        val ks = keyStats.getOrPut(key) { KeyStat() }
                        ks.count++
                        if (id in knownIds) {
                            ks.explained++
                            usedKnown += id
                        } else {
                            unexplained += id
                        }
                        ks.examples[id] = Diff(id, expected, got)
                        while (ks.examples.size > EXAMPLES) ks.examples.remove(ks.examples.lastKey())
                    }
                    if (differs) stat.differing++ else stat.identical++
                }
            }
        }
        for (record in 0 until table.size) {
            val kind = table.kind(record)
            if (kind == LibraryKind.Model || !table.isInstantiable(record)) continue
            val ref = table.ref(record)
            if (ref !in seenRefs) kinds.getValue(kind).missingInOrca += ref.label()
        }
        val stale = knownIds.keys.filter { it !in usedKnown }.sorted()

        val report = buildReport(kinds, keyStats, known, files.size, unexplained.size, stale)
        File(repo, "tools/profiles/dist/orca-full-check.txt").writeText(report)

        val problems = mutableListOf<String>()
        if (unexplained.isNotEmpty()) problems += "${unexplained.size} unexplained differences, first: " + unexplained.sorted().take(10)
        if (stale.isNotEmpty()) problems += "stale orca_known_diffs.json entries: ${stale.take(10)}"
        kinds.forEach { (kind, s) ->
            if (s.resolveFailed.isNotEmpty()) problems += "$kind resolve failed: ${s.resolveFailed.take(5)}"
            if (s.missingInOrca.isNotEmpty()) problems += "$kind instantiable in the library but not dumped by Orca: ${s.missingInOrca.take(5)}"
            if (s.missingInOurs.isNotEmpty()) problems += "$kind in Orca but not in the library: ${s.missingInOurs.take(5)}"
        }
        assertTrue(problems.isEmpty(), "full library check failed (see tools/profiles/dist/orca-full-check.txt):\n" + problems.joinToString("\n"))
    }

    private fun LibraryRef.label() = "${kind.name.lowercase()}|$vendor|$name"

    /** Value for the report; a long value is cut to a window around the first character where [orca] and [ours] differ. */
    private fun shown(v: String?, orca: String?, ours: String?): String {
        if (v == null) return "<absent>"
        val text = v.replace("\n", "\\n")
        if (v.length <= 70 || orca == null || ours == null) return "'" + text.take(70) + (if (text.length > 70) "..." else "") + "'"
        val at = (0 until minOf(orca.length, ours.length)).firstOrNull { orca[it] != ours[it] } ?: minOf(orca.length, ours.length)
        val from = maxOf(0, at - 20)
        val end = minOf(v.length, from + 60)
        return "'" + (if (from > 0) "..." else "") + v.substring(from, end).replace("\n", "\\n") + (if (end < v.length) "..." else "") + "' (differs at char $at, length ${v.length})"
    }

    private fun buildReport(
        kinds: Map<LibraryKind, KindStat>,
        keyStats: Map<String, KeyStat>,
        known: List<KnownDiff>,
        vendorFiles: Int,
        unexplained: Int,
        stale: List<String>,
    ): String = buildString {
        appendLine("Full-library check against Orca (tools/profiles/full_check.sh). Generated, do not edit.")
        appendLine("Orca dump: $vendorFiles vendor files. Unexplained differences: $unexplained. Known differences listed: ${known.size}. Stale known entries: ${stale.size}.")
        appendLine()
        appendLine("kind      compared  identical  differing  missing-in-library  missing-in-orca  resolve-failed")
        var total = 0
        var identical = 0
        var differing = 0
        for ((kind, s) in kinds) {
            appendLine(
                "%-9s %8d  %9d  %9d  %18d  %15d  %14d".format(
                    kind.name.lowercase(), s.compared, s.identical, s.differing, s.missingInOurs.size, s.missingInOrca.size, s.resolveFailed.size,
                ),
            )
            total += s.compared
            identical += s.identical
            differing += s.differing
        }
        appendLine("%-9s %8d  %9d  %9d".format("total", total, identical, differing))
        for ((kind, s) in kinds) {
            for ((title, list) in listOf("missing in library" to s.missingInOurs, "missing in orca" to s.missingInOrca, "resolve failed" to s.resolveFailed)) {
                if (list.isEmpty()) continue
                appendLine()
                appendLine("${kind.name.lowercase()} $title (${list.size}, first ${minOf(list.size, EXAMPLES)}):")
                list.sorted().take(EXAMPLES).forEach { appendLine("  $it") }
            }
        }
        appendLine()
        appendLine("Differences per key (presets differing, of which listed in orca_known_diffs.json), $EXAMPLES examples each:")
        for ((key, ks) in keyStats.entries.sortedWith(compareByDescending<Map.Entry<String, KeyStat>> { it.value.count }.thenBy { it.key })) {
            appendLine()
            appendLine("${ks.count} x $key (listed: ${ks.explained})")
            for (d in ks.examples.values) {
                val parts = d.id.split("|")
                appendLine("  ${parts[0]} ${parts[1]} / ${parts[2]}")
                appendLine("    orca: ${shown(d.orca, d.orca, d.ours)}")
                appendLine("    ours: ${shown(d.ours, d.orca, d.ours)}")
            }
        }
        if (stale.isNotEmpty()) {
            appendLine()
            appendLine("Stale entries in orca_known_diffs.json:")
            stale.forEach { appendLine("  $it") }
        }
    }

    private companion object {
        const val EXAMPLES = 3
    }
}
