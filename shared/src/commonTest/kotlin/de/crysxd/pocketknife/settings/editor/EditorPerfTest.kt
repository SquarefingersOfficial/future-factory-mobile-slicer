package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.Help
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import de.crysxd.pocketknife.settings.schema.Rule
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.schema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class EditorPerfTest {
    @Test
    fun `perf 400 fields one keystroke reduce plus project stays under budget`() {
        val keys = OrcaKeys.types.filterValues { it == OrcaType.Float }.keys.sorted()
        assertTrue(keys.size >= 100, "need real float keys, have ${keys.size}")
        val schema = CompiledSchema(
            schema(Kind.Print) {
                for (t in 0 until 8) {
                    tab(id = "t$t", title = "Tab $t") {
                        for (g in 0 until 5) {
                            group(id = "t$t.g$g", title = "Group $g") {
                                for (i in 0 until 10) {
                                    val n = t * 50 + g * 10 + i
                                    number(
                                        id = "f$n",
                                        key = keys[n % keys.size],
                                        label = "Field $n",
                                        codec = Scalar(type = OrcaType.Float, default = Value.Num(1.0)),
                                        unit = "mm",
                                        min = 0.0,
                                        max = 1000.0,
                                        view = if (i % 3 == 0) View.Advanced else View.Simple,
                                        visibleWhen = if (i % 4 == 0) Condition.Gt(key = keys[(n + 1) % keys.size], n = -1.0) else null,
                                        rules = listOf(Rule { r -> if ((r.number(keys[n % keys.size]) ?: 0.0) > 900.0) "High" else null }),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        )
        assertEquals(400, schema.fields.size)
        val base = keys.associateWith { "1" }
        val session = InMemoryEditSession.library(
            base = base,
            overrides = emptyMap(),
        )
        val h = EditorHarness(session = session, schema = schema).act { modeChanged(it, simple = false) }
        var guard = 0
        fun keystroke(i: Int) {
            h.act { textChanged(it, "f7", if (i % 2 == 0) "12.5" else "13.5") }
            guard += h.state().sections.size
        }
        assertKeystrokeUnderBudget(
            label = "400 fields (reduce + project)",
            warmup = 30,
            iterations = 50,
            keystroke = ::keystroke,
        )
        assertTrue(guard > 0, "no sections projected")
    }

    @Test
    fun `perf search keystroke on 390 fields with 80 KB of help stays under budget`() {
        val keys = OrcaKeys.types.filterValues { it == OrcaType.Float }.keys.sorted()
        val words = listOf(
            "wall", "speed", "layer", "infill", "support", "nozzle", "bridge", "cooling", "retraction", "seam", "outer", "inner",
            "the", "of", "when", "printing", "extruder", "temperature", "first", "line", "width", "height", "gap", "angle",
            "overhang", "perimeter", "fan", "flow", "ratio", "acceleration", "jerk", "travel", "skirt", "brim", "raft", "pressure",
        )
        fun helpText(n: Int): String = buildString {
            var i = n
            while (length < 205) {
                append(words[i % words.size]).append(' ')
                i = (i * 7 + 3) % 10007
            }
        }.trim()
        val schema = CompiledSchema(
            schema(Kind.Print, navigation = Navigation.Pages) {
                for (t in 0 until 13) {
                    tab(id = "t$t", title = "Section ${words[t]}") {
                        for (g in 0 until 6) {
                            group(id = "t$t.g$g", title = "Group ${words[g + 13]}") {
                                for (i in 0 until 5) {
                                    val n = t * 30 + g * 5 + i
                                    number(
                                        id = "f$n",
                                        key = keys[n % keys.size],
                                        label = "Field ${words[n % words.size]} ${words[(n / 3) % words.size]} $n",
                                        codec = Scalar(type = OrcaType.Float, default = Value.Num(1.0)),
                                        unit = "mm",
                                        min = 0.0,
                                        max = 1000.0,
                                        view = if (i % 3 == 0) View.Advanced else View.Simple,
                                        help = Help(text = helpText(n), defaultRaw = "1"),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        )
        assertEquals(390, schema.fields.size)
        val helpBytes = schema.fields.sumOf { it.help!!.text.length }
        assertTrue(helpBytes > 75_000, "help text $helpBytes chars")
        val h = EditorHarness(session = InMemoryEditSession.library(base = keys.associateWith { "1" }), schema = schema)
        h.act { searchOpened(it) }
        val queries = listOf("w", "wa", "wal", "wall", "wall s", "wall sp", "wall spe", "wall spee", "wall speed", "e", "er", "ex")
        var guard = 0
        fun keystroke(i: Int) {
            val q = queries[i % queries.size]
            h.act { searchQueryChanged(it, q) }
            guard += h.state().search!!.results.size
        }
        schema.searchIndex // built once, outside the measurement (it is lazy in the app)
        assertKeystrokeUnderBudget(
            label = "search 390 fields, $helpBytes help chars (search + project)",
            warmup = 60,
            iterations = 120,
            keystroke = ::keystroke,
        )
        assertTrue(guard > 0, "no search results")
        val indexStart = TimeSource.Monotonic.markNow()
        val fresh = de.crysxd.pocketknife.settings.search.SearchIndex(schema)
        val indexMs = indexStart.elapsedNow().inWholeMicroseconds / 1000.0
        println("PERF search index build: $indexMs ms (${fresh.size} entries)")
    }
}
