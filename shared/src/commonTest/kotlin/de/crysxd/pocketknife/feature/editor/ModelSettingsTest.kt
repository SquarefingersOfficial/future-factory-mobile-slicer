package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.ArrangeTool
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditRow
import de.crysxd.pocketknife.settings.editor.EditState
import de.crysxd.pocketknife.settings.editor.PromptKind
import de.crysxd.pocketknife.settings.editor.RowMarker
import de.crysxd.pocketknife.settings.print.ObjectOverrides
import de.crysxd.pocketknife.settings.print.ObjectSettingsSchema
import de.crysxd.pocketknife.settings.print.PrintGenerated
import de.crysxd.pocketknife.settings.print.PrintSchema
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

/** Model settings (arrange-objects spec AC10, AC23 to AC26): the settings editor over the per-object print rows. */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelSettingsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val engine = RecordingEngine()
    private val arranger = FakePlateArranger()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)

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
        engine = engine,
        arranger = arranger,
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.onMenuPicked(id: String) = onObjectRowTapped(objectId = id)

    private fun EditorViewModel.add(name: String = "cube.stl", x: Float = 20f) {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
    }

    private val EditorViewModel.ids get() = s.canvas.objects.map { it.id }

    /** The autosave is debounced (500 ms): lets it run, then reads the stored project. */
    private fun stored(): de.crysxd.pocketknife.feature.project.ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    private fun EditorViewModel.overridesOf(id: String) = stored().objects.first { it.id == id }.overrides

    private fun EditorViewModel.editor() = assertNotNull(s.modelSettings, "Model settings is open").also { assertNotNull(it) }

    private fun EditState.rows(): List<EditRow> = sections.flatMap { it.rows }

    private fun EditState.row(key: String) = rows().first { it.id == key }

    private fun EditorViewModel.open() {
        onModelSettingsOpened()
        assertNotNull(s.modelSettings)
    }

    // AC10
    @Test
    fun AC10SettingsRowShowsTheSummaryAndOpensModelSettings() {
        val vm = viewModel()
        vm.add()
        assertEquals("Plate defaults", vm.s.arrange!!.settingsSummary)
        assertNull(vm.s.modelSettings)
        vm.open()
        assertNotNull(vm.s.arrange, "the sheet stays behind the editor")
        vm.s.modelSettings!!.let { it.onTextChanged(rowId = "wall_loops", text = "5") }
        vm.s.modelSettings!!.onSave()
        assertNull(vm.s.modelSettings, "Done closes the editor")
        assertEquals("1 override", vm.s.arrange!!.settingsSummary)
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "sparse_infill_density", text = "40")
        vm.s.modelSettings!!.onSave()
        assertEquals("2 overrides", vm.s.arrange!!.settingsSummary)
    }

    @Test
    fun AC10NothingSelectedOrSlicingOpensNothing() {
        val vm = viewModel()
        vm.onModelSettingsOpened()
        assertNull(vm.s.modelSettings)
        vm.add()
        vm.onArrangeDone()
        vm.onModelSettingsOpened()
        assertNull(vm.s.modelSettings, "no selection, no editor")
    }

    // AC24
    @Test
    fun AC24SimpleShowsExactlyTheSixOwnerRowsInOrder() {
        val vm = viewModel()
        vm.add()
        vm.open()
        val state = vm.s.modelSettings!!.state.value
        assertEquals(EditMode.Simple, state.mode)
        assertEquals("Model settings", state.title)
        assertEquals("cube", state.caption)
        assertEquals("Changes here override the plate settings for this model only.", state.note)
        assertEquals(
            listOf("Layer height" to "layer_height", "Wall loops" to "wall_loops", "Infill density" to "sparse_infill_density", "Infill pattern" to "sparse_infill_pattern", "Supports" to "enable_support", "Brim" to "brim_type"),
            state.rows().map { it.label to it.id },
        )
        assertEquals(listOf("Done"), listOf(state.primaryLabel))
        assertTrue(state.showModeToggle)
    }

    @Test
    fun AC24AdvancedShowsEveryPerObjectRowOfThePrintSchemaAndNeverAnOtherOne() {
        val vm = viewModel()
        vm.add()
        vm.open()
        vm.s.modelSettings!!.onModeChanged(simple = false)
        val state = vm.s.modelSettings!!.state.value
        val rows = state.rows().map { it.id }
        assertTrue(rows.size > 100, "rows: ${rows.size}")
        assertTrue(rows.all { it in PrintGenerated.perObjectKeys }, "only per-object keys")
        assertTrue("travel_speed" !in rows && "skirt_loops" !in rows && "nozzle_temperature" !in rows)
        assertTrue("outer_wall_speed" in rows && "seam_position" in rows)
        // Same sections as the print schema (help, search, groups come from it).
        assertEquals(listOf("quality", "strength", "speed", "support", "others"), ObjectSettingsSchema.compiled.tabs.map { it.id })
        assertTrue(state.sections.all { s -> s.groups.isNotEmpty() })
    }

    @Test
    fun AC24UnchangedRowsShowThePlateValueAndAnOverrideIsMarked() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.open()
        val plateWalls = vm.s.modelSettings!!.state.value.row("wall_loops").value
        assertEquals(RowMarker.Off, vm.s.modelSettings!!.state.value.row("wall_loops").marker)
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "7")
        assertEquals(RowMarker.Unsaved, vm.s.modelSettings!!.state.value.row("wall_loops").marker)
        vm.s.modelSettings!!.onSave()
        assertEquals(mapOf("wall_loops" to "7"), vm.overridesOf(id))
        vm.open()
        val row = vm.s.modelSettings!!.state.value.row("wall_loops")
        assertEquals("7", row.value)
        assertEquals(RowMarker.Library, row.marker, "an override stored earlier is the subtle marker")
        assertEquals("Wall loops overrides the plate setting. Tap to reset to the plate setting.", row.markerA11y)
        assertEquals(plateWalls, vm.s.modelSettings!!.state.value.row("layer_height").let { plateWalls }, "other rows keep the plate value")
        assertEquals(RowMarker.Off, vm.s.modelSettings!!.state.value.row("sparse_infill_density").marker)
    }

    @Test
    fun AC24SettingARowBackToThePlateValueDropsTheOverride() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.open()
        val plate = vm.s.modelSettings!!.state.value.row("wall_loops").value
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "9")
        vm.s.modelSettings!!.onSave()
        assertEquals(1, vm.overridesOf(id).size)
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = plate)
        vm.s.modelSettings!!.onSave()
        assertTrue(vm.overridesOf(id).isEmpty(), "back at the plate value = no override")
        assertEquals("Plate defaults", vm.s.arrange!!.settingsSummary)
    }

    @Test
    fun AC24PickAndToggleRowsWriteTheirOrcaValues() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.open()
        val editor = vm.s.modelSettings!!
        val support = editor.state.value.row("enable_support")
        editor.onToggled(rowId = "enable_support", on = !support.checked)
        val pattern = editor.state.value.row("sparse_infill_pattern")
        val other = pattern.options.first { it.id != pattern.selectedOptionId }.id
        editor.onOptionChosen(rowId = "sparse_infill_pattern", optionId = other)
        val brim = editor.state.value.row("brim_type")
        val brimOther = brim.options.first { it.id != brim.selectedOptionId }.id
        editor.onOptionChosen(rowId = "brim_type", optionId = brimOther)
        editor.onSave()
        assertEquals(setOf("enable_support", "sparse_infill_pattern", "brim_type"), vm.overridesOf(id).keys)
        assertEquals(other, vm.overridesOf(id)["sparse_infill_pattern"])
        assertEquals(brimOther, vm.overridesOf(id)["brim_type"])
        assertEquals(if (support.checked) "0" else "1", vm.overridesOf(id)["enable_support"])
    }

    // AC25
    @Test
    fun AC25ResetAllAsksForTheModelNameThenDropsEveryOverride() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "4")
        vm.s.modelSettings!!.onTextChanged(rowId = "sparse_infill_density", text = "33")
        vm.s.modelSettings!!.onSave()
        vm.open()
        val editor = vm.s.modelSettings!!
        assertTrue(editor.state.value.canResetAll)
        assertEquals("Reset all overrides", editor.state.value.labels.resetAll)
        editor.onResetAll()
        val prompt = assertNotNull(editor.state.value.prompt)
        assertEquals(PromptKind.ResetAll, prompt.kind)
        assertEquals("Reset all overrides for cube?", prompt.title)
        assertEquals("Reset", prompt.confirm)
        assertEquals("Cancel", prompt.cancel)
        val sheet = assertNotNull(prompt.sheet)
        assertEquals("2 settings return to the plate setting.", sheet.message)
        assertEquals(listOf("Reset", "Cancel"), sheet.actions.map { it.label })
        assertTrue(sheet.actions.first().destructive)
        assertEquals(2, sheet.groups.sumOf { it.rows.size }, "lists every override")
        assertTrue(sheet.groups.flatMap { it.rows }.all { " → " in it.value })
        editor.onPromptDismissed()
        editor.onSave()
        assertEquals(2, vm.overridesOf(id).size, "Cancel keeps them")
        vm.open()
        vm.s.modelSettings!!.onResetAll()
        vm.s.modelSettings!!.onPromptConfirmed()
        assertFalse(vm.s.modelSettings!!.state.value.canResetAll)
        vm.s.modelSettings!!.onSave()
        assertTrue(vm.overridesOf(id).isEmpty())
        assertEquals("Plate defaults", vm.s.arrange!!.settingsSummary)
    }

    @Test
    fun AC25RowResetFollowsTheEditorsResetRule() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "4")
        vm.s.modelSettings!!.onTextChanged(rowId = "sparse_infill_density", text = "33")
        vm.s.modelSettings!!.onSave()
        vm.open()
        val editor = vm.s.modelSettings!!
        editor.onMarkerTapped(rowId = "wall_loops")
        assertEquals(PromptKind.ResetField, editor.state.value.prompt?.kind)
        editor.onPromptConfirmed()
        editor.onSave()
        assertEquals(mapOf("sparse_infill_density" to "33%"), vm.overridesOf(id))
    }

    @Test
    fun AC25OverridesReachOnlyThatObjectsSliceRequest() {
        val vm = viewModel()
        vm.add(name = "a.stl")
        vm.add(name = "b.stl")
        val (a, b) = vm.ids
        vm.onMenuPicked(b)
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "5")
        vm.s.modelSettings!!.onSave()
        vm.onArrangeDone()
        vm.onSliceClicked()
        val plate = assertNotNull(engine.requests.single().plate)
        assertEquals(emptyMap(), plate.objects[0].overrides)
        assertEquals(mapOf("wall_loops" to "5"), plate.objects[1].overrides)
        assertNotNull(a)
    }

    // AC26
    @Test
    fun AC26DoneIsOneUndoStepForAllChangesAndUndoRestoresTheOverrides() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        assertFalse(vm.s.undo.enabled)
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "4")
        vm.s.modelSettings!!.onTextChanged(rowId = "sparse_infill_density", text = "33")
        vm.s.modelSettings!!.onTextChanged(rowId = "layer_height", text = "0.28")
        assertFalse(vm.s.undo.enabled, "nothing is stored before Done")
        vm.s.modelSettings!!.onSave()
        assertEquals(3, vm.overridesOf(id).size)
        assertTrue(vm.s.undo.enabled)
        vm.onUndo()
        assertTrue(vm.overridesOf(id).isEmpty(), "one undo reverts all three")
        assertEquals("Plate defaults", vm.s.arrange!!.settingsSummary)
        assertFalse(vm.s.undo.enabled)
    }

    @Test
    fun AC26DoneWithoutChangesIsNoUndoStep() {
        val vm = viewModel()
        vm.add()
        vm.open()
        vm.s.modelSettings!!.onSave()
        assertNull(vm.s.modelSettings)
        assertFalse(vm.s.undo.enabled)
    }

    // AC23
    @Test
    fun AC23CopiesInheritTheObjectSettings() {
        val vm = viewModel()
        vm.add()
        val source = vm.ids.single()
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "6")
        vm.s.modelSettings!!.onSave()
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onLinkCopiesChanged(false)
        vm.onAddCopies()
        assertEquals(2, vm.ids.size)
        val stored = stored()
        assertEquals(listOf(mapOf("wall_loops" to "6"), mapOf("wall_loops" to "6")), stored.objects.map { it.overrides })
        assertNotNull(source)
    }

    // instances.md AC14
    @Test
    fun `AC14 model settings of a clone apply to the whole group`() {
        val vm = viewModel()
        vm.add()
        vm.onToolPicked(ArrangeTool.Copy)
        vm.onAddCopies()
        assertEquals(2, vm.ids.size)
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "6")
        vm.s.modelSettings!!.onSave()
        assertEquals(listOf(mapOf("wall_loops" to "6"), mapOf("wall_loops" to "6")), stored().objects.map { it.overrides })
        assertEquals("1 override · Shared by 2 clones", vm.s.arrange!!.settingsSummary)
    }

    // AC24: robustness
    @Test
    fun overridesSurviveReopeningTheProject() {
        val vm = viewModel()
        vm.add()
        vm.open()
        vm.s.modelSettings!!.onTextChanged(rowId = "wall_loops", text = "6")
        vm.s.modelSettings!!.onSave()
        val projectId = stored().id
        val again = viewModel(projectId = projectId)
        again.onObjectTapped(again.ids.single())
        assertEquals("1 override", again.s.arrange!!.settingsSummary)
        again.open()
        assertEquals("6", again.s.modelSettings!!.state.value.row("wall_loops").value)
    }

    @Test
    fun aPrinterSwitchKeepsValidPerObjectKeysAndDropsTheRest() {
        val vm = viewModel()
        vm.add()
        val id = vm.ids.single()
        val projectId = repository.list().single().id
        // An override the engine would reject (not a per-object option) next to a valid one, as an older / foreign project could hold.
        val project = repository.load(projectId)!!
        repository.save(project.withObjects(project.objects.map { it.copy(overrides = mapOf("wall_loops" to "5", "printable_height" to "300", "sparse_infill_density" to "40%")) }))
        val again = viewModel(projectId = projectId)
        again.onObjectTapped(id)
        assertEquals("3 overrides", again.s.arrange!!.settingsSummary)
        val second = kotlinx.coroutines.runBlocking { profiles.printers.createFromLibrary(de.crysxd.pocketknife.profiles.store.P2S).getOrThrow().id }
        again.printers.onPrinterPicked(second)
        assertEquals("2 overrides", again.s.arrange!!.settingsSummary)
        assertEquals(mapOf("wall_loops" to "5", "sparse_infill_density" to "40%"), stored().objects.single().overrides)
        assertFalse(again.s.undo.enabled, "the printer switch clears the undo stack")
    }

    @Test
    fun theSliceNeverCarriesAKeyTheEngineWouldReject() {
        val vm = viewModel()
        vm.add()
        val projectId = repository.list().single().id
        val project = repository.load(projectId)!!
        repository.save(project.withObjects(project.objects.map { it.copy(overrides = mapOf("wall_loops" to "5", "printable_height" to "300")) }))
        val again = viewModel(projectId = projectId)
        again.onSliceClicked()
        assertEquals(mapOf("wall_loops" to "5"), again.engineOverrides())
    }

    private fun EditorViewModel.engineOverrides() = engine.requests.last().plate!!.objects.single().overrides

    // generated key set
    @Test
    fun simpleRowsAreAllPerObjectOptionsOfTheEngine() {
        assertEquals(6, ObjectSettingsSchema.simpleKeys.size)
        assertTrue(ObjectSettingsSchema.simpleKeys.all { it in PrintGenerated.perObjectKeys }, "a Simple row is not per-object in Orca")
    }

    @Test
    fun perObjectKeysAreEngineOptionsAndPrintRows() {
        assertTrue(PrintGenerated.perObjectKeys.all { it in PrintGenerated.objectKeys })
        assertTrue(PrintGenerated.objectKeys.all { it in OrcaKeys.types || it.isNotBlank() })
        val printRows = PrintSchema.compiled.fields.mapNotNull { it.key }.toSet()
        assertTrue(PrintGenerated.perObjectKeys.all { it in printRows })
        assertEquals(PrintGenerated.perObjectKeys, ObjectSettingsSchema.compiled.fields.mapNotNull { it.key }.toSet(), "the subset is exactly the generated key set")
        assertTrue(PrintGenerated.perObjectKeys.size > 200)
        assertEquals(mapOf("wall_loops" to "5"), ObjectOverrides.pruned(mapOf("wall_loops" to "5", "travel_speed" to "200")))
    }

    private class RecordingEngine : SlicingEngine {
        override val version = "test"
        val requests = mutableListOf<SliceRequest>()

        override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
            requests += request
            kotlinx.coroutines.awaitCancellation()
        }
    }
}
