package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.gcode.GcodeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class EditorGcodeTest {
    private fun h(text: String? = null): EditorHarness {
        val overrides = if (text == null) emptyMap() else mapOf("machine_start_gcode" to text)
        return EditorHarness(InMemoryEditSession.library(overrides = overrides))
    }

    private fun EditorHarness.open(rowId: String = "start_gcode") = act { gcodeEditRequested(it, rowId) }

    @Test
    fun `AC15 opens with the draft text and a line count and Save follows changes`() {
        val h = h(text = "G28\nM104 S200").open()
        val g = assertNotNull(h.state().gcode)
        assertEquals("Start G-code", g.title)
        assertEquals("G28\nM104 S200", g.initialText)
        assertEquals("2 lines", g.lineCount)
        assertFalse(g.canSave)
        h.act { gcodeChanged(it, "G28") }
        assertEquals("1 line", h.state().gcode!!.lineCount)
        assertTrue(h.state().gcode!!.canSave)
        h.act { gcodeChanged(it, "") }
        assertEquals("Empty", h.state().gcode!!.lineCount)
        h.act { gcodeChanged(it, "G28\nM104 S200") } // back to the original: nothing to save
        assertFalse(h.state().gcode!!.canSave)
        h.act { gcodeChanged(it, (1..500).joinToString("\n") { "G1 X$it" }) }
        assertEquals("500 lines", h.state().gcode!!.lineCount)
    }

    @Test
    fun `AC15 the view text is not fed back while typing`() {
        val h = h(text = "a").open()
        h.act { gcodeChanged(it, "abc") }.act { gcodeChanged(it, "abcd") }
        val g = h.state().gcode!!
        assertEquals("a", g.initialText)
        assertEquals(0, g.revision)
    }

    @Test
    fun `AC15 Save writes into the editor draft and not the profile`() {
        val h = h(text = "G28").open()
        h.act { gcodeChanged(it, "G28\nG29") }.act { gcodeSaved(it) }.act { modeChanged(it, simple = false) }
        assertNull(h.state().gcode)
        // Orca stores String options escaped (`\n`), the editor text has real newlines.
        assertEquals("G28\\nG29", h.raw("machine_start_gcode"))
        assertTrue(h.state().dirty)
        assertTrue(h.session.saved.isEmpty())
        assertEquals("2 lines", h.row("start_gcode").value)
        assertEquals(listOf("G28", "G29"), h.row("start_gcode").gcodePreview)
        assertFalse(h.state().closed)
    }

    @Test
    fun `AC15 Save without a change does nothing`() {
        val h = h(text = "G28").open()
        h.act { gcodeSaved(it) }
        assertNotNull(h.state().gcode)
    }

    @Test
    fun `AC15 dirty Cancel asks to discard the G-code and keeps the editor`() {
        val h = h(text = "G28").open()
        h.act { gcodeChanged(it, "G28\nG29") }.act { cancel(it) }
        val p = assertNotNull(h.state().prompt)
        assertEquals(PromptKind.DiscardGcode, p.kind)
        assertEquals("Discard G-code changes?", p.title)
        h.act { promptDismissed(it) } // Keep editing
        assertNotNull(h.state().gcode)
        assertNull(h.state().prompt)
        h.act { cancel(it) }.act { promptConfirmed(it) } // Discard
        assertNull(h.state().gcode)
        assertFalse(h.state().closed)
        assertEquals("G28", h.raw("machine_start_gcode"))
        assertFalse(h.state().dirty)
    }

    @Test
    fun `AC15 clean Cancel closes the G-code editor without a prompt`() {
        val h = h(text = "G28").open()
        h.act { cancel(it) }
        assertNull(h.state().gcode)
        assertNull(h.state().prompt)
        assertFalse(h.state().closed)
    }

    @Test
    fun `AC15 editing is refused for rows that are not G-code or not editable`() {
        val h = h().open("name")
        assertNull(h.state().gcode)
        h.act { gcodeEditRequested(it, "nope") }
        assertNull(h.state().gcode)
    }

    @Test
    fun `AC16 chips come from the field and differ per field`() {
        val h = h().open()
        assertEquals(listOf("Bed temp", "Nozzle temp", "Layer"), h.state().gcode!!.chips.map { it.label })
        assertEquals("[bed_temperature_initial_layer_single]", h.state().gcode!!.chips.first().insert)
        h.act { cancel(it) }.open("end_gcode")
        assertEquals(listOf("Max Z"), h.state().gcode!!.chips.map { it.label })
    }

    @Test
    fun `AC16 insert puts the text at the cursor bumps the revision and moves the cursor`() {
        val h = h(text = "ab").open()
        h.act { gcodeChanged(it, "abXY") }
        h.act { gcodeInsert(it, "[layer_num]", 2) }
        val g = h.state().gcode!!
        assertEquals("ab[layer_num]XY", g.initialText)
        assertEquals(1, g.revision)
        assertEquals(2 + "[layer_num]".length, g.cursor)
        assertTrue(g.canSave)
        h.act { gcodeInsert(it, "!", 999) } // out of range cursor goes to the end
        assertEquals("ab[layer_num]XY!", h.state().gcode!!.initialText)
        assertEquals(2, h.state().gcode!!.revision)
        h.act { gcodeInsert(it, ">", -5) }
        assertEquals(">ab[layer_num]XY!", h.state().gcode!!.initialText)
        assertEquals(1, h.state().gcode!!.cursor)
    }

    @Test
    fun `AC16 info lists the shared groups and tapping a row inserts through the same intent`() {
        val h = h().open()
        assertEquals(emptyList(), h.state().gcode!!.infoGroups.map { it.title })
        h.act { gcodeInfoToggled(it) }
        val g = h.state().gcode!!
        assertTrue(g.infoOpen)
        assertEquals(listOf("Temperatures", "Layers", "Positions", "Filament", "Conditionals"), g.infoGroups.map { it.title })
        val conditionals = g.infoGroups.first { it.title == "Conditionals" }
        assertTrue(conditionals.items.any { it.insert.startsWith("{if ") && it.insert.contains("{endif}") })
        assertTrue(g.infoGroups.first { it.title == "Layers" }.items.any { it.insert == "[layer_num]" })
        h.act { gcodeInsert(it, conditionals.items.first().insert, 0) }
        assertTrue(h.state().gcode!!.initialText.startsWith("{if "))
        h.act { gcodeInfoToggled(it) }
        assertFalse(h.state().gcode!!.infoOpen)
        // The same groups serve another field.
        h.act { promptConfirmed(it) }.act { cancel(it) }.act { promptConfirmed(it) }.open("end_gcode").act { gcodeInfoToggled(it) }
        assertEquals(5, h.state().gcode!!.infoGroups.size)
    }

    @Test
    fun `AC16 info dismiss is idempotent and never re-opens the sheet`() {
        val h = h().open().act { gcodeInfoToggled(it) }
        assertTrue(h.state().gcode!!.infoOpen)
        h.act { gcodeInfoDismissed(it) }.act { gcodeInfoDismissed(it) }
        assertFalse(h.state().gcode!!.infoOpen)
    }

    @Test
    fun `AC17 row preview takes the first three lines of a 10k line text`() {
        val big = (1..10_000).joinToString("\n") { "G1 X$it Y$it E0.1" }
        val h = h(text = big).act { modeChanged(it, simple = false) }
        val row = h.row("start_gcode")
        assertEquals(listOf("G1 X1 Y1 E0.1", "G1 X2 Y2 E0.1", "G1 X3 Y3 E0.1"), row.gcodePreview)
        assertEquals("… 9997 more lines", row.gcodeMoreLines)
        assertEquals("10000 lines", row.value)
    }

    @Test
    fun `AC17 10k lines count and insert and edit stay fast`() {
        val big = (1..10_000).joinToString("\n") { "G1 X$it Y$it E0.1" }
        val t0 = TimeSource.Monotonic.markNow()
        repeat(20) { assertEquals(10_000, GcodeText.lineCount(big)) }
        val countMs = t0.elapsedNow().inWholeMicroseconds / 1000.0 / 20
        val t1 = TimeSource.Monotonic.markNow()
        repeat(20) { assertEquals(big.length + 4, GcodeText.insert(big, "ABCD", big.length / 2).text.length) }
        val insertMs = t1.elapsedNow().inWholeMicroseconds / 1000.0 / 20
        println("PERF gcode 10k lines (${big.length / 1024} KB): count $countMs ms, insert $insertMs ms")
        assertTrue(countMs < 50.0, "count $countMs ms")
        assertTrue(insertMs < 50.0, "insert $insertMs ms")

        val h = h(text = big).open()
        val t2 = TimeSource.Monotonic.markNow()
        repeat(20) { i ->
            h.act { gcodeChanged(it, big + "x".repeat(i + 1)) }
            assertEquals("10000 lines", h.state().gcode!!.lineCount)
        }
        val editMs = t2.elapsedNow().inWholeMicroseconds / 1000.0 / 20
        println("PERF gcode 10k lines: keystroke reduce + project $editMs ms")
        assertTrue(editMs < 50.0, "keystroke $editMs ms")
        assertEquals(10_000, GcodeText.preview(big, 20_000).size)
    }

    @Test
    fun `GcodeText counts empty and trailing newline and previews short texts`() {
        assertEquals(0, GcodeText.lineCount(""))
        assertEquals(1, GcodeText.lineCount("a"))
        assertEquals(2, GcodeText.lineCount("a\n"))
        assertEquals(emptyList(), GcodeText.preview("", 3))
        assertEquals(listOf("a", "b"), GcodeText.preview("a\nb", 3))
        assertEquals(listOf("a", ""), GcodeText.preview("a\n", 3))
    }
}
