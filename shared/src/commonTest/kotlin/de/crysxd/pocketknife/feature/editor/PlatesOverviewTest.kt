package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.FilamentUsage
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectPlate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Multi-plate (multi-plate spec AC27 to AC31): overview of all plates, plate lock and its note. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlatesOverviewTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private var sliceCount = 0

    /** Per slot usage the fake engine reports; empty = single filament result. */
    private var usage: List<FilamentUsage> = emptyList()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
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
        engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
                sliceCount++
                Files.writeText(request.outputPath, "G1 X1 E1\n")
                emit(
                    SliceEvent.Completed(
                        gcodePath = request.outputPath,
                        printTime = (60 + sliceCount).minutes,
                        filamentGrams = 10.0,
                        filamentMillimetres = 4000.0,
                        filaments = usage,
                    ),
                )
            }
        },
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.add(name: String, x: Float = 20f) {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = x, z = 20f))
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

    /** Deletes the model of the current plate. */
    private fun EditorViewModel.emptyFirstPlate() {
        onObjectTapped(s.canvas.objects.first().id)
        onDeleteSelected()
    }

    private fun EditorViewModel.addPlate() {
        onPlateMenuClicked()
        onAddPlateClicked()
    }

    /** Plates "Plate 1" (a) and "Plate 2" (b), plate 1 current, nothing sliced. */
    private fun twoPlates(): EditorViewModel = viewModel().also { vm ->
        vm.add("a.stl")
        vm.addPlate()
        vm.add("b.stl")
        vm.pick(0)
    }

    private fun EditorViewModel.menuOverview(): String? {
        onPlateMenuClicked()
        val label = s.plateMenu!!.overviewLabel
        onPlateMenuDismissed()
        return label
    }

    private fun EditorViewModel.lock(index: Int) {
        onPlateMenuClicked()
        onPlateLockToggled(s.plateMenu!!.rows[index].id)
        onPlateMenuDismissed()
    }

    private fun slotUsage(slot: Int, grams: Double, mm: Double, model: Double, support: Double) =
        FilamentUsage(slot = slot, grams = grams, millimetres = mm, modelGrams = model, supportGrams = support, towerGrams = 0.0, flushGrams = grams - model - support)

    // AC27
    @Test
    fun `AC27 the overview entries are hidden with one plate or without results and shown with two plates and one sliced`() {
        val single = viewModel()
        single.add("a.stl")
        single.onSliceClicked()
        assertNull(single.s.preview!!.allPlatesLink, "one plate")
        assertNull(single.menuOverview())

        val vm = twoPlates()
        assertNull(vm.menuOverview(), "no result yet")
        vm.onPlatesOverviewClicked()
        assertNull(vm.s.platesOverview)

        vm.onSliceClicked()
        assertEquals("Overview of all plates", vm.menuOverview())
        assertEquals("All plates · 1h 2m", vm.s.preview!!.allPlatesLink)
        vm.onPlatesOverviewClicked()
        assertNotNull(vm.s.platesOverview)
        vm.onPlatesOverviewDismissed()
        assertNull(vm.s.platesOverview)
    }

    // AC28
    @Test
    fun `AC28 totals cover the sliced plates only and a single filament row shows dashes`() {
        val vm = twoPlates()
        vm.onSliceClicked()
        vm.onPlatesOverviewClicked()
        val ov = vm.s.platesOverview!!
        assertEquals("All plates", ov.title)
        assertEquals("1 of 2 plates sliced", ov.subtitle)
        assertEquals("Done", ov.doneLabel)
        assertEquals("1h 1m", ov.stats[0].value)
        assertEquals("Total time", ov.stats[0].caption)
        assertEquals("10 g", ov.stats[1].value)
        assertEquals("4.0 m", ov.stats[1].caption)
        val row = ov.filamentRows.single()
        assertEquals("–", row.modelGrams)
        assertEquals("–", row.supportGrams)
        assertEquals("10 g", row.totalGrams)
        assertEquals("4.0 m", row.totalLength)
        assertEquals(listOf("10 g", "Not sliced"), ov.plateRows.map { it.sub })
        assertEquals(listOf("1h 1m", "–"), ov.plateRows.map { it.time })
        assertEquals(listOf(true, false), ov.plateRows.map { it.sliced })
    }

    @Test
    fun `AC28 a second sliced plate completes the totals and the subtitle names the project`() {
        val vm = twoPlates()
        vm.onSliceAllClicked()
        vm.onPlatesOverviewClicked()
        val ov = vm.s.platesOverview!!
        assertEquals("a · 2 plates sliced", ov.subtitle)
        assertEquals("2h 3m", ov.stats[0].value, "61 + 62 minutes")
        assertEquals("20 g", ov.stats[1].value)
        assertEquals("8.0 m", ov.stats[1].caption)
    }

    @Test
    fun `AC28 per slot rows split Model Support and Total and the length follows the grams`() {
        usage = listOf(
            slotUsage(slot = 1, grams = 8.0, mm = 3000.0, model = 6.0, support = 1.0),
            slotUsage(slot = 2, grams = 2.0, mm = 1000.0, model = 2.0, support = 0.0),
        )
        val vm = twoPlates()
        vm.onSliceAllClicked()
        vm.onPlatesOverviewClicked()
        val ov = vm.s.platesOverview!!
        assertEquals(2, ov.filamentRows.size)
        val first = ov.filamentRows[0]
        assertEquals("12 g", first.modelGrams)
        assertEquals("2.0 g", first.supportGrams)
        assertEquals("16 g", first.totalGrams)
        assertEquals("6.0 m", first.totalLength)
        assertEquals("4.5 m", first.modelLength, "6 m x 12 / 16")
        assertEquals("0.8 m", first.supportLength, "6 m x 2 / 16")
        assertEquals("4.0 g", ov.filamentRows[1].modelGrams)
        assertEquals("20 g", ov.stats[1].value)
        assertEquals("Model", ov.modelLabel)
        assertEquals("FILAMENT", ov.filamentHeader)
    }

    @Test
    fun `AC28 the cost tile is present with a filament price`() {
        val priced = twoPlates()
        priced.onSliceClicked()
        priced.onPlatesOverviewClicked()
        val cost = priced.s.platesOverview!!.stats.firstOrNull { it.caption == "Total cost" }
        assertNotNull(cost, "the library filament has a price")
        assertTrue(cost.value.any { it.isDigit() })
    }

    @Test
    fun `AC28 the cost tile is hidden when no used filament has a price`() {
        val free = twoPlates()
        free.filaments.onEditClicked(free.stored().filamentIds.single())
        val editor = free.filaments.state.value.editor!!
        editor.onTextChanged(rowId = "price", text = "0")
        editor.onSave()
        free.onSliceClicked()
        free.onPlatesOverviewClicked()
        assertEquals(listOf("Total time", "4.0 m"), free.s.platesOverview!!.stats.map { it.caption })
    }

    @Test
    fun `AC28 picking a row switches the plate and closes the overview`() {
        val vm = twoPlates()
        vm.onSliceClicked()
        vm.onPlatesOverviewClicked()
        val second = vm.s.platesOverview!!.plateRows[1].id
        vm.onPlatePicked(second)
        assertNull(vm.s.platesOverview)
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name)
        assertNull(vm.s.preview, "plate 2 has no result")
    }

    // AC29
    @Test
    fun `AC29 locking saves the flag toasts and shows in the row and the overview`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        val row = vm.s.plateMenu!!.rows[1]
        assertFalse(row.locked)
        assertEquals("Lock Plate 2", row.lockLabel)
        vm.onPlateLockToggled(row.id)
        assertEquals("Plate 2 locked", vm.s.toast!!.message)
        assertNull(vm.s.toast!!.actionLabel, "no undo")
        val locked = vm.s.plateMenu!!.rows[1]
        assertTrue(locked.locked)
        assertEquals("Unlock Plate 2", locked.lockLabel)
        assertEquals(listOf(false, true), vm.stored().plates.map { it.locked })
        vm.onPlateLockToggled(row.id)
        assertEquals("Plate 2 unlocked", vm.s.toast!!.message)
        assertEquals(listOf(false, false), vm.stored().plates.map { it.locked })
        vm.onPlateLockToggled(row.id)
        vm.onPlateMenuDismissed()
        vm.onSliceAllClicked()
        vm.onPlatesOverviewClicked()
        assertEquals(listOf("10 g", "10 g · locked"), vm.s.platesOverview!!.plateRows.map { it.sub })
    }

    @Test
    fun `AC29 a project file without the lock field loads unlocked and the lock survives a reopen`() {
        val plate = Json { ignoreUnknownKeys = true }.decodeFromString<ProjectPlate>("""{"id":"p","name":"Old"}""")
        assertFalse(plate.locked)
        val vm = twoPlates()
        vm.lock(1)
        val id = vm.stored().id
        val again = viewModel(projectId = id)
        again.onPlateMenuClicked()
        assertEquals(listOf(false, true), again.s.plateMenu!!.rows.map { it.locked })
    }

    // AC30
    @Test
    fun `AC30 Arrange all plates leaves a locked plate untouched and fills the unlocked ones`() {
        val vm = viewModel()
        vm.add("big0.stl", x = 200f)
        vm.addPlate()
        vm.add("big1.stl", x = 200f)
        vm.add("big2.stl", x = 200f)
        vm.lock(0)
        val before = vm.stored()
        vm.onArrangeAllPlates()
        val after = vm.stored()
        assertEquals(before.plates[0], after.plates[0], "the locked plate is untouched")
        assertEquals(3, after.plates.size)
        assertEquals(listOf(1, 1), after.plates.drop(1).map { it.objects.size })
        assertEquals(before.plates[1].objects.map { it.id }.toSet(), after.plates.drop(1).flatMap { p -> p.objects.map { it.id } }.toSet())
        assertTrue(after.plates[0].locked)
        assertEquals("Arranged on 3 plates", vm.s.toast!!.message)
    }

    @Test
    fun `AC30 Arrange all plates with every plate locked only toasts`() {
        val vm = twoPlates()
        vm.lock(0)
        vm.lock(1)
        val before = vm.stored()
        vm.onArrangeAllPlates()
        assertEquals("All plates are locked", vm.s.toast!!.message)
        assertNull(vm.s.toast!!.actionLabel)
        assertEquals(before.plates, vm.stored().plates)
    }

    // AC31 (the on-screen note was removed; the lock shows on the dropdown thumbnail)
    @Test
    fun `AC31 the switcher thumbnail shows the lock of a locked current plate and the sheet has a footnote`() {
        val vm = twoPlates()
        assertFalse(vm.s.plateSwitcher!!.locked)
        vm.lock(0)
        assertTrue(vm.s.plateSwitcher!!.locked)
        vm.pick(1)
        assertFalse(vm.s.plateSwitcher!!.locked, "plate 2 is not locked")
        vm.onPlateMenuClicked()
        assertEquals("Locked plates are skipped for arranging all plates.", vm.s.plateMenu!!.footnote)
    }

    // Plate sheet actions
    @Test
    fun `the plate sheet has an Arrange all plates row that closes the sheet and runs it`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        val menu = vm.s.plateMenu!!
        assertEquals("Arrange all plates", menu.arrangeLabel)
        assertTrue(menu.arrangeEnabled)
        vm.onArrangeAllPlates()
        assertNull(vm.s.plateMenu, "the sheet closes")
        assertNotNull(vm.s.toast)
    }

    @Test
    fun `Arrange all plates in the sheet is disabled without models`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.emptyFirstPlate()
        vm.addPlate()
        vm.onPlateMenuClicked()
        assertFalse(vm.s.plateMenu!!.arrangeEnabled)
    }

    @Test
    fun `Delete empty plates is disabled with one plate or no empty plate`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        assertEquals("Delete empty plates", vm.s.plateMenu!!.deleteEmptyLabel)
        assertFalse(vm.s.plateMenu!!.deleteEmptyEnabled, "both plates have models")
        vm.onPlateMenuDismissed()
        val single = viewModel()
        single.add("a.stl")
        single.onPlateMenuClicked()
        assertFalse(single.s.plateMenu!!.deleteEmptyEnabled)
    }

    @Test
    fun `Delete empty plates removes the empty ones in one undo step and toasts with Undo`() {
        val vm = twoPlates()
        vm.addPlate()
        vm.addPlate()
        vm.pick(2)
        vm.onPlateMenuClicked()
        assertTrue(vm.s.plateMenu!!.deleteEmptyEnabled)
        vm.onDeleteEmptyPlatesClicked()
        assertNull(vm.s.plateMenu, "the sheet closes")
        assertEquals("2 empty plates deleted", vm.s.toast!!.message)
        assertEquals("Undo", vm.s.toast!!.actionLabel)
        assertEquals(listOf("Plate 1", "Plate 2"), vm.stored().plates.map { it.name })
        assertEquals("Plate 2", vm.s.plateSwitcher!!.name, "the nearest remaining plate became current")
        vm.onToastActionClicked()
        assertEquals(4, vm.stored().plates.size)
    }

    @Test
    fun `Delete empty plates keeps the first plate when every plate is empty`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.emptyFirstPlate()
        vm.addPlate()
        vm.addPlate()
        vm.onPlateMenuClicked()
        vm.onDeleteEmptyPlatesClicked()
        assertEquals(listOf("Plate 1"), vm.stored().plates.map { it.name })
        assertEquals("2 empty plates deleted", vm.s.toast!!.message)
    }
}
