package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.PlateSettings
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** The editor side of the nozzle-and-plate spec: Process sheet nozzle switch (AC2, AC3, AC5), the project's plate type (AC11 to AC14). */
@OptIn(ExperimentalCoroutinesApi::class)
class NozzleAndPlateEditorTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val sliced = mutableListOf<SliceRequest>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel() = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = null,
        repository = repository,
        profiles = profiles,
        engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
                sliced += request
                Files.writeText(request.outputPath, "G1 X1 E1\n")
                emit(SliceEvent.Completed(gcodePath = request.outputPath, printTime = 72.minutes, filamentGrams = 14.2, filamentMillimetres = 1000.0))
            }
        },
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.add(name: String) {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
        onArrangeDone()
    }

    private fun EditorViewModel.stored(): ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    private fun EditorViewModel.pick(index: Int) {
        onPlateMenuClicked()
        onPlatePicked(s.plateMenu!!.rows[index].id)
    }

    private fun EditorViewModel.statuses(): List<Tone> {
        onPlateMenuClicked()
        val tones = s.plateMenu!!.rows.map { it.statusTone }
        onPlateMenuDismissed()
        return tones
    }

    /** Plate 1 (a.stl) and plate 2 (b.stl, its own bed type "High Temp Plate"), both sliced, plate 1 current. */
    private fun twoSlicedPlates(): EditorViewModel = viewModel().also { vm ->
        vm.add("a.stl")
        vm.printers.onPrinterPicked(runBlocking { profiles.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow().id })
        vm.onPlateMenuClicked()
        vm.onAddPlateClicked()
        vm.add("b.stl")
        vm.onPlateMenuClicked()
        vm.onPlateSettingsClicked(vm.s.plateMenu!!.rows[1].id)
        val editor = assertNotNull(vm.s.plateSettings)
        editor.onOptionChosen(rowId = PlateSettings.BED_TYPE, optionId = "High Temp Plate")
        editor.onSave()
        dispatcher.scheduler.runCurrent()
        vm.onSliceClicked()
        vm.pick(0)
        vm.onSliceClicked()
        assertEquals(listOf(Tone.Success, Tone.Success), vm.statuses())
        assertEquals("High Temp Plate", vm.stored().plates[1].settings[PlateSettings.BED_TYPE], "plate 2 has its own bed type")
    }

    /** AC9: the plate pick on the selected printer row's Bed surface card (no editor, applied at once). */
    private fun EditorViewModel.pickPlateOnCard(plate: String) {
        val printer = stored().printerId
        val cards = assertNotNull(printers.state.value.rows.single { it.id == printer }.cards, "the selected library printer has cards")
        assertTrue(cards.plate.options.any { it.id == plate }, "the card offers $plate")
        printers.onRowPlatePicked(printerId = printer, plateId = plate)
        dispatcher.scheduler.runCurrent()
    }

    private fun configOf(request: SliceRequest) = Json.parseToJsonElement(Files.readText(request.configPath!!)!!).jsonObject

    @Test
    fun `AC12 and AC13 a plate pick sets the project plate and the printer default only plates without their own bed type go stale`() {
        val vm = twoSlicedPlates()
        val printer = vm.stored().printerId
        vm.pickPlateOnCard("Engineering Plate")
        assertEquals("Engineering Plate", vm.stored().plateType, "AC12: the project's plate type")
        assertEquals("Engineering Plate", profiles.printers.profiles.value.single { it.id == printer }.defaultPlate, "AC12: remembered as the printer default")
        assertEquals(0, profiles.printers.profiles.value.single { it.id == printer }.overrideCount)
        assertTrue("curr_bed_type" !in vm.stored().changes.printer, "AC12: never a printer project change")
        assertEquals(printer, vm.stored().printerId)
        // AC13: plate 1 follows the project plate (stale), plate 2 has its own bed type and keeps its result.
        assertEquals(listOf(Tone.Neutral, Tone.Success), vm.statuses())
        assertNull(vm.s.preview)
        vm.onSliceClicked()
        assertEquals("Engineering Plate", configOf(sliced.last())["curr_bed_type"]?.jsonPrimitive?.content, "AC11: the slice uses the project's plate")
    }

    @Test
    fun `AC12 Discard changes of the printer does not revert the plate`() {
        val vm = twoSlicedPlates()
        vm.pickPlateOnCard("Engineering Plate")
        vm.printers.onMenuActionPicked(vm.stored().printerId, de.crysxd.pocketknife.feature.printers.PrinterMenuAction.DiscardChanges)
        assertEquals("Engineering Plate", vm.stored().plateType)
    }

    @Test
    fun `AC14 a printer switch keeps the plate type when the new printer offers it else clears it`() {
        val vm = twoSlicedPlates()
        vm.pickPlateOnCard("Engineering Plate")
        val p2s = profiles.printers.profiles.value.first { it.base?.name?.contains("P2S") == true }.id
        vm.printers.onPrinterPicked(p2s)
        assertEquals("Engineering Plate", vm.stored().plateType, "re-picking the P2S keeps it")
        val a1 = runBlocking { profiles.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab A1 mini 0.4 nozzle")).getOrThrow().id }
        vm.printers.onPrinterPicked(a1)
        assertNull(vm.stored().plateType, "the A1 mini has no Engineering Plate: its default applies")
    }

    @Test
    fun `AC2 and AC3 the Process sheet switch makes the result stale and the print profile follows no toast`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.onSliceClicked()
        assertNotNull(vm.s.preview)
        val before = vm.stored()
        val printerBefore = profiles.printers.profiles.value.single()
        val nozzle = assertNotNull(vm.prints.state.value.cards, "the Voron has several sizes").nozzle
        assertEquals("0.4 mm", nozzle.value)

        vm.prints.onNozzleCardPicked("0.6")
        dispatcher.scheduler.runCurrent()
        assertEquals("Voron 2.4 350 0.6 nozzle", profiles.printers.profiles.value.single().base?.name)
        assertNull(vm.s.preview, "AC2: the result is stale")
        val switched = vm.stored()
        assertNotEquals(before.printProfileId, switched.printProfileId, "AC3: the 0.4 print profile does not fit a 0.6 nozzle")
        vm.onSliceClicked()
        assertEquals("0.6", configOf(sliced.last())["nozzle_diameter"]?.jsonPrimitive?.content?.substringBefore(','))
        assertNull(vm.prints.state.value.toast, "no toast after a nozzle switch")
    }
}
