package de.crysxd.pocketknife.settings.filament

import de.crysxd.pocketknife.profiles.store.BAMBU_PLA
import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.settings.editor.EditContext
import de.crysxd.pocketknife.settings.editor.Formatting
import de.crysxd.pocketknife.settings.editor.EditorHarness
import de.crysxd.pocketknife.settings.editor.Reducer
import de.crysxd.pocketknife.settings.schema.ProfileSource
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilamentEditSessionTest {
    @Test
    fun `a library filament saves overrides and reset keys and never name type or vendor`() = runTest {
        val repos = Repos()
        val filament = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val session = FilamentEditSession.open(repository = repos.filaments, summary = filament, activePlate = "Textured PEI Plate")
        assertEquals(ProfileSource.Library, session.facts.source)
        assertEquals("Textured PEI Plate", session.facts.activePlate)
        assertNotNull(session.base)
        assertEquals(session.base, session.current)
        assertEquals(filament.name, session.name)
        assertFalse(session.saved)
        val nozzle = session.current.getValue("nozzle_temperature")
        val fan = session.current.getValue("fan_min_speed")

        session.save(
            changes = mapOf(
                "nozzle_temperature" to "233",
                "fan_min_speed" to "55",
                FilamentSchema.TYPE_KEY to "PETG",
                FilamentSchema.VENDOR_KEY to "\"Hacker\"",
            ),
            name = "Renamed",
        ).getOrThrow()
        assertTrue(session.saved)
        val saved = repos.filaments.profiles.value.single()
        assertEquals(filament.name, saved.name, "the name of a library filament is read only")
        assertEquals(2, saved.overrideCount, "type and vendor are not overrides")
        val reopened = FilamentEditSession.open(repository = repos.filaments, summary = saved, activePlate = null)
        assertEquals("233", reopened.current["nozzle_temperature"])
        assertEquals(session.base!![FilamentSchema.TYPE_KEY], reopened.current[FilamentSchema.TYPE_KEY])
        assertEquals(session.base!![FilamentSchema.VENDOR_KEY], reopened.current[FilamentSchema.VENDOR_KEY])
        assertEquals(nozzle, reopened.base!!["nozzle_temperature"])

        // Back to the library value: the key leaves the overrides (reset key).
        reopened.save(changes = mapOf("nozzle_temperature" to nozzle, "fan_min_speed" to "55"), name = saved.name).getOrThrow()
        assertEquals(1, repos.filaments.profiles.value.single().overrideCount)
        assertEquals(nozzle, repos.filaments.editCurrent(filament.id)["nozzle_temperature"])
        assertEquals("55", repos.filaments.editCurrent(filament.id)["fan_min_speed"])
        assertTrue(fan != "55")
    }

    @Test
    fun `a custom filament saves the full set and its name`() = runTest {
        val repos = Repos()
        val custom = repos.filaments.createCustom().getOrThrow()
        val session = FilamentEditSession.open(repository = repos.filaments, summary = custom, activePlate = "Cool Plate")
        assertNull(session.base)
        assertEquals(ProfileSource.Custom, session.facts.source)
        assertTrue(session.current.getValue("filament_type").isNotEmpty())
        session.save(
            changes = mapOf("nozzle_temperature" to "190", FilamentSchema.TYPE_KEY to "TPU", FilamentSchema.VENDOR_KEY to "\"Acme\""),
            name = "Workshop TPU",
        ).getOrThrow()
        val saved = repos.filaments.profiles.value.single()
        assertEquals("Workshop TPU", saved.name)
        val values = repos.filaments.editCurrent(saved.id)
        assertEquals("190", values["nozzle_temperature"])
        assertEquals("TPU", values["filament_type"])
        assertEquals("\"Acme\"", values["filament_vendor"])
        assertTrue(values.size > 20, "the custom filament keeps its full set")
    }

    @Test
    fun `editing a real library filament through the editor reaches the repository`() = runTest {
        val repos = Repos()
        val filament = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        val session = FilamentEditSession.open(repository = repos.filaments, summary = filament, activePlate = "Textured PEI Plate")
        // The real flattened values fit the curated schema without a problem.
        val ctx = EditContext(schema = session.schema, session = session, formatting = Formatting('.'))
        val reducer = Reducer(ctx)
        var m = reducer.initial()
        m = reducer.textChanged(m, "nozzle_other", "231")
        m = reducer.textChanged(m, "textured_plate_other", "50")
        assertTrue(ctx.canSave(m))
        val changes = ctx.changes(m)
        assertEquals(setOf("nozzle_temperature", "textured_plate_temp"), changes.keys)
        session.save(changes = changes, name = m.name).getOrThrow()
        assertEquals("231", repos.filaments.editCurrent(filament.id).getValue("nozzle_temperature").substringBefore(','))
        assertEquals("50", repos.filaments.editCurrent(filament.id).getValue("textured_plate_temp").substringBefore(','))
        // The real flattened values decode: type is a listed option, vendor and nozzle temperature show.
        val h = EditorHarness(session = filamentSession(base = repos.filaments.editCurrent(filament.id)), schema = session.schema)
        assertEquals("PLA", h.row("type").selectedOptionId)
        assertEquals("Bambu Lab", h.row("vendor").value)
        assertEquals("231", h.row("nozzle_other").value)
    }
}
