package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.AtomicProfileFileWriter
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.ProfileFileWriter
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Profile import, shared part (profile-import spec AC2 to AC8, AC11, AC12) on real Orca 2.3 exports. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileImportTest {
    private val dispatcher = UnconfinedTestDispatcher()

    private class Harness(dispatcher: TestDispatcher, writer: ProfileFileWriter = AtomicProfileFileWriter, limits: ImportLimits = ImportLimits()) {
        val repos = Repos(library = sharedTestLibrary, io = dispatcher, writer = writer)
        val importer = ProfileImporter(
            library = sharedTestLibrary,
            printers = repos.printers,
            filaments = repos.filaments,
            prints = repos.prints,
            io = dispatcher,
            limits = limits,
        )

        suspend fun plan(path: String): ImportPlan = importer.read(path).getOrThrow()
        suspend fun failure(path: String): ImportError = (importer.read(path).exceptionOrNull() as ImportFailure).error
        suspend fun importAll(path: String): ImportResult {
            val plan = plan(path)
            return importer.store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        }
    }

    private fun harness(writer: ProfileFileWriter = AtomicProfileFileWriter, limits: ImportLimits = ImportLimits()) =
        Harness(dispatcher = dispatcher, writer = writer, limits = limits)

    private val voronBundle = "Voron 2.4.orca_printer"
    private val voronPrinter = LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 300 0.4 nozzle")
    private val voronStandard = LibraryRef(LibraryKind.Process, "Voron", "0.20mm Standard @Voron")
    private val genericTpu = LibraryRef(LibraryKind.Filament, "OrcaFilamentLibrary", "Generic TPU @System")

    @Test
    fun `AC2 a printer that inherits a library printer keeps only the values that differ from it`() = runTest(dispatcher) {
        val plan = harness().plan(fixture(voronBundle))
        val printer = plan.printers.rows.single()
        assertEquals("Voron 2.4", printer.name)
        assertEquals(voronPrinter, printer.parent)
        assertEquals(ImportStatus.Importable, printer.status)
        val base = sharedTestLibrary.resolve(voronPrinter).getOrThrow()
        assertTrue(printer.values.isNotEmpty() && printer.values.size < 40, "157 keys exported, diff has ${printer.values.size}")
        for ((key, value) in printer.values) assertNotEquals(base[key], value, "override $key equals the library value")
        assertEquals(base + printer.values, printer.resolved)
    }

    @Test
    fun `AC2 a diff process is stored on its library parent and a custom root with the full values`() = runTest(dispatcher) {
        val plan = harness().plan(fixture(voronBundle))
        val normal = plan.prints.rows.first { it.name == "Voron 2.4 @ Normal 0.4mm" }
        assertEquals(voronStandard, normal.parent)
        assertEquals("0.28", normal.values["layer_height"])
        assertTrue(normal.values.size < 60)
        val parts = plan.prints.rows.first { it.name == "Voron Parts" }
        assertNull(parts.parent)
        assertEquals("", parts.inherits)
        assertTrue(parts.values.size > 300, "kind defaults + file values: ${parts.values.size}")
        assertEquals(parts.values, parts.resolved)
    }

    @Test
    fun `AC2 stored profiles are library based with overrides or custom with values`() = runTest(dispatcher) {
        val h = harness()
        val result = h.importAll(fixture(voronBundle))
        assertEquals(1 + 15 + 5, result.profiles.size)
        val printer = h.repos.printers.profiles.value.single()
        assertEquals(voronPrinter, printer.base)
        assertEquals("Voron 2.4", printer.name)
        assertTrue(printer.overrideCount > 0)
        assertEquals(printer.id, h.repos.printers.activeId.value, "first printer becomes active when there was none")
        val normal = h.repos.prints.profiles.value.first { it.name == "Voron 2.4 @ Normal 0.4mm" }
        assertEquals(voronStandard, normal.base)
        assertEquals("0.28", h.repos.prints.resolve(normal.id).getOrThrow().values["layer_height"])
        val custom = h.repos.filaments.profiles.value.first { it.name == "Redline ABS" }
        assertTrue(custom.isCustom)
        assertEquals("ABS", h.repos.filaments.resolve(custom.id).getOrThrow().values["filament_type"]?.trim('"'))
    }

    @Test
    fun `AC3 a preset whose parent is not in the library is skipped with a warning the others import`() = runTest(dispatcher) {
        val h = harness()
        val printer = presetJson(name = "My Printer", kindKey = "printer_settings_id", inherits = "No Such Printer 0.4 nozzle")
        val filament = presetJson(name = "My PLA", kindKey = "filament_settings_id", inherits = "")
        val process = presetJson(name = "My Quality", inherits = "No Such Process")
        val path = tempFile("mix.zip", zipOfText("printer/p.json" to printer, "filament/f.json" to filament, "process/q.json" to process))
        val plan = h.plan(path)
        assertEquals(ImportStatus.MissingParent("No Such Printer 0.4 nozzle"), plan.printers.rows.single().status)
        assertEquals(ImportStatus.MissingParent("No Such Process"), plan.prints.rows.single().status)
        assertEquals(ImportStatus.Importable, plan.filaments.rows.single().status, "empty inherits is a custom root")
        assertFalse(plan.printers.rows.single().selectable)
        assertEquals(setOf(plan.filaments.rows.single().id), ImportSelection.defaultFor(plan).ids)
        // Even when every id is ticked, a skipped row stores nothing (filaments import without their printer)
        h.importer.store(plan, ImportSelection(ids = plan.rows.map { it.id }.toSet())).getOrThrow()
        assertEquals(emptyList(), h.repos.printers.profiles.value)
        assertEquals(emptyList(), h.repos.prints.profiles.value)
        assertEquals(listOf("My PLA"), h.repos.filaments.profiles.value.map { it.name })
    }

    @Test
    fun `AC3 a file with only skipped presets is still a bundle`() = runTest(dispatcher) {
        val plan = harness().plan(tempFile("one.json", presetJson(name = "Orphan", inherits = "Nothing")))
        assertIs<ImportStatus.MissingParent>(plan.prints.rows.single().status)
        assertEquals(emptySet(), ImportSelection.defaultFor(plan).ids)
    }

    @Test
    fun `AC4 keys the library lacks are listed once renamed keys are carried under the new key`() = runTest(dispatcher) {
        val h = harness()
        val skipped = mutableSetOf<String>()
        for (name in listOf(voronBundle, "Satsuma 180 0.4 nozzle.orca_printer", "Bambu Lab A1 mini 0.2 nozzle.orca_printer", "Elegoo Centauri Carbon 2.orca_printer", "Filament presets.zip")) {
            val plan = h.plan(fixture(name))
            assertEquals(plan.skippedKeys.sorted(), plan.skippedKeys, "sorted")
            assertEquals(plan.skippedKeys.distinct(), plan.skippedKeys, "de-duplicated")
            skipped += plan.skippedKeys
        }
        val expected = listOf(
            "bed_temperature_difference", "filament_load_time", "filament_unload_time", "lattice_angle_1", "lattice_angle_2",
            "overhang_speed_classic", "silent_mode", "tree_support_adaptive_layer_height",
        )
        assertEquals(expected, skipped.sorted())
        // wall_filament / sparse_infill_filament / solid_infill_filament / rotate_solid_infill_direction are renamed, not lost
        val parts = h.plan(fixture(voronBundle)).prints.rows.first { it.name == "Voron Parts" }
        for (old in listOf("wall_filament", "sparse_infill_filament", "solid_infill_filament", "rotate_solid_infill_direction")) {
            assertFalse(old in parts.values, "$old is gone")
            assertFalse(old in h.plan(fixture(voronBundle)).skippedKeys)
        }
        for (new in listOf("outer_wall_filament_id", "sparse_infill_filament_id", "internal_solid_filament_id", "solid_infill_rotate_template")) {
            assertTrue(new in parts.values, "$new is carried")
        }
        assertEquals("0", parts.values["outer_wall_filament_id"], "legacy default 1 means inherit (0)")
    }

    @Test
    fun `AC4 a skipped list is per file and empty keys are not reported`() = runTest(dispatcher) {
        val plan = harness().plan(tempFile("f.json", presetJson(name = "X", extra = listOf("\"silent_mode\": \"1\"", "\"made_up_key\": \"7\"", "\"layer_height\": \"0.3\""))))
        assertEquals(listOf("made_up_key", "silent_mode"), plan.skippedKeys)
        assertEquals("0.3", plan.prints.rows.single().values["layer_height"])
    }

    @Test
    fun `AC5 a name that exists is a conflict Keep both adds a numbered copy`() = runTest(dispatcher) {
        val h = harness()
        val existing = h.repos.printers.createFromLibrary(voronPrinter).getOrThrow()
        h.repos.printers.update(existing.id, ProfileChange.rename("Voron 2.4")).getOrThrow()
        val plan = h.plan(fixture(voronBundle))
        val row = plan.printers.rows.single()
        assertEquals(ImportStatus.Conflict(existing.id), row.status)
        assertEquals("Voron 2.4 (2)", row.storedName)
        assertTrue(row.selectedByDefault)
        h.importer.store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        assertEquals(listOf("Voron 2.4", "Voron 2.4 (2)"), h.repos.printers.profiles.value.map { it.name })
    }

    @Test
    fun `AC5 Replace keeps the existing id and overwrites the values`() = runTest(dispatcher) {
        val h = harness()
        val existing = h.repos.printers.createFromLibrary(voronPrinter).getOrThrow()
        h.repos.printers.update(existing.id, ProfileChange.rename("Voron 2.4")).getOrThrow()
        val before = h.repos.printers.resolve(existing.id).getOrThrow().values
        val plan = h.plan(fixture(voronBundle))
        val row = plan.printers.rows.single()
        h.importer.store(plan, ImportSelection(ids = setOf(row.id), replace = setOf(row.id))).getOrThrow()
        val printers = h.repos.printers.profiles.value
        assertEquals(listOf(existing.id), printers.map { it.id })
        assertEquals("Voron 2.4", printers.single().name)
        val after = h.repos.printers.resolve(existing.id).getOrThrow().values
        assertNotEquals(before, after)
        assertEquals(row.resolved, after)
    }

    @Test
    fun `AC5 a name equal to a library preset is no conflict`() = runTest(dispatcher) {
        val plan = harness().plan(tempFile("g.json", presetJson(name = "Generic PLA @System", kindKey = "filament_settings_id")))
        assertEquals(ImportStatus.Importable, plan.filaments.rows.single().status)
        assertEquals("Generic PLA @System", plan.filaments.rows.single().storedName)
    }

    @Test
    fun `AC6 imported presets show for the imported printer through the normal compat rules`() = runTest(dispatcher) {
        val h = harness()
        h.importAll(fixture(voronBundle))
        val printerId = h.repos.printers.profiles.value.single().id
        val compatPrints = h.repos.prints.compatibleLibraryRefs(printerId).getOrThrow().toSet()
        val compatFilaments = h.repos.filaments.compatibleLibraryRefs(printerId).getOrThrow().toSet()
        for (profile in h.repos.prints.profiles.value) assertTrue(profile.base == null || profile.base in compatPrints, "${profile.name} is offered")
        for (profile in h.repos.filaments.profiles.value) assertTrue(profile.base == null || profile.base in compatFilaments, "${profile.name} is offered")
        assertTrue(h.repos.prints.profiles.value.any { it.base == voronStandard })
        assertTrue(h.repos.filaments.profiles.value.any { it.base == genericTpu })
    }

    @Test
    fun `AC7 unreadable and unsupported files give an error and store nothing`() = runTest(dispatcher) {
        val h = harness()
        assertEquals(ImportError.CantRead, h.failure(tempFile("x.orca_printer", "PK\u0003\u0004 this is not a zip")))
        assertEquals(ImportError.CantRead, h.failure(tempFile("x.json", "{ broken")))
        assertEquals(ImportError.CantRead, h.failure(tempFile("x.json", byteArrayOf(0x7B, 0xFF.toByte(), 0xFE.toByte(), 0x7D))))
        assertEquals(ImportError.CantRead, h.failure(tempFile("x.zip", ByteArray(0))))
        assertEquals(ImportError.CantRead, h.failure(tempFile("x.ini", "[print]\nlayer_height = 0.2\n")))
        assertEquals(ImportError.CantRead, h.failure(tempFile("x.json", "[1, 2]")))
        assertEquals(ImportError.CantRead, h.failure(TestFiles.newDir() + "/missing.json"))
        assertEquals(emptyList(), h.repos.printers.profiles.value + h.repos.filaments.profiles.value + h.repos.prints.profiles.value)
    }

    @Test
    fun `AC7 a file without a usable preset is not a profile bundle`() = runTest(dispatcher) {
        val h = harness()
        assertEquals(ImportError.NotABundle, h.failure(tempFile("x.json", "{\"hello\": \"world\"}")))
        assertEquals(ImportError.NotABundle, h.failure(tempFile("x.zip", zipOfText("bundle_structure.json" to "{}", "readme.txt" to "hi"))))
        assertEquals(ImportError.NotABundle, h.failure(tempFile("x.zip", zipOf(emptyList()))))
        // a preset type without a parsable version is skipped like Orca does
        val badVersion = presetJson(name = "V", version = "not a version")
        assertEquals(ImportError.NotABundle, h.failure(tempFile("x.json", badVersion)))
        // no preset type key
        assertEquals(ImportError.NotABundle, h.failure(tempFile("x.json", "{\"name\": \"A\", \"version\": \"1.0.0.0\", \"layer_height\": \"0.2\"}")))
    }

    @Test
    fun `AC7 a file over the size limit is too big so is a zip with too many entries`() = runTest(dispatcher) {
        assertEquals(ImportError.TooBig, harness(limits = ImportLimits(maxFileBytes = 1000)).failure(fixture(voronBundle)))
        assertEquals(ImportError.TooBig, harness(limits = ImportLimits(maxEntries = 5)).failure(fixture(voronBundle)))
        assertEquals(ImportError.TooBig, harness(limits = ImportLimits(maxTotalBytes = 10_000)).failure(fixture(voronBundle)))
        // a single huge entry is skipped, the rest stays usable
        val plan = harness(limits = ImportLimits(maxEntryBytes = 5000)).plan(fixture(voronBundle))
        assertTrue(plan.unreadableEntries > 0)
    }

    @Test
    fun `AC7 broken entries are skipped bundle internals and bed assets are ignored`() = runTest(dispatcher) {
        val good = presetJson(name = "Good", kindKey = "filament_settings_id")
        val path = tempFile(
            "mixed.orca_printer",
            zipOf(
                listOf(
                    "folder/" to ByteArray(0),
                    "filament/good.json" to good.encodeToByteArray(),
                    "filament/broken.json" to "{ nope".encodeToByteArray(),
                    "filament/latin1.json" to byteArrayOf(0x7B, 0xE9.toByte(), 0x7D),
                    "bundle_structure.json" to "{\"version\": \"1.0.0.0\"}".encodeToByteArray(),
                    "bed/0/bed.json" to presetJson(name = "Bed", kindKey = "filament_settings_id").encodeToByteArray(),
                    "__MACOSX/filament/._good.json" to good.encodeToByteArray(),
                ),
            ),
        )
        val plan = harness().plan(path)
        assertEquals(listOf("Good"), plan.rows.map { it.name })
        assertEquals(2, plan.unreadableEntries)
    }

    @Test
    fun `AC8 a failing write rolls everything back in every repository`() = runTest(dispatcher) {
        // Voron bundle: 1 printer + 15 filaments + 5 processes = 21 writes. Fail one write in each of the three stages (1st, 10th, 18th).
        for (failAt in listOf(1, 10, 18)) {
            var writes = 0
            val h = harness(writer = ProfileFileWriter { path, text ->
                if (++writes == failAt) throw IllegalStateException("disk full")
                AtomicProfileFileWriter.write(path, text)
            })
            val plan = h.plan(fixture(voronBundle))
            assertTrue(h.importer.store(plan, ImportSelection.defaultFor(plan)).isFailure, "write $failAt fails the import")
            assertEquals(emptyList(), h.repos.printers.profiles.value, "printers, failing at $failAt")
            assertEquals(emptyList(), h.repos.filaments.profiles.value, "filaments, failing at $failAt")
            assertEquals(emptyList(), h.repos.prints.profiles.value, "prints, failing at $failAt")
            assertEquals(null, h.repos.printers.activeId.value)
            for (sub in listOf("printers", "filaments", "prints")) {
                assertEquals(emptyList(), Files.list("${h.repos.root}/profiles/$sub"), "no files left in $sub")
            }
        }
    }

    @Test
    fun `AC8 a failed import brings a replaced profile back as it was`() = runTest(dispatcher) {
        var writes = 0
        var failAt = Int.MAX_VALUE
        val h = harness(writer = ProfileFileWriter { path, text ->
            if (++writes == failAt) throw IllegalStateException("disk full")
            AtomicProfileFileWriter.write(path, text)
        })
        val existing = h.repos.printers.createFromLibrary(voronPrinter).getOrThrow()
        h.repos.printers.update(existing.id, ProfileChange.rename("Voron 2.4")).getOrThrow()
        val before = h.repos.printers.resolve(existing.id).getOrThrow().values
        val diskBefore = Files.readText("${h.repos.printerDir()}/${existing.id}.json")
        val plan = h.plan(fixture(voronBundle))
        val printerRow = plan.printers.rows.single()
        failAt = writes + 1 + 3 // the printer replace, then the third filament
        val selection = ImportSelection(ids = plan.rows.map { it.id }.toSet(), replace = setOf(printerRow.id))
        assertTrue(h.importer.store(plan, selection).isFailure)
        assertEquals(before, h.repos.printers.resolve(existing.id).getOrThrow().values)
        assertEquals(diskBefore, Files.readText("${h.repos.printerDir()}/${existing.id}.json"))
        assertEquals(emptyList(), h.repos.filaments.profiles.value)
        assertEquals(emptyList(), h.repos.prints.profiles.value)
    }

    @Test
    fun `AC11 a system printer in a printer bundle that the library has is a library based row stored like Add printer`() = runTest(dispatcher) {
        val h = harness()
        val ref = LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab A1 mini 0.2 nozzle")
        val plan = h.plan(fixture("Bambu Lab A1 mini 0.2 nozzle.orca_printer"))
        val row = plan.printers.rows.single()
        assertEquals("Bambu Lab A1 mini", row.name)
        assertEquals(ref, row.parent)
        assertTrue(row.libraryPrinter)
        assertTrue(row.selectable)
        assertTrue(row.selectedByDefault)
        assertEquals(15, plan.filaments.rows.size)
        assertEquals(1, plan.prints.rows.size)
        h.importer.store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        val stored = h.repos.printers.profiles.value.single()
        assertEquals(ref, stored.base)
        assertEquals(0, stored.overrideCount)
        assertEquals(15, h.repos.filaments.profiles.value.size)
        // Same result as picking it in Add printer.
        val picked = h.repos.printers.createFromLibrary(ref).getOrThrow()
        assertEquals(picked.defaultPlate, stored.defaultPlate)
        assertEquals("Bambu Lab A1 mini", stored.name)
        // Second read: the user has it, row disabled.
        val again = h.plan(fixture("Bambu Lab A1 mini 0.2 nozzle.orca_printer")).printers.rows.single()
        assertTrue(again.status is ImportStatus.AlreadyAdded)
        assertFalse(again.selectable)
    }

    @Test
    fun `AC11 every nozzle variant of a library printer in the files is one row per model with the 0_4 variant`() = runTest(dispatcher) {
        val h = harness()
        val paths = listOf("0.2", "0.4", "0.6").map { size ->
            tempFile("a1-$size.json", presetJson(name = "Bambu Lab A1 mini $size nozzle", kindKey = "printer_settings_id", inherits = "", from = "System"))
        } + tempFile("p2s.json", presetJson(name = "Bambu Lab X1 Carbon 0.6 nozzle", kindKey = "printer_settings_id", inherits = "", from = "System"))
        val plan = h.importer.read(paths).getOrThrow()
        assertEquals(listOf("Bambu Lab A1 mini", "Bambu Lab X1 Carbon"), plan.printers.rows.map { it.name })
        assertEquals("Bambu Lab A1 mini 0.4 nozzle", plan.printers.rows[0].parent?.name)
        assertEquals("Bambu Lab X1 Carbon 0.6 nozzle", plan.printers.rows[1].parent?.name)
        h.importer.store(plan, ImportSelection.defaultFor(plan)).getOrThrow()
        assertEquals(2, h.repos.printers.profiles.value.size)
        // print-settings AC2b: like Add printer, each printer brings its library print profiles (A1 mini 0.4 has a dozen).
        val a1 = h.repos.printers.profiles.value.first { it.name == "Bambu Lab A1 mini" }
        val a1Prints = h.repos.prints.compatibleLibraryRefs(a1.id).getOrThrow()
        assertTrue(a1Prints.size > 5)
        assertTrue(h.repos.prints.profiles.value.mapNotNull { it.base }.containsAll(a1Prints))
        // The user has an A1 mini (any nozzle): Already added.
        val again = h.importer.read(paths).getOrThrow().printers.rows
        assertTrue(again.all { it.status is ImportStatus.AlreadyAdded })
    }

    @Test
    fun `print-settings AC2b an imported custom printer brings no library print profiles`() = runTest(dispatcher) {
        val h = harness()
        val printer = presetJson(name = "Voron 0.2", kindKey = "printer_settings_id", inherits = "")
        h.importAll(tempFile("v0.json", printer))
        assertEquals(1, h.repos.printers.profiles.value.size)
        assertEquals(emptyList(), h.repos.prints.profiles.value, "Orca shows only user presets for a printer without a library base")
    }

    @Test
    fun `AC11 a library printer the user added in Add printer makes the row Already added`() = runTest(dispatcher) {
        val h = harness()
        h.repos.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab A1 mini 0.2 nozzle")).getOrThrow()
        val row = h.plan(fixture("Bambu Lab A1 mini 0.2 nozzle.orca_printer")).printers.rows.single()
        assertTrue(row.status is ImportStatus.AlreadyAdded)
        assertFalse(row.selectable)
        assertFalse(row.selectedByDefault)
    }

    @Test
    fun `AC11 a system printer the library does not have is imported like a custom printer`() = runTest(dispatcher) {
        val printer = presetJson(name = "Vendor Thing 9000", kindKey = "printer_settings_id", inherits = "", from = "System")
        val plan = harness().plan(tempFile("sys.json", printer))
        val row = plan.printers.rows.single()
        assertNull(row.parent)
        assertTrue(row.selectable)
    }

    private val centauriCarbon = LibraryRef(LibraryKind.Machine, "Elegoo", "Elegoo Centauri Carbon 0.4 nozzle")

    private fun centauriFile(vararg extra: String) = tempFile(
        "centauri.json",
        presetJson(name = "Centauri tuned", kindKey = "printer_settings_id", inherits = centauriCarbon.name, extra = listOf("\"disable_m73\": \"1\"") + extra),
    )

    @Test
    fun `an imported printer opens with the plate Orca stores as a legacy number`() = runTest(dispatcher) {
        assertEquals("4", sharedTestLibrary.resolve(centauriCarbon).getOrThrow()["default_bed_type"], "the library preset uses the number")
        val inherited = harness()
        inherited.importAll(centauriFile())
        val printer = inherited.repos.printers.profiles.value.single()
        assertEquals(centauriCarbon, printer.base)
        assertEquals("Textured PEI Plate", printer.defaultPlate)
        val own = harness()
        own.importAll(centauriFile("\"default_bed_type\": \"3\""))
        assertEquals("High Temp Plate", own.repos.printers.profiles.value.single().defaultPlate, "the preset's own number wins")
    }

    @Test
    fun `an imported printer without a default plate takes the library variant's or Orca's fallback`() = runTest(dispatcher) {
        val h = harness()
        h.importAll(fixture(voronBundle))
        assertEquals(h.repos.printers.defaultPlateOf(voronPrinter), assertNotNull(h.repos.printers.profiles.value.single().defaultPlate))
        val custom = harness()
        custom.importAll(tempFile("v0.json", presetJson(name = "Voron 0.2", kindKey = "printer_settings_id", inherits = "")))
        assertEquals("High Temp Plate", custom.repos.printers.profiles.value.single().defaultPlate)
    }

    @Test
    fun `a printer stored without a default plate gets it on load`() = runTest(dispatcher) {
        val h = harness()
        h.importAll(centauriFile())
        val dir = h.repos.printerDir()
        val path = FileSystem.SYSTEM.list(dir.toPath()).single { it.name.endsWith(".json") }
        val text = FileSystem.SYSTEM.read(path) { readUtf8() }
        val old = text.replace(Regex("\"defaultPlate\"\\s*:\\s*\"[^\"]*\""), "\"defaultPlate\": null")
        assertNotEquals(text, old)
        FileSystem.SYSTEM.write(path) { writeUtf8(old) }
        val reopened = Repos(root = h.repos.root, library = sharedTestLibrary, io = dispatcher)
        reopened.printers.load().getOrThrow()
        assertEquals("Textured PEI Plate", reopened.printers.profiles.value.single().defaultPlate)
        assertTrue("Textured PEI Plate" in FileSystem.SYSTEM.read(path) { readUtf8() }.substringAfter("\"defaultPlate\"").take(30), "written back")
    }

    @Test
    fun `a printer that turns on multiple bed types offers the plates of its library variant`() = runTest(dispatcher) {
        val off = harness()
        off.importAll(centauriFile())
        assertEquals(emptyList(), off.repos.printers.platesOf(off.repos.printers.profiles.value.single().id))
        val on = harness()
        on.importAll(centauriFile("\"support_multi_bed_types\": \"1\""))
        val plates = on.repos.printers.platesOf(on.repos.printers.profiles.value.single().id)
        assertTrue(plates.containsAll(listOf("High Temp Plate", "Textured PEI Plate")), plates.toString())
    }

    private fun bytesOf(path: String): ByteArray = FileSystem.SYSTEM.read(path.toPath()) { readByteArray() }

    @Test
    fun `AC13 two bundles that share presets are one plan with one row per shared preset`() = runTest(dispatcher) {
        val h = harness()
        val voron = h.plan(fixture(voronBundle))
        val satsuma = h.plan(fixture("Satsuma 180 0.4 nozzle.orca_printer"))
        val both = h.importer.read(listOf(fixture(voronBundle), fixture("Satsuma 180 0.4 nozzle.orca_printer"))).getOrThrow()
        assertEquals(2, both.printers.rows.size)
        val names = both.rows.map { it.kind to it.name }
        assertEquals(names.size, names.toSet().size, "no preset twice")
        val union = (voron.rows + satsuma.rows).map { it.kind to it.name }.toSet()
        assertEquals(union, names.toSet())
        assertEquals(emptyList(), both.ignoredDuplicates, "identical presets are not duplicates")
        assertEquals(0, both.unreadableFiles)
    }

    @Test
    fun `AC13 the same name with different values in two files keeps the first file`() = runTest(dispatcher) {
        val a = tempFile("a.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.3\"")))
        val b = tempFile("b.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.12\"")))
        val plan = harness().importer.read(listOf(a, b)).getOrThrow()
        val row = plan.prints.rows.single()
        assertEquals("0.3", row.resolved["layer_height"])
        assertEquals(listOf("Mine"), plan.ignoredDuplicates)
    }

    @Test
    fun `AC13 a zip of bundle files is read as all of them and macOS leftovers are ignored`() = runTest(dispatcher) {
        val h = harness()
        val zip = tempFile(
            "export.zip",
            zipOf(
                listOf(
                    "export/Voron 2.4.orca_printer" to bytesOf(fixture(voronBundle)),
                    "export/Satsuma 180 0.4 nozzle.orca_printer" to bytesOf(fixture("Satsuma 180 0.4 nozzle.orca_printer")),
                    "__MACOSX/export/._Voron 2.4.orca_printer" to ByteArray(20),
                ),
            ),
        )
        val viaZip = h.plan(zip)
        val direct = h.importer.read(listOf(fixture(voronBundle), fixture("Satsuma 180 0.4 nozzle.orca_printer"))).getOrThrow()
        assertEquals(direct.rows.map { it.kind to it.name }.toSet(), viaZip.rows.map { it.kind to it.name }.toSet())
        assertEquals(2, viaZip.printers.rows.size)
        assertEquals(0, viaZip.unreadableFiles)
    }

    @Test
    fun `AC13 one unreadable file among several is counted and the rest imports`() = runTest(dispatcher) {
        val h = harness()
        val bad = tempFile("bad.orca_printer", ByteArray(50) { 3 })
        val plan = h.importer.read(listOf(bad, fixture(voronBundle))).getOrThrow()
        assertEquals(1, plan.unreadableFiles)
        assertEquals(1, plan.printers.rows.size)
        val zipWithBad = tempFile("x.zip", zipOf(listOf("a.orca_printer" to ByteArray(30) { 1 }, "b.orca_printer" to bytesOf(fixture(voronBundle)))))
        assertEquals(1, h.plan(zipWithBad).unreadableFiles)
        val allBad = h.importer.read(listOf(bad, tempFile("bad2.orca_printer", ByteArray(0)))).exceptionOrNull() as ImportFailure
        assertEquals(ImportError.CantRead, allBad.error)
    }

    @Test
    fun `AC13 the caps apply to the whole batch`() = runTest(dispatcher) {
        val h = harness(limits = ImportLimits(maxBatchBytes = 40_000))
        val failure = h.importer.read(listOf(fixture(voronBundle), fixture("Satsuma 180 0.4 nozzle.orca_printer"))).exceptionOrNull() as ImportFailure
        assertEquals(ImportError.TooBig, failure.error)
        assertTrue(h.importer.read(listOf(fixture(voronBundle))).isSuccess)
    }

    @Test
    fun `AC12 importing the same bundle twice makes every row already imported`() = runTest(dispatcher) {
        val h = harness()
        h.importAll(fixture(voronBundle))
        val counts = listOf(h.repos.printers.profiles.value.size, h.repos.filaments.profiles.value.size, h.repos.prints.profiles.value.size)
        val second = h.plan(fixture(voronBundle))
        assertTrue(second.rows.isNotEmpty())
        for (row in second.rows) {
            assertIs<ImportStatus.AlreadyImported>(row.status, row.name)
            assertFalse(row.selectable)
            assertFalse(row.selectedByDefault)
        }
        assertEquals(emptySet(), ImportSelection.defaultFor(second).ids)
        h.importer.store(second, ImportSelection(ids = second.rows.map { it.id }.toSet())).getOrThrow()
        assertEquals(counts, listOf(h.repos.printers.profiles.value.size, h.repos.filaments.profiles.value.size, h.repos.prints.profiles.value.size))
    }

    @Test
    fun `AC12 same filaments from another printer bundle are already imported new ones are not`() = runTest(dispatcher) {
        val h = harness()
        h.importAll(fixture(voronBundle))
        val plan = h.plan(fixture("Satsuma 180 0.4 nozzle.orca_printer"))
        val byName = plan.filaments.rows.associateBy { it.name }
        assertIs<ImportStatus.AlreadyImported>(byName.getValue("Redline ABS").status)
        assertEquals(ImportStatus.Importable, byName.getValue("Formfutura EasyFil ePLA @Satsuma 180 0.4 nozzle").status)
        assertEquals(ImportStatus.Importable, plan.printers.rows.single().status)
    }

    @Test
    fun `same name with other values is a conflict not already imported`() = runTest(dispatcher) {
        val h = harness()
        h.importAll(tempFile("a.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.2\""))))
        val plan = h.plan(tempFile("b.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.3\""))))
        assertIs<ImportStatus.Conflict>(plan.prints.rows.single().status)
        val same = h.plan(tempFile("c.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.2\""))))
        assertIs<ImportStatus.AlreadyImported>(same.prints.rows.single().status)
    }

    @Test
    fun `a renamed Generic parent falls back to Generic material System`() = runTest(dispatcher) {
        val plan = harness().plan(fixture("Bambu Lab A1 mini 0.2 nozzle.orca_printer"))
        val flex = plan.filaments.rows.first { it.name == "FormFutura Python Flex 98A" }
        assertEquals("Voron Generic TPU", flex.inherits)
        assertEquals(genericTpu, flex.parent)
        assertEquals(ImportStatus.Importable, flex.status)
        assertTrue(flex.values.size < 60, "stored as a diff on Generic TPU")
    }

    @Test
    fun `a flat zip without manifest imports its filaments`() = runTest(dispatcher) {
        val plan = harness().plan(fixture("Filament presets.zip"))
        assertEquals(emptyList(), plan.printers.rows)
        assertEquals(emptyList(), plan.prints.rows)
        assertEquals(18, plan.filaments.rows.size)
        assertEquals(0, plan.unreadableEntries)
    }

    @Test
    fun `a single preset file and a filament bundle import`() = runTest(dispatcher) {
        val h = harness()
        val json = h.plan(fixture("Voron 2.4 @ Normal 0.4mm.json"))
        assertEquals("Voron 2.4 @ Normal 0.4mm", json.prints.rows.single().name)
        assertEquals(voronStandard, json.prints.rows.single().parent)
        assertEquals("Voron 2.4 @ Normal 0.4mm.json", json.fileName)
        val bundle = h.plan(fixture("Generic TPU.orca_filament"))
        assertEquals("FormFutura Python Flex 98A", bundle.filaments.rows.single().name)
        assertEquals(genericTpu, bundle.filaments.rows.single().parent)
    }

    @Test
    fun `the Elegoo bundle diffs a library printer and a library process`() = runTest(dispatcher) {
        val plan = harness().plan(fixture("Elegoo Centauri Carbon 2.orca_printer"))
        val printer = plan.printers.rows.single()
        assertEquals("Elegoo Centauri Carbon 2 0.2 nozzle", printer.parent?.name)
        val copy = plan.prints.rows.first { it.name.endsWith("- Copy") }
        assertEquals("0.10mm Standard @Elegoo CC2 0.2 nozzle", copy.parent?.name)
        assertEquals(1, plan.prints.rows.count { it.parent != null })
    }

    @Test
    fun `the custom root printer imports with defaults plus the file values and its nozzle`() = runTest(dispatcher) {
        val h = harness()
        val plan = h.plan(fixture("Satsuma 180 0.4 nozzle.orca_printer"))
        val printer = plan.printers.rows.single()
        assertNull(printer.parent)
        assertTrue(printer.values.size >= 200)
        h.importer.store(plan, ImportSelection(ids = setOf(printer.id))).getOrThrow()
        val stored = h.repos.printers.profiles.value.single()
        assertTrue(stored.isCustom)
        assertEquals("0.4", stored.nozzle)
    }

    @Test
    fun `a name twice in one bundle uses the first entry by path`() = runTest(dispatcher) {
        val first = presetJson(name = "Twin", extra = listOf("\"layer_height\": \"0.1\""))
        val second = presetJson(name = "Twin", extra = listOf("\"layer_height\": \"0.4\""))
        val path = tempFile("twins.zip", zipOfText("process/b.json" to second, "process/a.json" to first))
        val plan = harness().plan(path)
        assertEquals("0.1", plan.prints.rows.single().values["layer_height"])
        assertEquals(listOf("Twin"), plan.ignoredDuplicates)
    }
}
