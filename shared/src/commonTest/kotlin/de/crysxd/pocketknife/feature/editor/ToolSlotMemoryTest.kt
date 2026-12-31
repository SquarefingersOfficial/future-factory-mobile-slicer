package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.filaments.FilamentMenuAction
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.profiles.ToolSlotMemory
import de.crysxd.pocketknife.profiles.ToolSlots
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.testProjectProfiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** Slot colours of a tool changer: kept for the next new project (multi-color AC56) and editable in the filament editor (AC8). */
@OptIn(ExperimentalCoroutinesApi::class)
class ToolSlotMemoryTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val voron = profiles.printers.activeId.value!!

    private object NoEngine : SlicingEngine {
        override val version = "test"
        override fun slice(request: SliceRequest): Flow<SliceEvent> = emptyFlow()
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        runBlocking {
            val printer = profiles.printers.createFromLibrary(LibraryRef(LibraryKind.Machine, "WonderMaker", "WonderMaker ZR Ultra S 0.4 nozzle")).getOrThrow()
            profiles.printers.setActive(printer.id).getOrThrow()
        }
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(projectId: String? = null) = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        onClose = {},
        engine = NoEngine,
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        background = FakeBackgroundSlicing(notificationsEnabled = true),
        preferences = InMemoryPreferences(),
        now = { 1_000_000L },
    ).also {
        viewModels += it
        dispatcher.scheduler.advanceUntilIdle()
    }

    private fun EditorViewModel.import() {
        val path = "$dir/cube.stl"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = "cube.stl")
    }

    private fun stored() = repository.load(repository.list().first().id)!!

    private fun EditorViewModel.colors() = filaments.state.value.tray!!.pills.map { it.color }

    private fun EditorViewModel.pickSlotColor(slot: Int, argb: Long) {
        filaments.onSlotPillTapped(slot)
        filaments.onActiveSlotColorClicked()
        filaments.onSlotColorPicked(argb)
    }

    /** The pen on the filament of [slot]: picks a colour and / or a price, then Done. */
    private fun EditorViewModel.editColor(slot: Int, hex: String?, price: String? = null) {
        filaments.onSlotPillTapped(slot)
        filaments.onEditClicked(filaments.state.value.sections.flatMap { it.rows }.single { it.selected }.id)
        val editor = filaments.state.value.editor!!
        hex?.let { editor.onColourPicked(rowId = "colour", hex = it) }
        price?.let { editor.onTextChanged(rowId = "price", text = it) }
        editor.onSave()
        assertNull(filaments.state.value.editor, "saved and closed")
    }

    @Test
    fun multiColorAC56ANewProjectStartsWithTheSlotColorsLastSetUpOnThePrinter() {
        val first = viewModel()
        assertEquals(4, first.colors().size)
        val picked = listOf(WHITE, BLACK, BLUE, GREEN)
        picked.forEachIndexed { i, argb -> first.pickSlotColor(slot = i, argb = argb) }
        assertEquals(picked, first.colors())
        // Left without a model: nothing was written as a project.
        assertEquals(0, repository.list().size)

        val next = viewModel()
        assertEquals(picked, next.colors())
        next.import()
        assertEquals(picked, stored().slotColors)
    }

    @Test
    fun multiColorAC56FilamentsComeBackAndADeletedOneFallsBack() {
        val custom = runBlocking { profiles.filaments.createCustom().getOrThrow().id }
        val first = viewModel()
        val generic = first.filaments.state.value.sections.flatMap { it.rows }.single { it.selected }.id
        first.filaments.onSlotPillTapped(2)
        first.filaments.onFilamentPicked(custom)
        val colors = first.colors()
        val second = viewModel()
        second.import()
        assertEquals(listOf(generic, generic, custom, generic), stored().filamentIds)
        assertEquals(colors, stored().slotColors)

        runBlocking { profiles.filaments.delete(custom).getOrThrow() }
        val known = repository.list().map { it.id }.toSet()
        viewModel().import()
        val third = repository.load(repository.list().single { it.id !in known }.id)!!
        assertEquals(List(4) { generic }, third.filamentIds)
        assertEquals(colors, third.slotColors, "the colour stays")
    }

    @Test
    fun multiColorAC56OnlyTheSamePrinterAndAProjectCreatedFromTheProjectsScreenGetsThemToo() = runBlocking {
        viewModel().pickSlotColor(slot = 1, argb = BLACK)
        val set = profiles.newProjectProfilesWithToolSlots().getOrThrow()
        assertEquals(4, set.filamentIds.size)
        assertEquals(4, set.names.filaments.size)
        assertEquals(BLACK, set.slotColors[1])
        profiles.printers.setActive(voron).getOrThrow()
        assertEquals(1, profiles.newProjectProfilesWithToolSlots().getOrThrow().filamentIds.size)
        assertEquals(1, viewModel().colors().size)
    }

    @Test
    fun multiColorAC56AnExistingProjectWithItsOwnColorsKeepsThem() {
        val a = viewModel()
        a.import()
        a.pickSlotColor(slot = 3, argb = GREEN)
        val before = stored()
        viewModel().pickSlotColor(slot = 0, argb = BLACK)
        assertEquals(before.slotColors, viewModel(projectId = before.id).colors())
    }

    @Test
    fun multiColorAC8AColorPickedInTheFilamentEditorIsTheSlotsColor() {
        val vm = viewModel()
        vm.import()
        val before = vm.colors()
        vm.editColor(slot = 0, hex = "#FFFFFF")
        assertEquals(listOf(WHITE) + before.drop(1), vm.colors())
        vm.editColor(slot = 2, hex = "#3B8BFF")
        assertEquals(listOf(WHITE, before[1], 0xFF3B8BFFL, before[3]), vm.colors())
        assertEquals(vm.colors(), stored().slotColors)
        assertEquals(vm.colors(), viewModel(projectId = stored().id).colors(), "still there when the project opens again")
        assertEquals(vm.colors(), viewModel().colors(), "and in the next new project")
    }

    @Test
    fun multiColorAC8EditingAnotherSlotsColorKeepsSlotOnesChanges() {
        val vm = viewModel()
        vm.import()
        vm.editColor(slot = 0, hex = null, price = "33")
        val changes = stored().changes.filament
        assertEquals("33", changes["filament_cost"])
        assertTrue("default_filament_colour" !in changes, "the slot's own colour is no project change: $changes")
        vm.editColor(slot = 1, hex = "#1D1D1F")
        assertEquals(changes, stored().changes.filament)
    }

    @Test
    fun multiColorAC8AnotherSlotsOwnFilamentTakesAColorToo() {
        val custom = runBlocking { profiles.filaments.createCustom().getOrThrow().id }
        val vm = viewModel()
        vm.import()
        vm.filaments.onSlotPillTapped(3)
        vm.filaments.onFilamentPicked(custom)
        vm.editColor(slot = 3, hex = "#1D1D1F")
        assertEquals(0xFF1D1D1FL, vm.colors()[3])
        assertEquals(custom, stored().filamentIds[3])
    }

    @Test
    fun memorySurvivesARestartAndDropsDeletedPrinters() {
        val slots = ToolSlots(filaments = listOf("a", "b"), colors = listOf(WHITE, BLACK))
        ToolSlotMemory(FilePreferences("$dir/prefs")).save(printerId = "one", slots = slots, knownPrinters = setOf("one"))
        val memory = ToolSlotMemory(FilePreferences("$dir/prefs"))
        assertEquals(slots, memory.load("one"))
        memory.save(printerId = "two", slots = slots, knownPrinters = setOf("two"))
        assertNull(memory.load("one"))
        assertEquals(slots, memory.load("two"))
    }

    @Test
    fun multiColorAC56AnExistingProjectWithUntouchedColorsTakesTheRememberedOnes() {
        viewModel().import()
        val before = stored()
        val picked = listOf(WHITE, BLACK, BLUE, GREEN)
        viewModel().let { vm -> picked.forEachIndexed { i, argb -> vm.pickSlotColor(slot = i, argb = argb) } }
        assertEquals(picked, viewModel(projectId = before.id).colors())
        assertEquals(picked, repository.load(before.id)!!.slotColors, "stored with the project")
    }

    @Test
    fun multiColorAC8ValuesAndColorEditedFromAnotherSlotWithItsOwnFilamentAreKept() {
        val custom = runBlocking { profiles.filaments.createCustom().getOrThrow().id }
        val vm = viewModel()
        vm.import()
        vm.filaments.onSlotPillTapped(2)
        vm.filaments.onFilamentPicked(custom)
        vm.editColor(slot = 2, hex = "#1D1D1F", price = "44")
        assertEquals(0xFF1D1D1FL, vm.colors()[2])
        assertEquals("44", stored().changes.filaments[2]["filament_cost"])
        assertTrue(stored().changes.filament.isEmpty(), "slot 1 has another filament")
        assertTrue(vm.state.value.navBar!!.chips.single { it.tab == de.crysxd.pocketknife.feature.editor.Tab.Filaments }.dot, "the chip marks changes of any slot")
        assertEquals("44", viewModel(projectId = stored().id).let { stored().changes.filaments[2]["filament_cost"] })
    }

    @Test
    fun multiColorAC8ValuesEditedFromAnotherSlotReachEverySlotOfThatFilament() {
        val vm = viewModel()
        vm.import()
        val colors = vm.colors()
        vm.editColor(slot = 0, hex = null, price = "33")
        vm.editColor(slot = 2, hex = "#1D1D1F", price = "44")
        assertEquals(List(4) { mapOf("filament_cost" to "44") }, stored().changes.filaments)
        assertEquals(listOf(colors[0], colors[1], 0xFF1D1D1FL, colors[3]), vm.colors(), "the color is only that slot's")
    }

    @Test
    fun multiColorAC56AnUntouchedProjectNeverChangesItsFilaments() {
        val custom = runBlocking { profiles.filaments.createCustom().getOrThrow().id }
        viewModel().import()
        val before = stored()
        viewModel().let { vm ->
            vm.filaments.onSlotPillTapped(1)
            vm.filaments.onFilamentPicked(custom)
            vm.pickSlotColor(slot = 1, argb = WHITE)
            vm.pickSlotColor(slot = 2, argb = BLACK)
        }
        val opened = viewModel(projectId = before.id)
        assertEquals(before.filamentIds, repository.load(before.id)!!.filamentIds)
        assertEquals(before.slotColors.toMutableList().also { it[2] = BLACK }, opened.colors())
    }

    @Test
    fun multiColorAC8DiscardAndSaveWorkFromAnotherSlot() {
        val vm = viewModel()
        vm.import()
        vm.editColor(slot = 2, hex = null, price = "44")
        fun row() = vm.filaments.state.value.sections.flatMap { it.rows }.single { it.selected }
        assertTrue(row().modified)
        vm.filaments.onMenuActionPicked(id = row().id, action = FilamentMenuAction.DiscardChanges)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Discard)
        assertTrue(stored().changes.isEmpty)
        vm.editColor(slot = 2, hex = null, price = "55")
        vm.filaments.onMenuActionPicked(id = row().id, action = FilamentMenuAction.Save)
        val saved = stored()
        assertTrue(saved.changes.isEmpty)
        assertEquals(1, saved.filamentIds.distinct().size, "every slot of the preset moved to the saved filament")
        assertEquals("55", runBlocking { profiles.filaments.resolve(saved.filamentIds[2]).getOrThrow().values["filament_cost"] })
    }

    @Test
    fun multiColorAC8AnotherFilamentPickedForASlotLeavesTheOtherSlotsChanges() {
        val custom = runBlocking { profiles.filaments.createCustom().getOrThrow().id }
        val vm = viewModel()
        vm.import()
        vm.editColor(slot = 2, hex = null, price = "44")
        vm.filaments.onFilamentPicked(custom)
        vm.filaments.onSwitchPromptPicked(SwitchAction.Discard)
        assertEquals(custom, stored().filamentIds[2])
        assertEquals(listOf("44", "44", null, "44"), stored().changes.filaments.map { it["filament_cost"] })
    }

    @Test
    fun multiColorAC8APrinterSwitchTakesTheChangesOfAnotherSlotsFilamentAlong() {
        val vm = viewModel()
        vm.import()
        val printer = stored().printerId
        val generic = stored().filamentIds.first()
        val ref = runBlocking { profiles.filaments.compatibleLibraryRefs(printer).getOrThrow().toSet() - profiles.filaments.compatibleLibraryRefs(voron).getOrThrow().toSet() }.first()
        val only = runBlocking { profiles.filaments.createFromLibrary(ref).getOrThrow().id }
        vm.filaments.onSlotPillTapped(2)
        vm.filaments.onFilamentPicked(only)
        vm.editColor(slot = 2, hex = null, price = "44")
        vm.printers.onPrinterPicked(voron)
        val moved = stored()
        assertEquals(voron, moved.printerId)
        assertEquals(generic, moved.filamentIds.first())
        assertTrue(moved.filamentIds[2] != only, "the filament does not fit the new printer")
        assertEquals("44", moved.changes.filaments[2]["filament_cost"])
    }

    private companion object {
        const val WHITE = 0xFFFFFFFFL
        const val BLACK = 0xFF000000L
        const val BLUE = 0xFF0000FFL
        const val GREEN = 0xFF00FF00L
    }
}
