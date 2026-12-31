package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.NativeResult
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.ExportObject
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.NativeThreeMf
import de.crysxd.pocketknife.feature.project.PlateSettings
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.Transform
import de.crysxd.pocketknife.settings.editor.EditRow
import de.crysxd.pocketknife.settings.editor.EditState
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.print.PlateSettingsSession
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

/** Multi-plate (multi-plate spec AC34 to AC38): Plate settings, plate overrides in slicing, 3MF plate settings. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlateSettingsTest {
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
    }

    private fun EditorViewModel.stored(): ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(repository.list().single().id)!!
    }

    /** Project with one model on plate 1 and an empty plate 2 (current). */
    private fun twoPlates(): EditorViewModel = viewModel().also { vm ->
        vm.add("a.stl")
        vm.onPlateMenuClicked()
        vm.onAddPlateClicked()
    }

    private fun EditorViewModel.openSettings(index: Int): SettingsEditor {
        onPlateMenuClicked()
        onPlateSettingsClicked(s.plateMenu!!.rows[index].id)
        return assertNotNull(s.plateSettings)
    }

    private fun EditorViewModel.done(editor: SettingsEditor) {
        editor.onSave()
        dispatcher.scheduler.runCurrent()
        assertNull(s.plateSettings)
    }

    private fun EditState.rows(): List<EditRow> = sections.flatMap { it.rows }

    private fun EditState.row(id: String) = rows().first { it.id == id }

    private fun session(plates: List<String>, slots: Int, settings: Map<String, String> = emptyMap(), applied: MutableList<Pair<String, Map<String, String>>> = mutableListOf()) =
        PlateSettingsSession(
            plateName = "Plate 1",
            defaultName = "Plate 1",
            process = mapOf("print_sequence" to "by layer", "curr_bed_type" to "Cool Plate"),
            settings = settings,
            slots = slots,
            plates = plates,
            facts = ProfileFacts(source = ProfileSource.Custom, nozzleDiameter = 0.4, activePlate = null, extra = emptyMap()),
            apply = { name, next -> applied += name to next; true },
        )

    private fun editorOf(session: PlateSettingsSession) =
        SettingsEditor(scope = CoroutineScope(SupervisorJob() + dispatcher), schema = session.schema, session = session)

    // AC34
    @Test
    fun `AC34 the settings button opens Plate settings of that plate and closes the plate sheet`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        assertEquals("Settings for Plate 1", vm.s.plateMenu!!.rows[0].settingsLabel)
        vm.onPlateSettingsClicked(vm.s.plateMenu!!.rows[0].id)
        assertNull(vm.s.plateMenu)
        val editor = assertNotNull(vm.s.plateSettings)
        assertEquals("Plate settings", editor.state.value.title)
        assertEquals("Plate 1", editor.state.value.caption)
        assertEquals("Plate 1", editor.state.value.row("name").value)
        editor.onCancel()
        dispatcher.scheduler.runCurrent()
    }

    @Test
    fun `AC34 name rules trim fall back to Plate i and cut at 40 characters`() {
        val vm = twoPlates()
        var editor = vm.openSettings(0)
        editor.onTextChanged(rowId = "name", text = "x".repeat(60))
        assertEquals(40, editor.state.value.row("name").value.length)
        editor.onTextChanged(rowId = "name", text = "  Wings  ")
        vm.done(editor)
        assertEquals("Wings", vm.stored().plates[0].name)
        editor = vm.openSettings(1)
        editor.onTextChanged(rowId = "name", text = "   ")
        vm.done(editor)
        assertEquals("Plate 2", vm.stored().plates[1].name)
    }

    // AC35
    @Test
    fun `AC35 bed type only with more than one bed type and sequence rows only with two slots`() {
        val none = editorOf(session(plates = emptyList(), slots = 1)).state.value
        assertTrue(none.rows().none { it.id == PlateSettings.BED_TYPE || it.id == PlateSettings.FIRST_CHOICE || it.id == PlateSettings.OTHER_CHOICE })
        assertEquals(listOf("name", "skirt_start_angle", "print_sequence", "spiral_mode"), none.rows().map { it.id })
        val one = editorOf(session(plates = listOf("Cool Plate"), slots = 1)).state.value
        assertTrue(one.rows().none { it.id == PlateSettings.BED_TYPE })
        val full = editorOf(session(plates = listOf("Cool Plate", "Textured PEI Plate"), slots = 2)).state.value
        assertTrue(full.rows().any { it.id == PlateSettings.BED_TYPE })
        assertTrue(full.rows().any { it.id == PlateSettings.FIRST_CHOICE })
        assertTrue(full.rows().any { it.id == PlateSettings.OTHER_CHOICE })
        assertTrue(full.rows().none { it.id == PlateSettings.FIRST_ORDER }, "the order shows once the choice is Customize")
    }

    @Test
    fun `AC35 an unset row reads Same as process a set row is marked and can be reset`() {
        val applied = mutableListOf<Pair<String, Map<String, String>>>()
        val editor = editorOf(session(plates = listOf("Cool Plate", "Textured PEI Plate"), slots = 2, applied = applied))
        assertEquals("Same as process", editor.state.value.row(PlateSettings.BED_TYPE).value)
        assertFalse(editor.state.value.row(PlateSettings.BED_TYPE).fromLibrary)
        editor.onOptionChosen(rowId = PlateSettings.BED_TYPE, optionId = "Textured PEI Plate")
        editor.state.value.row(PlateSettings.BED_TYPE).let {
            assertTrue(it.fromLibrary, "changed marker")
            assertEquals("Textured PEI Plate", it.value)
        }
        editor.onOptionChosen(rowId = PlateSettings.FIRST_CHOICE, optionId = PlateSettings.CUSTOMIZE)
        assertTrue(editor.state.value.rows().any { it.id == PlateSettings.FIRST_ORDER })
        editor.onResetFieldRequested(PlateSettings.BED_TYPE)
        editor.onPromptConfirmed()
        assertEquals("Same as process", editor.state.value.row(PlateSettings.BED_TYPE).value)
        editor.onSave()
        dispatcher.scheduler.runCurrent()
        val settings = applied.single().second
        assertNull(settings[PlateSettings.BED_TYPE], "a reset row is no setting")
        assertEquals(PlateSettings.CUSTOMIZE, settings[PlateSettings.FIRST_CHOICE])
        assertEquals("1,2", settings[PlateSettings.FIRST_ORDER], "Customize starts with the ascending order")
    }

    // AC36
    @Test
    fun `AC36 settings are saved with the plate and merged into the slice overrides of that plate only`() {
        val vm = twoPlates()
        vm.onPlateMenuDismissed()
        vm.onPlateMenuClicked()
        vm.onPlatePicked(vm.s.plateMenu!!.rows[0].id)
        val editor = vm.openSettings(0)
        editor.onToggled(rowId = PlateSettings.SPIRAL_MODE, on = true)
        editor.onOptionChosen(rowId = PlateSettings.PRINT_SEQUENCE, optionId = "by object")
        vm.done(editor)
        assertEquals(mapOf("spiral_mode" to "1", "print_sequence" to "by object"), vm.stored().plates[0].settings)
        assertEquals(emptyMap(), vm.stored().plates[1].settings)
        vm.onSliceClicked()
        assertEquals("1", sliced.last().overrides["spiral_mode"])
        assertEquals("by object", sliced.last().overrides["print_sequence"], "the plate wins over the project")
        // Plate 2 has no model; a model there slices without the plate 1 settings.
        vm.onPlateMenuClicked()
        vm.onPlatePicked(vm.s.plateMenu!!.rows[1].id)
        vm.add("b.stl")
        vm.onSliceClicked()
        assertNull(sliced.last().overrides["spiral_mode"].takeIf { it == "1" })
        assertNull(sliced.last().overrides["print_sequence"].takeIf { it == "by object" })
    }

    @Test
    fun `AC36 a changed setting makes the result stale and Undo brings the old settings back`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        vm.onPlatePicked(vm.s.plateMenu!!.rows[0].id)
        vm.onSliceClicked()
        assertNotNull(vm.s.preview)
        val editor = vm.openSettings(0)
        editor.onToggled(rowId = PlateSettings.SPIRAL_MODE, on = true)
        vm.done(editor)
        assertNull(vm.s.preview, "the result no longer matches")
        assertEquals("1", vm.stored().plates[0].settings["spiral_mode"])
        vm.onUndo()
        assertEquals(emptyMap(), vm.stored().plates[0].settings)
        assertEquals(2, vm.stored().plates.size, "only the settings step is undone")
    }

    @Test
    fun `AC36 Done without changes is no undo step and keeps the result`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        vm.onPlatePicked(vm.s.plateMenu!!.rows[0].id)
        vm.onSliceClicked()
        val editor = vm.openSettings(0)
        vm.done(editor)
        assertNotNull(vm.s.preview)
    }

    // AC38
    @Test
    fun `AC38 the engine values map to plate settings and back`() {
        val orca = mapOf(
            "curr_bed_type" to "Textured PEI Plate",
            "print_sequence" to "by object",
            "spiral_mode" to "1",
            "skirt_start_angle" to "-90",
            "first_layer_print_sequence" to "2,1",
            "other_layers_print_sequence" to "2,2147483646,1,2",
            "other_layers_print_sequence_nums" to "1",
        )
        val stored = PlateSettings.fromOrca(orca)
        assertEquals("Customize", stored[PlateSettings.FIRST_CHOICE])
        assertEquals("2,1", stored[PlateSettings.FIRST_ORDER])
        assertEquals("1,2", stored[PlateSettings.OTHER_ORDER])
        assertEquals(orca, PlateSettings.toOrca(stored))
        assertEquals(emptyMap(), PlateSettings.fromOrca(mapOf("curr_bed_type" to "Default Plate")))
    }

    @Test
    fun `AC38 NativeThreeMf reads plate settings from the sidecar and sends them on export`() {
        val written = mutableListOf<String>()
        val bridge = object : NativeBridge {
            override val version = "fake"
            override fun slice(workDir: String, modelPath: String?, configPath: String?, overrides: String?, outputPath: String, onProgress: (Int, String) -> Unit) =
                NativeResult(code = 0, error = null, printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0)

            override fun cancel() = Unit

            override fun load3mf(workDir: String, path: String, outDir: String, manifestPath: String): String? {
                Files.writeText(manifestPath, listOf("A", "/o/A.stl", 10.0, 20.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 0).joinToString("\t"))
                Files.writeText(
                    "$manifestPath.json",
                    """{"source":"orca","plates":["P"],"plate_settings":[{"print_sequence":"by object","first_layer_print_sequence":"2,1"}],"objects":[],"filaments":[]}""",
                )
                return null
            }

            override fun export3mfPlate(workDir: String, platePath: String, configPath: String?, overrides: String?, outPath: String): String? {
                written += Files.readText(platePath).orEmpty()
                return null
            }
        }
        val mf = NativeThreeMf(bridge = bridge, workDir = TestFiles.newDir())
        val file = mf.load(path = "x.3mf", outDir = TestFiles.newDir())
        assertEquals(
            listOf(mapOf("print_sequence" to "by object", "first_layer_sequence_choice" to "Customize", "first_layer_print_sequence" to "2,1")),
            file.plateSettings,
        )
        val tmp = TestFiles.newDir()
        val config = "$tmp/config.json".also { Files.writeText(it, "{}") }
        mf.export(
            objects = listOf(ExportObject(name = "A", meshPath = "/o/a.stl", transform = Transform(position = listOf(1.0, 2.0, 3.0)))),
            configPath = config,
            outPath = "$tmp/out.3mf",
            plateNames = listOf("P"),
            plateSettings = file.plateSettings,
        )
        val json = written.single()
        assertTrue("\"plate_settings\":[{\"print_sequence\":\"by object\",\"first_layer_print_sequence\":\"2,1\"}]" in json, json)
    }

    @Test
    fun `AC38 an Orca file brings its plate settings into the project`() {
        val fake = FakeThreeMf(
            objects = listOf(
                de.crysxd.pocketknife.feature.project.ImportedObject(
                    name = "A",
                    meshPath = "$dir/a.stl".also { TestFiles.write(it, TestFiles.boxStl(x = 20f, y = 20f, z = 20f)) },
                    transform = Transform(position = listOf(100.0, 100.0, 0.0)),
                ),
            ),
            plateNames = listOf("Front"),
            plateSettings = listOf(mapOf("spiral_mode" to "1")),
        )
        val vm = EditorViewModel(
            threeMf = fake,
            projectId = null,
            repository = repository,
            profiles = profiles,
            engine = object : SlicingEngine {
                override val version = "test"
                override fun slice(request: SliceRequest): Flow<SliceEvent> = flow { }
            },
            arranger = FakePlateArranger(),
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = dispatcher,
            revealDuration = Duration.ZERO,
        ).also { viewModels += it }
        val path = "$dir/file.3mf".also { Files.writeText(it, "3mf") }
        vm.onFilePicked(source = path, fileName = "file.3mf")
        assertEquals(mapOf("spiral_mode" to "1"), vm.stored().plates.single().settings)
    }
}
