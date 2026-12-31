package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ZipWriter
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.project.CheckState
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

/** add-model spec. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val preferences = InMemoryPreferences()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val viewModels = mutableListOf<EditorViewModel>()

    /** Never finishes: a started slice stays in the slicing phase. */
    private val engine = object : SlicingEngine {
        override val version: String = "test"
        override fun slice(request: SliceRequest): Flow<SliceEvent> = flow { awaitCancellation() }
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel() = EditorViewModel(
        threeMf = de.crysxd.pocketknife.feature.project.FakeThreeMf(),
        projectId = null,
        repository = repository,
        profiles = profiles,
        engine = engine,
        arranger = de.crysxd.pocketknife.feature.arrange.FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        background = FakeBackgroundSlicing(notificationsEnabled = true),
        preferences = preferences,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun stl(name: String): String {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        return path
    }

    @Test
    fun `AC1 plus opens a sheet with open file then the three model sites`() {
        val vm = viewModel()
        assertNull(vm.s.addSheet)
        vm.onAddClicked()
        val items = assertNotNull(vm.s.addSheet).sources
        assertEquals(listOf(AddSource.File, AddSource.Printables, AddSource.MakerWorld, AddSource.Thingiverse), items.map { it.source })
        assertEquals(listOf("Open file", "Printables", "MakerWorld", "Thingiverse"), items.map { it.label })
        assertEquals("Add model", vm.s.addButton.accessibilityLabel)
        assertTrue(vm.s.addButton.enabled)
    }

    @Test
    fun `AC1 plus is disabled while slicing and picks are ignored`() {
        val vm = viewModel()
        vm.onFilePicked(source = stl("cube.stl"), fileName = "cube.stl")
        vm.onSliceClicked()
        if (vm.s.notificationExplainer != null) vm.onNotificationExplainerDismissed()
        assertFalse(vm.s.addButton.enabled)
        vm.onAddClicked()
        assertNull(vm.s.addSheet)
        vm.onAddSourcePicked(AddSource.Printables)
        assertNull(vm.s.addSourceSheet)
    }

    @Test
    fun `AC2 AC3 picking a site shows its explanation sheet`() {
        val vm = viewModel()
        vm.onAddSourcePicked(AddSource.Printables)
        val sheet = assertNotNull(vm.s.addSourceSheet)
        assertEquals(AddSource.Printables, sheet.source)
        assertEquals("Get models from Printables", sheet.title)
        assertEquals("Future Factory Mobile Slicer opens Printables in your browser. Download a model there and open it here.", sheet.message)
        assertEquals(listOf("1", "2", "3"), sheet.steps.map { it.number })
        assertEquals(listOf("Find a model on Printables", "Download the STL, 3MF or ZIP", Strings.AddModel.siteStep3Title), sheet.steps.map { it.title })
        assertEquals("Open Printables", sheet.continueLabel)
        assertEquals("Not now", sheet.notNowLabel)
        assertEquals("Don't show this again", sheet.dontShowLabel)
        assertFalse(sheet.dontShowChecked)
    }

    @Test
    fun `AC3 open file sheet names the supported files`() {
        val vm = viewModel()
        vm.onAddSourcePicked(AddSource.File)
        val sheet = assertNotNull(vm.s.addSourceSheet)
        assertEquals("Open a model file", sheet.title)
        assertEquals("Choose file", sheet.continueLabel)
        assertEquals("STL, 3MF and ZIP", sheet.steps.first().detail)
        assertFalse(vm.s.filePicker)
    }

    @Test
    fun `AC4 continue on a site opens it in the browser once`() {
        val vm = viewModel()
        for ((source, url) in listOf(
            AddSource.Printables to Strings.AddModel.PRINTABLES_URL,
            AddSource.MakerWorld to Strings.AddModel.MAKERWORLD_URL,
            AddSource.Thingiverse to Strings.AddModel.THINGIVERSE_URL,
        )) {
            vm.onAddSourcePicked(source)
            vm.onAddSourceContinueClicked()
            assertNull(vm.s.addSourceSheet)
            assertEquals(url, vm.s.openUrl)
            vm.onUrlOpened()
            assertNull(vm.s.openUrl)
        }
        assertFalse(vm.s.filePicker)
    }

    @Test
    fun `AC4 continue on open file shows the system picker`() {
        val vm = viewModel()
        vm.onAddSourcePicked(AddSource.File)
        vm.onAddSourceContinueClicked()
        assertNull(vm.s.addSourceSheet)
        assertTrue(vm.s.filePicker)
        assertNull(vm.s.openUrl)
        vm.onFilePickCancelled()
        assertFalse(vm.s.filePicker)
    }

    @Test
    fun `AC5 dont show again skips the sheet for that source only`() {
        val vm = viewModel()
        vm.onAddSourcePicked(AddSource.MakerWorld)
        vm.onAddSourceDontShowToggled()
        assertTrue(vm.s.addSourceSheet!!.dontShowChecked)
        vm.onAddSourceContinueClicked()
        vm.onUrlOpened()
        assertEquals(setOf("MakerWorld"), preferences.hiddenAddSourceSheets)

        // Persisted: a new editor goes straight to the site.
        val next = viewModel()
        next.onAddSourcePicked(AddSource.MakerWorld)
        assertNull(next.s.addSourceSheet)
        assertEquals(Strings.AddModel.MAKERWORLD_URL, next.s.openUrl)

        // Other sources still explain.
        next.onUrlOpened()
        next.onAddSourcePicked(AddSource.Thingiverse)
        assertNotNull(next.s.addSourceSheet)
    }

    @Test
    fun `AC5 hidden open file sheet goes straight to the picker`() {
        preferences.hiddenAddSourceSheets = setOf("File")
        val vm = viewModel()
        vm.onAddSourcePicked(AddSource.File)
        assertNull(vm.s.addSourceSheet)
        assertTrue(vm.s.filePicker)
    }

    @Test
    fun `AC6 not now closes without storing and resets the checkbox`() {
        val vm = viewModel()
        vm.onAddSourcePicked(AddSource.Printables)
        vm.onAddSourceDontShowToggled()
        vm.onAddSourceDismissed()
        assertNull(vm.s.addSourceSheet)
        assertNull(vm.s.openUrl)
        assertTrue(preferences.hiddenAddSourceSheets.isEmpty())
        vm.onAddSourcePicked(AddSource.Printables)
        assertFalse(vm.s.addSourceSheet!!.dontShowChecked)
    }

    @Test
    fun `AC7 empty plate card starts the open file path`() {
        val vm = viewModel()
        assertNotNull(vm.s.emptyPlate)
        vm.onAddModelClicked()
        assertEquals(AddSource.File, vm.s.addSourceSheet?.source)
    }

    private fun zipWithNestedModels(): String {
        val zip = "$dir/Benchy.zip"
        val box = TestFiles.boxStl(x = 20f, y = 20f, z = 20f)
        Files.writeBytes(zip, ZipWriter.write(listOf(
            "Benchy/parts/b.stl" to box,
            "Benchy/parts/a.STL" to box,
            "Benchy/d.stl" to box,
            "readme.txt" to "hi".encodeToByteArray(),
            "__MACOSX/parts/._a.STL" to "junk".encodeToByteArray(),
        )))
        return zip
    }

    @Test
    fun `zip-picker AC1 a zip with several models opens the picker and imports nothing yet`() {
        val vm = viewModel()
        var finished = 0
        vm.onFilePicked(source = zipWithNestedModels(), fileName = "Benchy.zip", onFinished = { finished++ })
        val picker = assertNotNull(vm.s.zipPicker)
        assertEquals("Benchy.zip", picker.subtitle)
        assertEquals(listOf("parts", "a.STL", "b.stl", "d.stl"), picker.rows.map { it.name })
        assertEquals(0, finished)
        assertNull(vm.s.blockingLoader)
        assertTrue(vm.s.canvas.objects.isEmpty())
        assertTrue(repository.list().isEmpty())
        // Importing stays on: "+" / Open file are disabled.
        vm.onAddModelClicked()
        assertNull(vm.s.addSourceSheet)
    }

    @Test
    fun `zip-picker AC9 import adds only the checked models and releases the source`() {
        val vm = viewModel()
        var finished = 0
        vm.onFilePicked(source = zipWithNestedModels(), fileName = "Benchy.zip", onFinished = { finished++ })
        vm.onZipEntryToggled("Benchy/parts/b.stl")
        vm.onZipEntryToggled("Benchy/d.stl")
        vm.onZipImportClicked()
        assertNull(vm.s.zipPicker)
        assertNull(vm.s.dialog)
        assertEquals(1, finished)
        assertEquals(1, vm.s.canvas.objects.size)
        val project = repository.load(repository.list().single().id)!!
        assertEquals("Benchy", project.name)
        assertEquals(listOf("a"), project.objects.map { it.name })
        assertFalse(Files.exists("$dir/work/import.zip"))
    }

    @Test
    fun `zip-picker AC10 dismissing imports nothing deletes the copy and releases the source`() {
        val vm = viewModel()
        var finished = 0
        vm.onFilePicked(source = zipWithNestedModels(), fileName = "Benchy.zip", onFinished = { finished++ })
        assertTrue(Files.exists("$dir/work/import.zip"))
        vm.onZipPickerDismissed()
        assertNull(vm.s.zipPicker)
        assertEquals(1, finished)
        assertFalse(Files.exists("$dir/work/import.zip"))
        assertTrue(vm.s.canvas.objects.isEmpty())
        assertTrue(repository.list().isEmpty())
        // The importing flag ended: adding works again.
        vm.onAddModelClicked()
        assertNotNull(vm.s.addSourceSheet)
    }

    @Test
    fun `zip-picker intents change the tree`() {
        val vm = viewModel()
        vm.onFilePicked(source = zipWithNestedModels(), fileName = "Benchy.zip")
        vm.onZipFolderExpandToggled("Benchy/parts/")
        assertEquals(listOf("parts", "d.stl"), vm.s.zipPicker!!.rows.map { it.name })
        vm.onZipSelectAllToggled()
        assertEquals(CheckState.Unchecked, vm.s.zipPicker!!.selectAll)
        assertFalse(vm.s.zipPicker!!.importEnabled)
        vm.onZipImportClicked()
        assertNotNull(vm.s.zipPicker)
    }

    @Test
    fun `zip-picker AC1 a zip with exactly one model imports directly`() {
        val vm = viewModel()
        val zip = "$dir/one.zip"
        Files.writeBytes(zip, ZipWriter.write(listOf(
            "x/only.stl" to TestFiles.boxStl(x = 20f, y = 20f, z = 20f),
            "readme.txt" to "hi".encodeToByteArray(),
        )))
        vm.onFilePicked(source = zip, fileName = "one.zip")
        assertNull(vm.s.zipPicker)
        assertNull(vm.s.dialog)
        assertEquals(1, vm.s.canvas.objects.size)
    }

    @Test
    fun `AC9 a zip without models fails with a message`() {
        val vm = viewModel()
        val zip = "$dir/docs.zip"
        Files.writeBytes(zip, ZipWriter.write(listOf("readme.txt" to "hi".encodeToByteArray())))
        vm.onFilePicked(source = zip, fileName = "docs.zip")
        assertEquals(Strings.IMPORT_FAILED_ZIP_NO_MODELS, vm.s.dialog?.message)
        assertNull(vm.s.zipPicker)
        assertTrue(vm.s.canvas.objects.isEmpty())
    }

    @Test
    fun `zip-picker AC8 a zip with too many models opens the picker with the limit hint`() {
        val vm = viewModel()
        val zip = "$dir/many.zip"
        Files.writeBytes(zip, ZipWriter.write((0..100).map { "p$it.stl" to "solid x".encodeToByteArray() }))
        vm.onFilePicked(source = zip, fileName = "many.zip")
        val picker = assertNotNull(vm.s.zipPicker)
        assertFalse(picker.importEnabled)
        assertEquals(Strings.ZipPicker.TOO_MANY, picker.hint)
    }

    @Test
    fun `multi-plate AC32 adding from the Objects sheet closes it so the picker can open`() {
        val vm = viewModel()
        vm.onFilePicked(source = stl("cube.stl"), fileName = "cube.stl")
        preferences.hiddenAddSourceSheets = setOf(AddSource.File.name)
        vm.onObjectsClicked()
        assertNotNull(vm.s.objects)
        vm.onAddSourcePicked(AddSource.File)
        assertNull(vm.s.objects)
        assertTrue(vm.s.filePicker)
        assertNotNull(vm.s.blockingLoader)

        // With the explanation sheet the Objects sheet closes too.
        preferences.hiddenAddSourceSheets = emptySet()
        vm.onFilePickCancelled()
        vm.onObjectsClicked()
        vm.onAddSourcePicked(AddSource.Printables)
        assertNull(vm.s.objects)
        assertNotNull(vm.s.addSourceSheet)
    }
}
