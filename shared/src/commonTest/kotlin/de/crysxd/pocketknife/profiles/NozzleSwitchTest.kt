package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.feature.project.ProfileNames
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.BAMBU_PLA
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** nozzle-and-plate spec AC2 to AC5, AC7: the one nozzle switch path (use case) and the project's follow-up (AC3). */
class NozzleSwitchTest {
    private val p2s06 = LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.6 nozzle")
    private val repos = Repos(library = sharedTestLibrary)
    private val switch = NozzleSwitch(printers = repos.printers, prints = repos.prints)

    @Test
    fun `AC2 and AC4 the printer is re-based keeping its name and the print profiles of the new variant are added`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.prints.addLibraryPresetsFor(printer.id).getOrThrow()
        val before = repos.prints.profiles.value.map { it.id }.toSet()
        val result = switch.switch(printerId = printer.id, sizeId = "0.6").getOrThrow()
        val after = repos.printers.profiles.value.single()
        assertEquals(p2s06, after.base)
        assertEquals(printer.name, after.name, "the name stays")
        assertEquals("0.6", result.size)
        assertEquals(printer.name, result.printerName)
        val added = repos.prints.profiles.value.filter { it.id !in before }
        assertTrue(added.isNotEmpty(), "the profiles that fit the 0.6 nozzle join the list")
        assertEquals(added.map { it.id }.toSet(), result.addedPrintIds.toSet())
        assertTrue(added.all { it.base != null && it.base in repos.prints.compatibleLibraryRefs(printer.id).getOrThrow() })
    }

    @Test
    fun `AC7 the rollback restores the printer exactly and an override dropped by the switch comes back`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val oldBase = repos.printers.editBase(printer.id)!!
        val newBase = repos.printers.libraryValues(p2s06).getOrThrow()
        val differing = newBase.keys.first { it != "nozzle_diameter" && oldBase[it] != null && oldBase[it] != newBase[it] }
        repos.printers.update(printer.id, ProfileChange.values(mapOf(differing to newBase.getValue(differing), "retraction_length" to "9"))).getOrThrow()
        repos.printers.update(printer.id, ProfileChange.plate("High Temp Plate")).getOrThrow()
        val currentBefore = repos.printers.editCurrent(printer.id)
        val summaryBefore = repos.printers.profiles.value.single()
        assertEquals(2, summaryBefore.overrideCount)

        val result = switch.switch(printerId = printer.id, sizeId = "0.6").getOrThrow()
        val switched = repos.printers.profiles.value.single()
        assertEquals(1, switched.overrideCount, "the override equal to the new base is dropped")
        assertEquals("High Temp Plate", switched.defaultPlate, "the default plate stays")

        switch.undo(result).getOrThrow()
        val restored = repos.printers.profiles.value.single()
        assertEquals(summaryBefore, restored, "base, overrides count, plate and nozzle exactly as before")
        assertEquals(currentBefore, repos.printers.editCurrent(printer.id), "the dropped override is back (a snapshot, not a second re-base)")
        assertEquals(oldBase, repos.printers.editBase(printer.id))
        assertTrue(repos.prints.profiles.value.none { it.id in result.addedPrintIds }, "the added profiles are removed")
    }

    @Test
    fun `AC7 a size the model does not have changes nothing`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val before = repos.printers.profiles.value
        val printsBefore = repos.prints.profiles.value
        assertTrue(switch.switch(printerId = printer.id, sizeId = "9.9").isFailure)
        assertEquals(before, repos.printers.profiles.value)
        assertEquals(printsBefore, repos.prints.profiles.value)
    }

    @Test
    fun `AC3 an incompatible filament follows to the preset with the same short name in every slot`() = runTest {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val profiles = ProjectProfiles(printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine")
        val print = ProfileRef.formatPreset(repos.printers.defaultPrintOf(printer.id)!!)
        val pla = ProfileRef.formatPreset(BAMBU_PLA)
        switch.switch(printerId = printer.id, sizeId = "0.6").getOrThrow()
        val resolved = profiles.resolveWithPrinter(
            printerId = printer.id,
            printProfileId = print,
            filamentIds = listOf(pla, pla),
            names = ProfileNames(),
        ).getOrThrow()
        val expected = ProfileRef.formatPreset(LibraryRef(LibraryKind.Filament, "BBL", "Bambu PLA Basic @BBL P2S 0.6 nozzle"))
        assertEquals(listOf(expected, expected), resolved.filamentIds, "the same short name, not just any PLA, in all slots")
        assertNotEquals(print, resolved.printProfileId, "the 0.4 print profile does not fit (print-settings AC7)")
    }
}
