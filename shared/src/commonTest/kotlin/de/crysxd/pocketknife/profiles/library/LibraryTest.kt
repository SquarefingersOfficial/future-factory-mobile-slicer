package de.crysxd.pocketknife.profiles.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LibraryTest {
    @Test
    fun `AC1 printer browse reads only manifest and printers json`() {
        val assets = FakeAssets(FileLibraryAssets(realLibraryDir))
        val library = Library(assets)
        val index = library.printers().getOrThrow()
        assertEquals(setOf("manifest.json", "printers.json"), assets.reads.toSet())
        assertFalse("pack.jsonl" in assets.reads)
        val variant = assertNotNull(index.findVariant("BBL", "Bambu Lab P2S 0.4 nozzle"))
        assertEquals("0.4", variant.nozzle)
        assertEquals("Textured PEI Plate", variant.defaultPlate)
        assertEquals(256.0, variant.bed.maxHeight)
        assertTrue(variant.plates.isNotEmpty())
        assertTrue(variant.flavor.isNotEmpty())
        assertEquals(4, variant.bed.area.size)
    }

    @Test
    fun `AC1 table lookup by library ref finds variant record`() {
        val library = realLibrary()
        val record = library.presets().getOrThrow().indexOf(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle"))
        val variant = library.printers().getOrThrow().findVariant("BBL", "Bambu Lab P2S 0.4 nozzle")
        assertEquals(variant?.record, record)
    }

    @Test
    fun `resolving reads pack records by offset only for the chain`() {
        val assets = FakeAssets(FileLibraryAssets(realLibraryDir))
        val library = Library(assets)
        library.resolve(LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")).getOrThrow()
        val packReads = assets.reads.count { it == "pack.jsonl" }
        assertTrue(packReads in 1..10, "chain records only, got $packReads")
        assertFalse("printers.json" in assets.reads)
        assertFalse("compat.json" in assets.reads)
    }

    @Test
    fun `missing library file gives unavailable and no crash`() {
        val library = Library(FakeAssets(FileLibraryAssets(realLibraryDir), missing = setOf("presets.json")))
        assertTrue(library.printers().isSuccess, "printer browse does not need presets.json")
        val result = library.resolve(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle"))
        assertIs<LibraryUnavailableException>(result.exceptionOrNull())
    }

    @Test
    fun `missing manifest makes every accessor fail`() {
        val library = Library(FakeAssets(FileLibraryAssets(realLibraryDir), missing = setOf("manifest.json")))
        assertIs<LibraryUnavailableException>(library.manifest().exceptionOrNull())
        assertIs<LibraryUnavailableException>(library.printers().exceptionOrNull())
        assertIs<LibraryUnavailableException>(library.compat().exceptionOrNull())
        assertTrue(library.resolve(LibraryRef(LibraryKind.Machine, "BBL", "x")).isFailure)
    }

    @Test
    fun `format version mismatch is unavailable`() {
        val library = Library(
            FakeAssets(
                FileLibraryAssets(realLibraryDir),
                replaced = mapOf("manifest.json" to """{"format":99,"orca":"9","sourceTreeSha256":"x"}"""),
            ),
        )
        assertIs<LibraryUnavailableException>(library.printers().exceptionOrNull())
    }

    @Test
    fun `corrupt library file is unavailable not a crash`() {
        val library = Library(FakeAssets(FileLibraryAssets(realLibraryDir), replaced = mapOf("presets.json" to "{ not json")))
        assertIs<LibraryUnavailableException>(library.presets().exceptionOrNull())
        assertIs<LibraryUnavailableException>(library.resolve(LibraryRef(LibraryKind.Machine, "BBL", "x")).exceptionOrNull())
        assertTrue(library.printers().isSuccess)
    }

    @Test
    fun `manifest exposes the library version`() {
        val manifest = realLibrary().manifest().getOrThrow()
        assertEquals(Library.FORMAT_VERSION, manifest.format)
        assertTrue(manifest.version.length == 64)
    }

    @Test
    fun `every Snapmaker U1 variant homes and starts inside the travel range`() {
        val library = realLibrary()
        val names = listOf("0.2", "0.4", "0.4+0.6", "0.6", "0.8").map { "Snapmaker U1 ($it nozzle)" }
        val configs = names.associateWith { library.resolve(LibraryRef(LibraryKind.Machine, "Snapmaker", it)).getOrThrow() }
        for ((name, config) in configs) {
            val start = config.getValue("machine_start_gcode")
            assertTrue("G28 X Y" in start && "G28 Z" in start, "$name does not home")
            assertFalse("purge initial tool" in start, "$name has the generic tool changer purge (X0 / X300)")
            assertTrue("SM_PRINT_PREEXTRUDE_FILAMENT" in config.getValue("change_filament_gcode"), "$name has no tool change G-code")
        }
        assertEquals("0.4,0.4,0.6,0.6", configs.getValue("Snapmaker U1 (0.4+0.6 nozzle)")["nozzle_diameter"])
    }
}
