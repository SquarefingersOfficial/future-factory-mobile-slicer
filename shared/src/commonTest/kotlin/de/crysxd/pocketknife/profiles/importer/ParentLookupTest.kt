package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Orca's 3 step parent lookup (find_preset2). */
class ParentLookupTest {
    private val lookup = ParentLookup(sharedTestLibrary)

    @Test
    fun `step 1 exact name`() {
        assertEquals(LibraryRef(LibraryKind.Process, "Voron", "0.20mm Standard @Voron"), lookup.find(LibraryKind.Process, "0.20mm Standard @Voron"))
        assertNull(lookup.find(LibraryKind.Filament, "0.20mm Standard @Voron"), "kind matters")
        assertNull(lookup.find(LibraryKind.Machine, ""))
    }

    @Test
    fun `step 2 renamed_from follows the rename to the current preset`() {
        // "Elegoo Neptune 4 (0.4 nozzle)" was renamed (renamed_from in pack.jsonl)
        val ref = assertNotNull(lookup.find(LibraryKind.Machine, "Elegoo Neptune 4 (0.4 nozzle)"))
        assertNotEquals("Elegoo Neptune 4 (0.4 nozzle)", ref.name)
        assertEquals(LibraryKind.Machine, ref.kind)
    }

    @Test
    fun `step 2 every name of a semicolon separated renamed_from list resolves`() {
        // pack.jsonl: "Blocks ABS @Blocks_RD50_V2" has renamed_from "Blocks Generic ABS;Generic ABS @Blocks"; both old names point at it
        assertEquals("Blocks ABS @Blocks_RD50_V2", assertNotNull(lookup.find(LibraryKind.Filament, "Blocks Generic ABS")).name)
        assertEquals("Blocks ABS @Blocks_RD50_V2", assertNotNull(lookup.find(LibraryKind.Filament, "Generic ABS @Blocks")).name)
    }

    @Test
    fun `step 2 a preset without renamed_from is also known by its name without the at sign`() {
        // Orca derives the old name (alias + text after the @) for presets with an @ and no renamed_from
        val ref = assertNotNull(lookup.find(LibraryKind.Process, "0.20mm Standard Voron"))
        assertEquals("0.20mm Standard @Voron", ref.name)
        assertNull(lookup.find(LibraryKind.Machine, "0.20mm Standard Voron"), "kind matters")
    }

    @Test
    fun `step 3 Generic names fall back to Generic material System`() {
        val tpu = LibraryRef(LibraryKind.Filament, "OrcaFilamentLibrary", "Generic TPU @System")
        assertEquals(tpu, lookup.find(LibraryKind.Filament, "Voron Generic TPU"))
        assertEquals(tpu, lookup.find(LibraryKind.Filament, "Generic TPU @Some Printer"))
        assertEquals(tpu, lookup.find(LibraryKind.Filament, "My_Generic TPU"))
        assertNull(lookup.find(LibraryKind.Filament, "Voron Generic Unobtainium"))
        assertNull(lookup.find(LibraryKind.Filament, "Nothing like it"))
    }
}
