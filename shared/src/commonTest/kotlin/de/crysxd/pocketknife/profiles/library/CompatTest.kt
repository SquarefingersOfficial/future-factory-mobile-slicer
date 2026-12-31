package de.crysxd.pocketknife.profiles.library

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompatTest {
    private val library = realLibrary()
    private val p2s = LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")

    @Test
    fun `AC17 P2S 0_4 gets Bambu PLA Basic but not a Creality only filament`() {
        val filaments = library.compatible(p2s, LibraryKind.Filament).getOrThrow()
        assertContains(filaments, LibraryRef(LibraryKind.Filament, "BBL", "Bambu PLA Basic @BBL P2S"))
        assertTrue(filaments.none { it.vendor == "Creality" }, "vendor scoped: no Creality filament for a Bambu printer")
        assertTrue(filaments.all { it.vendor == "BBL" || it.vendor == Library.ORCA_FILAMENT_LIBRARY })
        val processes = library.compatible(p2s, LibraryKind.Process).getOrThrow()
        assertContains(processes, LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S"))
    }

    @Test
    fun `AC17 a Creality filament is compatible with a Creality printer only`() {
        val k1c = LibraryRef(LibraryKind.Machine, "Creality", "Creality K1C 0.4 nozzle")
        val forK1c = library.compatible(k1c, LibraryKind.Filament).getOrThrow()
        val creality = forK1c.firstOrNull { it.vendor == "Creality" }
        assertTrue(creality != null, "K1C has Creality filaments")
        val forP2s = library.compatible(p2s, LibraryKind.Filament).getOrThrow()
        assertFalse(creality in forP2s)
    }

    @Test
    fun `AC17 custom printer gets every OrcaFilamentLibrary filament plus the seeds`() {
        val table = library.presets().getOrThrow()
        val filaments = library.compatibleForCustomPrinter(LibraryKind.Filament).getOrThrow()
        val expected = table.instantiable(LibraryKind.Filament, Library.ORCA_FILAMENT_LIBRARY).size
        assertEquals(expected, filaments.size, "all instantiable OrcaFilamentLibrary filaments (seed is one of them)")
        assertContains(filaments, Library.SEED_FILAMENT)
        assertTrue(filaments.all { it.vendor == Library.ORCA_FILAMENT_LIBRARY })

        val defaultPrint = library.compatibleForCustomPrinter(LibraryKind.Process).getOrThrow()
        assertContains(defaultPrint, Library.SEED_PRINT)
        val custom = LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")
        assertContains(library.compatibleForCustomPrinter(LibraryKind.Process, seedPrint = custom).getOrThrow(), custom)
    }

    @Test
    fun `AC17 lookup is the variant list united with the universal list`() {
        val compat = library.compat().getOrThrow()
        val table = library.presets().getOrThrow()
        val variant = table.indexOf(p2s)!!
        val result = compat.lookup(variant, LibraryKind.Filament)
        assertTrue(result.containsAll(compat.universal.filament))
        assertEquals(result, result.distinct().sorted())
    }
}
