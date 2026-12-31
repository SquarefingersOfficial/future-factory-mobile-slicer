package de.crysxd.pocketknife.feature.profileimport

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.incoming.IncomingContentRouter
import de.crysxd.pocketknife.feature.incoming.IncomingTargets
import de.crysxd.pocketknife.profiles.importer.ImportLimits
import de.crysxd.pocketknife.profiles.importer.ProfileImporter
import de.crysxd.pocketknife.profiles.importer.fixture
import de.crysxd.pocketknife.profiles.importer.presetJson
import de.crysxd.pocketknife.profiles.importer.tempFile
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per AC the import view model owns (profile-import spec AC1, AC5, AC7, AC9, AC10, AC11). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileImportViewModelTest {
    private val main = UnconfinedTestDispatcher()
    private val filesDir = TestFiles.newDir()
    private val voron = fixture("Voron 2.4.orca_printer")

    private class Targets(override var editorOpen: Boolean) : IncomingTargets {
        override val editorReady get() = editorOpen
        override val acceptsDrop get() = true
        override suspend fun openNewProject(path: String, displayName: String, onFinished: () -> Unit) = true
        override fun addToOpenProject(path: String, displayName: String, onFinished: () -> Unit) = true
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(main)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private class Harness(
        val repos: Repos,
        val router: IncomingContentRouter,
        val targets: Targets,
        val vm: ProfileImportViewModel,
    ) {
        val state get() = vm.state.value
        val rows get() = state.groups.flatMap { it.rows }
    }

    private fun harness(
        io: CoroutineDispatcher = main,
        editorOpen: Boolean = true,
        limits: ImportLimits = ImportLimits(),
    ): Harness {
        val repos = Repos(library = sharedTestLibrary, io = io)
        val importer = ProfileImporter(
            library = sharedTestLibrary,
            printers = repos.printers,
            filaments = repos.filaments,
            prints = repos.prints,
            io = io,
            limits = limits,
        )
        val targets = Targets(editorOpen)
        val router = IncomingContentRouter(filesDir = filesDir, importFile = Files::copy, ioDispatcher = main).also { it.bindTargets(targets) }
        val vm = ProfileImportViewModel(
            importer = importer,
            incoming = router,
            filesDir = filesDir,
            importFile = Files::copy,
            ioDispatcher = main,
        )
        return Harness(repos = repos, router = router, targets = targets, vm = vm)
    }

    @Test
    fun `AC1 a file shows Reading and then the list grouped Printers Filaments Print settings with everything ticked`() = runTest(main) {
        val h = harness()
        val phases = mutableListOf<ImportPhase>()
        backgroundScope.launch(main) { h.vm.state.collect { phases += it.phase } }
        h.vm.onFileOpened(voron)
        assertEquals(listOf(ImportPhase.Closed, ImportPhase.Reading, ImportPhase.Choosing), phases.distinct())
        assertEquals(listOf("Printers", "Filaments", "Process"), h.state.groups.map { it.title })
        assertTrue(h.rows.isNotEmpty() && h.rows.all { it.checked && it.enabled })
        assertEquals(h.rows.size, h.state.importCount)
        assertEquals("Import ${h.rows.size}", h.state.importLabel)
        assertTrue(h.state.importEnabled)
        assertEquals("Voron 2.4.orca_printer", h.state.fileName)
        assertEquals("${h.rows.size} presets", h.state.fileSubtitle)
        val printer = h.state.groups.first().rows.single()
        assertEquals("0.4 mm nozzle · 300 × 295 mm", printer.detail)
        assertNotNull(printer.basedOn)
    }

    @Test
    fun `AC1 toggling rows updates the count and the button and nothing ticked disables it`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(voron)
        val total = h.state.importCount
        h.vm.onToggle(h.rows.first().id)
        assertFalse(h.rows.first().checked)
        assertEquals(total - 1, h.state.importCount)
        assertEquals("Import ${total - 1}", h.state.importLabel)
        h.rows.drop(1).forEach { h.vm.onToggle(it.id) }
        assertEquals(0, h.state.importCount)
        assertFalse(h.state.importEnabled)
        assertEquals("Import", h.state.importLabel)
        h.vm.onImportClicked()
        assertEquals(ImportPhase.Choosing, h.state.phase, "N = 0 does nothing")
    }

    @Test
    fun `AC4 the skipped settings disclosure lists sorted raw keys and is hidden when there are none`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(tempFile("skip.json", presetJson(name = "A", extra = listOf("\"silent_mode\": \"1\"", "\"made_up_key\": \"2\""))))
        val skipped = assertNotNull(h.state.skipped)
        assertEquals(listOf("made_up_key", "silent_mode"), skipped.keys)
        assertEquals("2 settings skipped", skipped.title)
        assertFalse(skipped.expanded)
        h.vm.onSkippedToggled()
        assertTrue(h.state.skipped!!.expanded)
        h.vm.onFileOpened(tempFile("clean.json", presetJson(name = "B", extra = listOf("\"layer_height\": \"0.3\""))))
        assertNull(h.state.skipped)
    }

    @Test
    fun `AC5 a name clash offers Keep both preselected and Replace with a note and Replace overwrites`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(tempFile("a.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.3\""))))
        h.vm.onImportClicked()
        h.vm.onDone()
        h.vm.onFileOpened(tempFile("b.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.12\""))))
        val row = h.rows.single()
        val conflict = assertNotNull(row.conflict)
        assertFalse(conflict.replaceSelected)
        assertEquals("Adds “Mine (2)”", conflict.note)
        h.vm.onConflictChosen(id = row.id, replace = true)
        assertEquals("Overwrites your print profile", h.rows.single().conflict!!.note)
        h.vm.onImportClicked()
        assertEquals(listOf("Mine"), h.repos.prints.profiles.value.map { it.name })
        h.vm.onDone()
        // Keep both: a copy "(2)".
        h.vm.onFileOpened(tempFile("c.json", presetJson(name = "Mine", extra = listOf("\"layer_height\": \"0.2\""))))
        h.vm.onImportClicked()
        assertEquals(setOf("Mine", "Mine (2)"), h.repos.prints.profiles.value.map { it.name }.toSet())
    }

    @Test
    fun `AC12 an identical profile shows Already imported unticked and disabled`() = runTest(main) {
        val h = harness()
        val path = tempFile("a.json", presetJson(name = "Same", extra = listOf("\"layer_height\": \"0.3\"")))
        h.vm.onFileOpened(path)
        h.vm.onImportClicked()
        h.vm.onDone()
        h.vm.onFileOpened(path)
        val row = h.rows.single()
        assertEquals("Already imported", row.statusText)
        assertFalse(row.checked)
        assertFalse(row.enabled)
        assertEquals(0, h.state.importCount)
    }

    @Test
    fun `AC3 a preset with a missing parent is a disabled warning row`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(tempFile("m.json", presetJson(name = "Orphan", inherits = "Nothing Like It")))
        val row = h.rows.single()
        assertTrue(row.warning)
        assertEquals("Skipped: based on Nothing Like It, which Future Factory Mobile Slicer doesn't have", row.statusText)
        assertFalse(row.checked)
        assertEquals(0, h.state.importCount)
    }

    @Test
    fun `AC11 a system printer in the bundle is a ticked row from the library and Already added once stored`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(fixture("Bambu Lab A1 mini 0.2 nozzle.orca_printer"))
        val printers = h.state.groups.first()
        assertEquals("Printers", printers.title)
        val row = printers.rows.single()
        assertEquals("Bambu Lab A1 mini", row.title)
        assertEquals("From the library", row.detail)
        assertNull(row.basedOn)
        assertTrue(row.checked)
        assertTrue(row.enabled)
        assertNull(row.statusText)
        h.vm.onImportClicked()
        h.vm.onDone()
        h.vm.onFileOpened(fixture("Bambu Lab A1 mini 0.2 nozzle.orca_printer"))
        val again = h.state.groups.first().rows.single()
        assertEquals("Already added", again.statusText)
        assertFalse(again.checked)
        assertFalse(again.enabled)
    }

    @Test
    fun `AC7 each error names its reason and stores nothing`() = runTest(main) {
        val h = harness(limits = ImportLimits(maxFileBytes = 200))
        h.vm.onFileOpened(tempFile("empty.json", "{}"))
        assertEquals(ImportPhase.Failed, h.state.phase)
        assertEquals("Not a profile bundle", h.state.errorTitle)
        h.vm.onFileOpened(tempFile("broken.zip", ByteArray(100) { 7 }))
        assertEquals("Can't read this file", h.state.errorTitle)
        assertTrue(h.state.errorMessage.isNotEmpty())
        h.vm.onFileOpened(voron)
        assertEquals("File is too big", h.state.errorTitle)
        assertEquals("OK", h.state.okLabel)
        assertEquals("How to export", h.state.howToExportLabel)
        // An unsupported extension picked in the file picker is a "Not a profile bundle" too.
        h.vm.onFilePicked(source = tempFile("x.txt", "hello"), fileName = "x.txt")
        assertEquals("Not a profile bundle", h.state.errorTitle)
        assertEquals(emptyList(), h.repos.prints.profiles.value + h.repos.filaments.profiles.value)
        h.vm.onDone()
        assertEquals(ImportPhase.Closed, h.state.phase)
    }

    @Test
    fun `AC7 How to export opens the help screen and Choose file asks for the picker and a picked file is read`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(tempFile("empty.json", "{}"))
        h.vm.onHowToExport()
        assertEquals(ImportPhase.Help, h.state.phase)
        assertEquals(4, h.state.help.steps.size)
        h.vm.onChooseFile()
        assertTrue(h.state.filePicker)
        h.vm.onFilePickCancelled()
        assertFalse(h.state.filePicker)
        assertEquals(ImportPhase.Help, h.state.phase, "cancelling the picker stays on the help screen")
        h.vm.onChooseFile()
        h.vm.onFilePicked(source = voron, fileName = "Voron 2.4.orca_printer")
        assertFalse(h.state.filePicker)
        assertEquals(ImportPhase.Choosing, h.state.phase)
        assertEquals(emptyList(), Files.list("$filesDir/incoming").filter { it.contains("-") && Files.list(it).isNotEmpty() }, "the copy is removed")
    }

    @Test
    fun `the page stack pushes each page once and a new flow starts a new stack`() = runTest(main) {
        val h = harness(editorOpen = true)
        h.vm.onFileOpened(voron)
        assertEquals(listOf(ImportPhase.Reading, ImportPhase.Choosing), h.state.pages.map { it.phase })
        h.vm.onImportClicked()
        assertEquals(listOf(ImportPhase.Reading, ImportPhase.Choosing, ImportPhase.Done), h.state.pages.map { it.phase }, "Importing stays on the list page")
        assertEquals(listOf(0, 1, 2), h.state.pages.map { it.index })
        h.vm.onDone()
        assertEquals(3, h.state.pages.size, "kept while the cover slides away")
        h.vm.onFileOpened(tempFile("empty.json", "{}"))
        h.vm.onHowToExport()
        assertEquals(listOf(ImportPhase.Reading, ImportPhase.Failed, ImportPhase.Help), h.state.pages.map { it.phase })
        assertEquals(h.state.title, h.state.pages.last().title)
        assertTrue(h.state.pages.first().title != h.state.pages.last().title, "help has its own title")
    }

    @Test
    fun `AC9 inside a project Done shows the count and a single Done closes and outside a project a toast`() = runTest(main) {
        val inside = harness(editorOpen = true)
        inside.vm.onFileOpened(voron)
        val count = inside.state.importCount
        inside.vm.onImportClicked()
        assertEquals(ImportPhase.Done, inside.state.phase)
        assertEquals("$count profiles imported", inside.state.doneTitle)
        assertEquals("Done", inside.state.doneLabel)
        assertTrue(inside.repos.printers.profiles.value.isNotEmpty())
        inside.vm.onDone()
        assertEquals(ImportPhase.Closed, inside.state.phase)

        val outside = harness(editorOpen = false)
        outside.vm.onFileOpened(voron)
        outside.vm.onImportClicked()
        assertEquals(ImportPhase.Closed, outside.state.phase)
        assertEquals("$count profiles imported", outside.router.state.value.toast?.message)
    }

    @Test
    fun `Cancel is disabled and ignored while importing`() = runTest(main) {
        val io = StandardTestDispatcher(testScheduler)
        val h = harness(io = io)
        h.vm.onFileOpened(voron)
        advanceUntilIdle()
        assertEquals(ImportPhase.Choosing, h.state.phase)
        assertTrue(h.state.cancelEnabled)
        h.vm.onImportClicked()
        assertEquals(ImportPhase.Importing, h.state.phase)
        assertFalse(h.state.cancelEnabled)
        assertEquals("Importing…", h.state.importLabel)
        h.vm.onCancel()
        h.vm.onToggle(h.rows.first().id)
        assertEquals(ImportPhase.Importing, h.state.phase)
        advanceUntilIdle()
        assertEquals(ImportPhase.Done, h.state.phase)
        assertTrue(h.repos.printers.profiles.value.isNotEmpty())
    }

    @Test
    fun `a second file replaces the open import`() = runTest(main) {
        val io = StandardTestDispatcher(testScheduler)
        val h = harness(io = io)
        h.vm.onFileOpened(voron)
        h.vm.onFileOpened(fixture("Satsuma 180 0.4 nozzle.orca_printer"))
        advanceUntilIdle()
        assertEquals("Satsuma 180 0.4 nozzle.orca_printer", h.state.fileName)
        assertEquals("Satsuma 180 0.4 nozzle", h.state.groups.first().rows.single().title)
        h.vm.onFileOpened(voron)
        advanceUntilIdle()
        assertEquals("Voron 2.4", h.state.groups.first().rows.single().title)
    }

    @Test
    fun `back or swipe is Cancel and stores nothing`() = runTest(main) {
        val h = harness()
        h.vm.onFileOpened(voron)
        h.vm.onToggle(h.rows.first().id)
        h.vm.onCancel()
        assertEquals(ImportPhase.Closed, h.state.phase)
        assertEquals(emptyList(), h.repos.printers.profiles.value + h.repos.filaments.profiles.value)
        h.vm.onFileOpened(voron)
        assertTrue(h.rows.all { it.checked }, "a fresh list starts all ticked")
    }

    @Test
    fun `AC10 a profile file from the OS opens the import and is consumed`() = runTest(main) {
        val h = harness()
        val relative = "incoming/1-x/Voron 2.4.orca_printer"
        Files.mkdirs("$filesDir/incoming/1-x")
        Files.copy(voron, "$filesDir/$relative")
        h.router.onFileReceived(relativePath = relative, displayName = "Voron 2.4.orca_printer")
        main.scheduler.advanceTimeBy(1_100)
        assertEquals(ImportPhase.Choosing, h.state.phase)
        assertEquals("Voron 2.4.orca_printer", h.state.fileName)
        assertNull(h.router.state.value.profileImportRequest)
    }

    @Test
    fun `AC13 several picked files are one import and an unreadable one is named in the subtitle`() = runTest(main) {
        val h = harness()
        val satsuma = fixture("Satsuma 180 0.4 nozzle.orca_printer")
        h.vm.onFilesPicked(
            sources = listOf(voron, satsuma, tempFile("junk.orca_printer", ByteArray(40) { 9 })),
            names = listOf("Voron 2.4.orca_printer", "Satsuma 180 0.4 nozzle.orca_printer", "junk.orca_printer"),
        )
        assertEquals(ImportPhase.Choosing, h.state.phase)
        assertEquals("3 files", h.state.fileName)
        assertEquals(2, h.state.groups.first().rows.size)
        assertTrue(h.state.fileSubtitle.endsWith("1 file could not be read"), h.state.fileSubtitle)
    }

    @Test
    fun `AC10 the list entry points ask for the picker and the help screen`() = runTest(main) {
        val h = harness()
        assertFalse(h.state.visible)
        h.vm.onChooseFile()
        assertTrue(h.state.filePicker)
        assertFalse(h.state.visible, "the bare picker shows no import screen")
        h.vm.onFilePickCancelled()
        assertEquals(ImportPhase.Closed, h.state.phase)
        h.vm.onHowToExport()
        assertEquals(ImportPhase.Help, h.state.phase)
        h.vm.onCancel()
        assertEquals(ImportPhase.Closed, h.state.phase)
        assertEquals("Import from Orca or Bambu Studio", Strings.ProfileImport.MENU_ITEM)
    }

    // ---- Profile import is free (pro spec AC8) ----

    private fun receiveBundle(h: Harness) {
        val relative = "incoming/1-x/Voron 2.4.orca_printer"
        Files.mkdirs("$filesDir/incoming/1-x")
        Files.copy(voron, "$filesDir/$relative")
        h.router.onFileReceived(relativePath = relative, displayName = "Voron 2.4.orca_printer")
        main.scheduler.advanceTimeBy(1_100)
    }

    @Test
    fun `AC8 the file picker of the add menu opens at once without Pro`() = runTest(main) {
        val h = harness()
        h.vm.onChooseFile()
        assertTrue(h.state.filePicker)
    }

    @Test
    fun `AC8 a bundle from another app opens at once without Pro`() = runTest(main) {
        val h = harness()
        receiveBundle(h)
        assertEquals(ImportPhase.Choosing, h.state.phase)
        assertEquals("Voron 2.4.orca_printer", h.state.fileName)
        assertTrue(h.router.state.value.profileImportRequests.isEmpty(), "consumed once read")
    }
}
