package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ChangeRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** project-changes.md AC9 / AC10: the list of the changes sheet is built like the editor shows values, grouped by section. */
class ChangeListTest {
    private val fmt = Formatting('.')

    private fun print(changes: Map<String, String>, saved: Map<String, String>, newSaved: Map<String, String>? = null, newName: String = "New") =
        ChangeList.sections(kind = ChangeKind.Print, changes = changes, saved = saved, newSaved = newSaved, newName = newName, fmt = fmt)

    private fun List<de.crysxd.pocketknife.feature.project.ChangeGroup>.row(key: String): ChangeRow {
        val label = ChangeTransfer.schemaOf(ChangeKind.Print).fieldsByKey.getValue(key).first().label
        return flatMap { it.rows }.single { it.label == label }
    }

    @Test
    fun `rows show saved to yours formatted like the editor`() {
        val groups = print(
            changes = mapOf("layer_height" to "0.16", "sparse_infill_density" to "25%", "sparse_infill_pattern" to "gyroid", "enable_support" to "1"),
            saved = mapOf("layer_height" to "0.12", "sparse_infill_density" to "15%", "sparse_infill_pattern" to "grid", "enable_support" to "0"),
        )
        assertEquals("0.12 mm → 0.16 mm", groups.row("layer_height").value)
        assertEquals("15% → 25%", groups.row("sparse_infill_density").value)
        assertEquals("Off → On", groups.row("enable_support").value)
        val pattern = groups.row("sparse_infill_pattern")
        assertTrue(pattern.value.endsWith("→ Gyroid"), pattern.value)
        assertTrue(pattern.value.first().isUpperCase(), "option labels, not raw ids: ${pattern.value}")
        assertTrue(groups.all { it.title.isNotEmpty() && it.rows.isNotEmpty() })
        assertEquals("", groups.row("layer_height").note)
    }

    @Test
    fun `a variant vector shows its first element`() {
        val groups = print(changes = mapOf("sparse_infill_speed" to "150,150"), saved = mapOf("sparse_infill_speed" to "100,100"))
        assertEquals("100 mm/s → 150 mm/s", groups.row("sparse_infill_speed").value)
    }

    @Test
    fun `rows equal to the transfer target are noted and the others are not`() {
        val groups = print(
            changes = mapOf("wall_loops" to "4", "layer_height" to "0.16"),
            saved = mapOf("wall_loops" to "2", "layer_height" to "0.12"),
            newSaved = mapOf("wall_loops" to "4", "layer_height" to "0.20"),
            newName = "Fine",
        )
        assertEquals(Strings.Changes.sameIn("Fine"), groups.row("wall_loops").note)
        assertEquals("", groups.row("layer_height").note)
    }

    @Test
    fun `keys without a schema field come last under Other with raw values`() {
        val groups = print(changes = mapOf("zz_future_key" to "x", "wall_loops" to "4"), saved = mapOf("wall_loops" to "2"))
        val other = groups.last()
        assertEquals(Strings.Changes.OTHER, other.title)
        assertEquals(listOf(ChangeRow(label = "zz_future_key", value = "Not set → x", note = "")), other.rows)
    }

    @Test
    fun `AC10 one block per profile named after it`() {
        val block = ChangeList.profile(name = "0.20mm Standard", kind = ChangeKind.Print, changes = mapOf("wall_loops" to "4", "layer_height" to "0.16"), saved = mapOf("wall_loops" to "2", "layer_height" to "0.2"), fmt = fmt)
        assertEquals("0.20mm Standard", block.title)
        assertEquals(2, block.rows.size)
    }
}
