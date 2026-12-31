package de.crysxd.pocketknife.settings.printer

import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.settings.editor.EditContext
import de.crysxd.pocketknife.settings.editor.Formatting
import de.crysxd.pocketknife.settings.editor.Projector
import de.crysxd.pocketknife.settings.editor.Reducer
import de.crysxd.pocketknife.settings.schema.ProfileSource
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrinterEditSessionTest {
    private val p2s = de.crysxd.pocketknife.profiles.store.P2S

    @Test
    fun `AC20 a library printer saves overrides reset keys and the name through one change the plate stays`() = runTest {
        val repos = Repos()
        val printer = repos.printers.createFromLibrary(p2s).getOrThrow()
        val session = PrinterEditSession.open(repository = repos.printers, summary = printer)
        assertEquals(ProfileSource.Library, session.facts.source)
        assertNotNull(session.base)

        val original = session.current.getValue("retraction_length")
        session.save(
            changes = mapOf("retraction_length" to "2", "z_offset" to "0.1"),
            name = "Renamed",
        ).getOrThrow()
        val saved = repos.printers.profiles.value.single()
        assertEquals("Renamed", saved.name)
        assertEquals(printer.defaultPlate, saved.defaultPlate, "the editor never touches the default plate (nozzle-and-plate AC10)")
        assertEquals(2, saved.overrideCount)
        val reopened = PrinterEditSession.open(repository = repos.printers, summary = saved)
        assertEquals("2", reopened.current["retraction_length"])
        assertEquals(original, reopened.base!!["retraction_length"])

        // Back to the library value: the key leaves the overrides.
        reopened.save(changes = mapOf("retraction_length" to original), name = "Renamed").getOrThrow()
        assertEquals(1, repos.printers.profiles.value.single().overrideCount)
    }

    @Test
    fun `carry-over d a custom printer saves its nozzle as a field and as nozzle_diameter`() = runTest {
        val repos = Repos()
        val custom = repos.printers.createCustom().getOrThrow()
        val session = PrinterEditSession.open(repository = repos.printers, summary = custom)
        assertNull(session.base)
        assertEquals(ProfileSource.Custom, session.facts.source)
        session.save(changes = mapOf("nozzle_diameter" to "0.6"), name = custom.name).getOrThrow()
        val saved = repos.printers.profiles.value.single()
        assertEquals("0.6", saved.nozzle)
        assertEquals("0.6", repos.printers.editCurrent(saved.id)["nozzle_diameter"])
        // The repository alone keeps the two in step too.
        repos.printers.update(id = saved.id, change = de.crysxd.pocketknife.profiles.store.ProfileChange.nozzle("0.25")).getOrThrow()
        assertEquals("0.25", repos.printers.editCurrent(saved.id)["nozzle_diameter"])
        assertEquals("0.25", repos.printers.profiles.value.single().nozzle)
    }

    @Test
    fun `editing through the editor reaches the repository`() = runTest {
        val repos = Repos()
        val printer = repos.printers.createFromLibrary(p2s).getOrThrow()
        val session = PrinterEditSession.open(repository = repos.printers, summary = printer)
        val ctx = EditContext(schema = session.schema, session = session, formatting = Formatting('.'))
        val reducer = Reducer(ctx)
        var m = reducer.initial()
        m = reducer.textChanged(m, "retract_len", "1.5")
        assertTrue(ctx.canSave(m))
        val original = session.current.getValue("retraction_length")
        // Per-extruder vectors keep the items the editor does not touch (P2S has several variants).
        assertEquals(mapOf("retraction_length" to "1.5" + original.substringAfter(',', "").let { if (it.isEmpty()) "" else ",$it" }), ctx.changes(m))
        assertEquals(1, Projector(ctx).project(m).menu.sumOf { it.libraryCount })
        session.save(changes = ctx.changes(m), name = m.name).getOrThrow()
        assertEquals(1.5, repos.printers.editCurrent(printer.id).getValue("retraction_length").substringBefore(',').toDouble())
    }
}
