package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.profiles.ConfigAssembler
import de.crysxd.pocketknife.profiles.ProjectProfiles
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.BAMBU_PLA
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The project's plate type (nozzle-and-plate spec AC11, AC14, AC15, AC16). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectPlateTypeTest {
    private val offered = listOf("Engineering Plate", "High Temp Plate", "Textured PEI Plate")

    @Test
    fun `AC11 plate override beats the project plate beats the printer default beats the first plate`() {
        assertEquals("Cool Plate", ProjectPlateType.effective("Cool Plate", "High Temp Plate", "Textured PEI Plate", listOf("Cool Plate", "High Temp Plate", "Textured PEI Plate")))
        assertEquals("High Temp Plate", ProjectPlateType.effective(null, "High Temp Plate", "Textured PEI Plate", offered))
        assertEquals("Textured PEI Plate", ProjectPlateType.effective(null, null, "Textured PEI Plate", offered))
        assertEquals("Engineering Plate", ProjectPlateType.effective(null, null, null, offered), "the first plate of the printer")
        assertEquals("Engineering Plate", ProjectPlateType.effective(null, "Cool Plate", null, offered), "a plate the printer does not offer is skipped")
        assertEquals("Supertack Plate", ProjectPlateType.effective(null, "SuperTack Plate", null, emptyList()), "the legacy spelling folds")
    }

    @Test
    fun `AC11 the config of a slice carries the project's plate else the printer's default plate`() = runTest {
        val repos = Repos(library = sharedTestLibrary)
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val profiles = ProjectProfiles(printers = repos.printers, filaments = repos.filaments, prints = repos.prints, library = repos.library, configDir = "${repos.root}/engine")
        val resolved = profiles.resolve(profiles.newProjectProfiles().getOrThrow()).getOrThrow()
        fun plateOf(path: String) = Json.parseToJsonElement(Files.readText(path)!!).jsonObject["curr_bed_type"]?.jsonPrimitive?.content
        assertEquals(printer.defaultPlate, plateOf(profiles.assemble(resolved).getOrThrow().path))
        assertEquals("Engineering Plate", plateOf(profiles.assemble(resolved, plateType = "Engineering Plate").getOrThrow().path))
        assertEquals("Engineering Plate", ConfigAssembler.merge(resolved.copy(printer = resolved.printer + ("curr_bed_type" to "Engineering Plate")))["curr_bed_type"])
    }

    @Test
    fun `AC14 a printer switch keeps the plate type only when the new printer offers it`() {
        assertEquals("High Temp Plate", ProjectPlateType.keptOnPrinterSwitch("High Temp Plate", offered))
        assertNull(ProjectPlateType.keptOnPrinterSwitch("Cool Plate", offered))
        assertNull(ProjectPlateType.keptOnPrinterSwitch("High Temp Plate", emptyList()), "a printer without a plate choice: its default applies")
        assertNull(ProjectPlateType.keptOnPrinterSwitch(null, offered))
    }

    @Test
    fun `AC15 a printer project change curr_bed_type moves into the plate type on open`() {
        val file = ProjectFile(
            id = "p", name = "n", createdAt = 1, modifiedAt = 1, printerId = "x", printProfileId = "y", filamentIds = listOf("a"),
            changes = ProjectChanges(printer = mapOf("curr_bed_type" to "Textured Cool Plate", "retraction_length" to "2")),
            plates = listOf(ProjectPlate(id = "pl", name = "Plate 1")),
        )
        val migrated = ProjectPlateType.migrated(file)
        assertEquals("Textured Cool Plate", migrated.plateType)
        assertEquals(mapOf("retraction_length" to "2"), migrated.changes.printer, "it leaves the printer changes, the other change stays")
        assertEquals(migrated, ProjectPlateType.migrated(migrated), "idempotent")
        assertEquals("High Temp Plate", ProjectPlateType.migrated(file.copy(plateType = "High Temp Plate")).plateType, "an own plate type wins")
    }

    @Test
    fun `AC15 an old project file reads with the plate type no format bump`() {
        val root = TestFiles.newDir()
        val repo = FileProjectRepository(dir = "$root/projects", clock = { 1L })
        val stl = "$root/in.stl".also { TestFiles.write(it, TestFiles.boxStl(x = 1f, y = 1f, z = 1f)) }
        val created = repo.create(name = "old", meshTempPath = stl)
        repo.save(created.copy(changes = ProjectChanges(printer = mapOf("curr_bed_type" to "Cool Plate"))))
        val loaded = assertNotNull(repo.load(created.id))
        assertEquals("Cool Plate", loaded.plateType)
        assertTrue(loaded.changes.printer.isEmpty())
        assertEquals(PROJECT_FORMAT_VERSION, loaded.formatVersion)
        repo.save(loaded)
        assertEquals("Cool Plate", assertNotNull(repo.load(created.id)).plateType)
    }

    @Test
    fun `AC16 filament bed temperatures follow the project's plate not the printer default`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)
            val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
            val user = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
            val vm = FilamentsViewModel(repository = repos.filaments, printers = repos.printers, log = {}, currency = "€", undoMillis = 5000, startVisible = true)
            try {
                val values = sharedTestLibrary.resolve(BAMBU_PLA).getOrThrow()
                fun bed(plate: String?) = values[FilamentSchema.plateOf(plate).otherKey]!!.substringBefore(',')
                val other = FilamentSchema.plates.map { it.id }.first { bed(it) != bed(printer.defaultPlate) }
                assertTrue(vm.state.value.rows.single { it.id == user.id }.subtitle.endsWith("${bed(printer.defaultPlate)} °C"))
                vm.setPrinter(printer.id)
                vm.setPlate(other)
                assertTrue(vm.state.value.rows.single { it.id == user.id }.subtitle.endsWith("${bed(other)} °C"))
                vm.setPlate(null)
                assertTrue(vm.state.value.rows.single { it.id == user.id }.subtitle.endsWith("${bed(printer.defaultPlate)} °C"))
            } finally {
                vm.close()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
