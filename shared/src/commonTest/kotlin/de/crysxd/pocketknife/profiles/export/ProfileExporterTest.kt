package de.crysxd.pocketknife.profiles.export

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.profiles.importer.ImportSelection
import de.crysxd.pocketknife.profiles.importer.ProfileImporter
import de.crysxd.pocketknife.profiles.importer.fixture
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.ProfileFile
import de.crysxd.pocketknife.profiles.store.ProfileRepositoryCore
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.openZip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** App settings AC7: the export writes Orca's user-preset bundle and the importer reads the same profiles back. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileExporterTest {
    private val dispatcher = UnconfinedTestDispatcher()

    private fun exporterOf(repos: Repos) = ProfileExporter(
        printers = repos.printers,
        filaments = repos.filaments,
        prints = repos.prints,
        clock = { 1234L },
        io = dispatcher,
    )

    private fun importerOf(repos: Repos) = ProfileImporter(
        library = sharedTestLibrary,
        printers = repos.printers,
        filaments = repos.filaments,
        prints = repos.prints,
        io = dispatcher,
    )

    private fun entries(path: String): Map<String, String> {
        val zip = FileSystem.SYSTEM.openZip(path.toPath())
        return zip.listRecursively("/".toPath()).filter { zip.metadata(it).isRegularFile }.associate {
            it.toString().removePrefix("/") to zip.read(it) { readUtf8() }
        }
    }

    private suspend fun filesOf(core: ProfileRepositoryCore): Map<String, ProfileFile> =
        ProfileExporter.exportable(core.files().getOrThrow()).associateBy { it.name }

    @Test
    fun `AC7 bundle has Orca's folders and bundle_structure and inherits diffs`() = runTest(dispatcher) {
        val source = Repos(io = dispatcher)
        val plan = importerOf(source).read(fixture("Voron 2.4.orca_printer")).getOrThrow()
        importerOf(source).store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        val path = exporterOf(source).export(
            kinds = setOf(LibraryKind.Machine, LibraryKind.Filament, LibraryKind.Process),
            dir = TestFiles.newDir(),
            fileName = "Future Factory Mobile Slicer profiles.zip",
        ).getOrThrow()
        assertTrue(path.endsWith("/Future Factory Mobile Slicer profiles.zip"))
        val zip = entries(path)
        assertTrue("bundle_structure.json" in zip)
        assertEquals(1, zip.keys.count { it.startsWith("printer/") })
        assertTrue(zip.keys.count { it.startsWith("filament/") } >= 1)
        assertTrue(zip.keys.count { it.startsWith("process/") } >= 1)
        val structure = Json.parseToJsonElement(zip.getValue("bundle_structure.json")).jsonObject
        assertEquals("printer config bundle", structure.getValue("bundle_type").jsonPrimitive.content)
        assertEquals(1, (structure.getValue("printer_config") as JsonArray).size)
        val printer = Json.parseToJsonElement(zip.getValue("printer/Voron 2.4.json")).jsonObject
        assertEquals("Voron 2.4 300 0.4 nozzle", printer.getValue("inherits").jsonPrimitive.content)
        assertEquals("User", printer.getValue("from").jsonPrimitive.content)
        assertTrue(printer.size < 60, "a diff, not the full config: ${printer.size} keys")
        // A vector value is an array of element strings, a scalar a string.
        assertTrue(printer.values.any { it is JsonArray })
    }

    @Test
    fun `AC7 export then import gives the same profiles`() = runTest(dispatcher) {
        val source = Repos(io = dispatcher)
        val plan = importerOf(source).read(fixture("Voron 2.4.orca_printer")).getOrThrow()
        importerOf(source).store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        // A custom printer and a renamed one with a nozzle / plate change, so every path of the exporter is used.
        val custom = source.printers.createCustom().getOrThrow()
        source.printers.update(custom.id, ProfileChange.plate("Textured PEI Plate")).getOrThrow()
        val path = exporterOf(source).export(
            kinds = setOf(LibraryKind.Machine, LibraryKind.Filament, LibraryKind.Process),
            dir = TestFiles.newDir(),
            fileName = "Future Factory Mobile Slicer profiles.zip",
        ).getOrThrow()

        val target = Repos(io = dispatcher)
        val back = importerOf(target).read(path).getOrThrow()
        importerOf(target).store(back, ImportSelection.defaultFor(back)).getOrThrow()

        for ((label, pair) in listOf(
            "printers" to (source.printers.core to target.printers.core),
            "filaments" to (source.filaments.core to target.filaments.core),
            "prints" to (source.prints.core to target.prints.core),
        )) {
            val a = filesOf(pair.first)
            val b = filesOf(pair.second)
            assertEquals(a.keys, b.keys, "$label names")
            assertTrue(a.isNotEmpty(), "$label exported something")
            for ((name, file) in a) {
                val other = b.getValue(name)
                assertEquals(file.base, other.base, "$label $name base")
                // The default plate travels as `default_bed_type`; the importer keeps it in the values too, the source as a field.
                // Orca's bookkeeping keys (the preset's own name) are not values; the importer drops them.
                val ignored = setOf("default_bed_type", "curr_bed_type", "printer_settings_id", "filament_settings_id", "print_settings_id")
                val x = file.currentConfig() - ignored
                val y = other.currentConfig() - ignored
                val diff = (x.keys + y.keys).filter { x[it] != y[it] }.associateWith { "${x[it]} -> ${y[it]}" }
                assertEquals(emptyMap(), diff, "$label $name values")
                assertEquals(file.defaultPlate, other.defaultPlate, "$label $name plate")
            }
        }
    }

    @Test
    fun `AC7 kinds that are not selected are left out`() = runTest(dispatcher) {
        val source = Repos(io = dispatcher)
        val plan = importerOf(source).read(fixture("Voron 2.4.orca_printer")).getOrThrow()
        importerOf(source).store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        val path = exporterOf(source).export(kinds = setOf(LibraryKind.Filament), dir = TestFiles.newDir(), fileName = "x.zip").getOrThrow()
        val zip = entries(path)
        assertTrue(zip.keys.none { it.startsWith("printer/") || it.startsWith("process/") })
        assertTrue(zip.keys.any { it.startsWith("filament/") })
    }

    @Test
    fun `AC6 library profiles without changes are not counted`() = runTest(dispatcher) {
        val repos = Repos(io = dispatcher)
        repos.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow()
        assertEquals(0, exporterOf(repos).counts().getOrThrow().total)
        repos.printers.createCustom().getOrThrow()
        assertEquals(1, exporterOf(repos).counts().getOrThrow().printers)
        Files.deleteRecursively(repos.root)
    }
}
