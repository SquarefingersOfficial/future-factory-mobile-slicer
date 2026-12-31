package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.schema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Rows hidden by `visibleWhen` (Orca `toggle_line`): absent from rows, groups, counts of shown rows, search; values and changes kept. */
class HiddenRowsTest {
    private val on = Condition.Gt(key = "spiral_mode", n = 0.0)

    private val compiled = CompiledSchema(
        schema(Kind.Print) {
            tab(id = "t", title = "T") {
                group("main", "Main") {
                    toggle(id = "spiral", key = "spiral_mode", label = "Spiral vase", codec = Scalar(OrcaType.Bool, Value.Flag(false)))
                    number(id = "layer", key = "layer_height", label = "Layer height", codec = Scalar(OrcaType.Float, Value.Num(0.2)), unit = "mm")
                }
                group("fuzz", "Fuzzy") {
                    number(id = "thick", key = "fuzzy_skin_thickness", label = "Fuzzy thickness", codec = Scalar(OrcaType.Float, Value.Num(0.3)), unit = "mm", visibleWhen = on)
                    number(id = "dist", key = "fuzzy_skin_point_distance", label = "Fuzzy distance", codec = Scalar(OrcaType.Float, Value.Num(0.8)), unit = "mm", visibleWhen = on)
                }
            }
        },
    )

    private fun harness(spiral: Boolean) = EditorHarness(
        session = InMemoryEditSession(
            title = "t",
            caption = "c",
            name = "n",
            base = mapOf("spiral_mode" to "0", "layer_height" to "0.2", "fuzzy_skin_thickness" to "0.3", "fuzzy_skin_point_distance" to "0.8"),
            current = mapOf("spiral_mode" to if (spiral) "1" else "0", "layer_height" to "0.2", "fuzzy_skin_thickness" to "0.3", "fuzzy_skin_point_distance" to "0.8"),
            facts = ProfileFacts(source = ProfileSource.Library, nozzleDiameter = 0.4, activePlate = null, extra = emptyMap()),
        ),
        schema = compiled,
    )

    @Test
    fun `a group whose rows are all hidden is hidden and shows again live`() {
        val h = harness(spiral = false)
        assertEquals(listOf("main"), h.state().sections.single().groups.map { it.id })
        h.act { toggled(it, "spiral", on = true) }
        assertEquals(listOf("main", "fuzz"), h.state().sections.single().groups.map { it.id })
        h.act { toggled(it, "spiral", on = false) }
        assertEquals(listOf("main"), h.state().sections.single().groups.map { it.id })
    }

    @Test
    fun `hidden rows keep their value and changes to them still count`() {
        val h = harness(spiral = true)
        h.type("thick", "0.5")
        h.act { textCommitted(it, "thick") }
        h.act { toggled(it, "spiral", on = false) }
        assertFalse(h.rows().any { it.id == "thick" })
        assertEquals("0.5", h.raw("fuzzy_skin_thickness"))
        // The hidden row's change and the toggle itself: two unsaved changes in the section.
        assertEquals(2, h.state().menu.single().unsavedCount)
        assertTrue("fuzzy_skin_thickness" in h.ctx.changes(h.m))
    }

    @Test
    fun `search finds a hidden row only once it is shown`() {
        val h = harness(spiral = false)
        h.act { searchOpened(it) }.act { searchQueryChanged(it, "fuzzy") }
        assertTrue(h.state().search!!.results.isEmpty())
        h.act { toggled(it, "spiral", on = true) }
        assertEquals(setOf("thick", "dist"), h.state().search!!.results.map { it.rowId }.toSet())
    }
}
