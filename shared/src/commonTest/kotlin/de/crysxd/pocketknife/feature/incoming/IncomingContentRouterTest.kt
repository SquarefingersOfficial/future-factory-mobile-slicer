package de.crysxd.pocketknife.feature.incoming

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/** One test per routing rule of the incoming content router. */
@OptIn(ExperimentalCoroutinesApi::class)
class IncomingContentRouterTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var clock = 10L * 24 * 3_600_000
    private var ids = 0
    private val targets = FakeTargets()
    private val routers = mutableListOf<IncomingContentRouter>()

    private class FakeTargets : IncomingTargets {
        override var editorOpen = false
        override val editorReady get() = editorOpen
        override var acceptsDrop = true
        var openEditorOnNew = false
        val newProjects = mutableListOf<Pair<String, String>>()
        val added = mutableListOf<Pair<String, String>>()
        var finishImmediately = true
        override suspend fun openNewProject(path: String, displayName: String, onFinished: () -> Unit): Boolean {
            newProjects += path to displayName
            if (openEditorOnNew) editorOpen = true
            if (finishImmediately) onFinished()
            return true
        }

        override fun addToOpenProject(path: String, displayName: String, onFinished: () -> Unit): Boolean {
            added += path to displayName
            if (finishImmediately) onFinished()
            return true
        }
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun router() = IncomingContentRouter(
        filesDir = dir,
        importFile = Files::copy,
        ioDispatcher = dispatcher,
        now = { clock },
        newId = { "id${ids++}" },
    ).also { it.bindTargets(targets) }

    private fun source(name: String): String {
        val path = "$dir/outside/$name"
        Files.mkdirs("$dir/outside")
        Files.writeText(path, "data")
        return path
    }

    private fun IncomingContentRouter.received(name: String): String {
        onFileOffered(source = source(name), displayName = name)
        return "$dir/incoming/$clock-id${ids - 1}/$name"
    }

    @Test
    fun classifiesByExtensionCaseInsensitive() {
        assertEquals(IncomingKind.Model, IncomingClassifier.classify("Benchy.STL"))
        assertEquals(IncomingKind.Model, IncomingClassifier.classify("a.b.3mf"))
        for (n in listOf("x.orca_printer", "x.orca_filament", "x.orca_bundle", "x.bbscfg", "x.bbsflmt", "x.json", "X.ZIP")) {
            assertEquals(IncomingKind.Profile, IncomingClassifier.classify(n), n)
        }
        for (n in listOf("x.obj", "stl", "x.pdf", "")) assertEquals(IncomingKind.Unsupported, IncomingClassifier.classify(n), n)
    }

    @Test
    fun modelWithoutProjectOpensNewProject() {
        val router = router()
        val path = router.received("Benchy.stl")
        assertEquals(listOf(path to "Benchy.stl"), targets.newProjects)
        assertNull(router.state.value.dialog)
        assertTrue(targets.added.isEmpty())
        // The temp copy is deleted once the import ended.
        assertFalse(Files.exists(path))
    }

    @Test
    fun modelWithProjectAsksAndKeepsTheCopy() {
        targets.editorOpen = true
        val router = router()
        val path = router.received("Benchy.3mf")
        val dialog = assertNotNull(router.state.value.dialog)
        assertEquals(Strings.Incoming.dialogTitle("Benchy.3mf"), dialog.title)
        assertEquals(listOf("Add to this project", "New project", "Cancel"), listOf(dialog.addLabel, dialog.newProjectLabel, dialog.cancelLabel))
        assertTrue(targets.newProjects.isEmpty() && targets.added.isEmpty())
        assertTrue(Files.exists(path))
    }

    @Test
    fun addImportsIntoTheOpenProject() {
        targets.editorOpen = true
        val router = router()
        val path = router.received("a.stl")
        router.onDialogAddClicked()
        assertEquals(listOf(path to "a.stl"), targets.added)
        assertTrue(targets.newProjects.isEmpty())
        assertNull(router.state.value.dialog)
        assertFalse(Files.exists(path))
    }

    @Test
    fun newProjectFromDialog() {
        targets.editorOpen = true
        val router = router()
        val path = router.received("a.stl")
        router.onDialogNewProjectClicked()
        assertEquals(listOf(path to "a.stl"), targets.newProjects)
        assertTrue(targets.added.isEmpty())
        assertNull(router.state.value.dialog)
        assertFalse(Files.exists(path))
    }

    @Test
    fun cancelStoresNothingAndDeletesTheCopy() {
        targets.editorOpen = true
        val router = router()
        val path = router.received("a.stl")
        router.onDialogCancelled()
        assertTrue(targets.added.isEmpty() && targets.newProjects.isEmpty())
        assertNull(router.state.value.dialog)
        assertFalse(Files.exists(path))
    }

    @Test
    fun profileFileBecomesPendingRoute() {
        val router = router()
        val path = router.received("printer.orca_printer")
        assertTrue(router.state.value.profileImportRequests.isEmpty(), "waits for the batch window")
        dispatcher.scheduler.advanceTimeBy(1_100)
        val state = router.state.value
        assertEquals(path.removePrefix("$dir/"), state.profileImportRequest)
        assertEquals("printer.orca_printer", state.profileImportName)
        assertTrue(Files.exists(path))
        assertTrue(targets.newProjects.isEmpty())
        router.onProfileImportConsumed()
        assertNull(router.state.value.profileImportRequest)
        assertFalse(Files.exists(path))
    }

    @Test
    fun profileFilesThatArriveTogetherAreOneRequest() {
        val router = router()
        val b = router.received("b.orca_printer")
        dispatcher.scheduler.advanceTimeBy(500)
        val a = router.received("a.orca_filament")
        dispatcher.scheduler.advanceTimeBy(500)
        assertTrue(router.state.value.profileImportRequests.isEmpty(), "the window restarts with every file")
        dispatcher.scheduler.advanceTimeBy(600)
        val state = router.state.value
        assertEquals(listOf(a, b).map { it.removePrefix("$dir/") }, state.profileImportRequests)
        assertEquals(listOf("a.orca_filament", "b.orca_printer"), state.profileImportNames)
        // A later file is a new request; the unanswered one goes.
        val c = router.received("c.orca_printer")
        dispatcher.scheduler.advanceTimeBy(1_100)
        assertEquals(listOf(c.removePrefix("$dir/")), router.state.value.profileImportRequests)
        assertFalse(Files.exists(a))
        router.onProfileImportConsumed()
        assertFalse(Files.exists(c))
    }

    @Test
    fun unsupportedFileShowsToastAndCopiesNothing() {
        val router = router()
        router.onFileOffered(source = source("notes.pdf"), displayName = "notes.pdf")
        assertEquals(Strings.Incoming.UNSUPPORTED, router.state.value.toast?.message)
        assertFalse(Files.exists("$dir/incoming") && Files.list("$dir/incoming").isNotEmpty())
        // The platform may also hand over an already copied file: it is deleted.
        Files.mkdirs("$dir/incoming/$clock-x")
        Files.writeText("$dir/incoming/$clock-x/n.pdf", "x")
        router.onFileReceived(relativePath = "incoming/$clock-x/n.pdf", displayName = "n.pdf")
        assertFalse(Files.exists("$dir/incoming/$clock-x/n.pdf"))
    }

    @Test
    fun copyFailureShowsToast() {
        val router = router()
        router.onFileOffered(source = "$dir/missing/a.stl", displayName = "a.stl")
        // importFile (Files::copy) throws on a missing source.
        assertEquals(Strings.Incoming.receiveFailed("a.stl"), router.state.value.toast?.message)
        assertTrue(targets.newProjects.isEmpty())
    }

    @Test
    fun secondFileReplacesThePendingOne() {
        targets.editorOpen = true
        val router = router()
        val first = router.received("one.stl")
        clock += 1
        val second = router.received("two.stl")
        assertEquals(Strings.Incoming.dialogTitle("two.stl"), router.state.value.dialog?.title)
        assertFalse(Files.exists(first))
        assertTrue(Files.exists(second))
        router.onDialogAddClicked()
        assertEquals(listOf(second to "two.stl"), targets.added)
    }

    @Test
    fun fileBeforeHostsAreBoundWaits() {
        val router = IncomingContentRouter(filesDir = dir, importFile = Files::copy, ioDispatcher = dispatcher, now = { clock }, newId = { "id${ids++}" })
        router.onFileOffered(source = source("a.stl"), displayName = "a.stl")
        assertTrue(targets.newProjects.isEmpty())
        router.bindTargets(targets)
        assertEquals(listOf("a.stl"), targets.newProjects.map { it.second })
    }

    @Test
    fun staleTempFilesAreDeletedAtStart() {
        val day = 24 * 3_600_000L
        Files.mkdirs("$dir/incoming/${clock - 2 * day}-old")
        Files.writeText("$dir/incoming/${clock - 2 * day}-old/a.stl", "x")
        Files.mkdirs("$dir/incoming/${clock - 1000}-fresh")
        Files.writeText("$dir/incoming/${clock - 1000}-fresh/a.stl", "x")
        router()
        assertFalse(Files.exists("$dir/incoming/${clock - 2 * day}-old"))
        assertTrue(Files.exists("$dir/incoming/${clock - 1000}-fresh/a.stl"))
    }

    private fun zipSource(name: String, vararg entries: String): String {
        val path = "$dir/outside/$name"
        Files.mkdirs("$dir/outside")
        Files.writeBytes(path, de.crysxd.pocketknife.core.ZipWriter.write(entries.map { it to "data".encodeToByteArray() }))
        return path
    }

    // add-model AC10
    @Test
    fun `AC10 zip with models opens as a model`() {
        val router = router()
        router.onFileOffered(source = zipSource("parts.zip", "a.stl", "b/c.3mf", "readme.txt"), displayName = "parts.zip")
        dispatcher.scheduler.advanceTimeBy(1_100)
        assertEquals(listOf("parts.zip"), targets.newProjects.map { it.second })
        assertTrue(router.state.value.profileImportRequests.isEmpty())
    }

    // add-model AC10
    @Test
    fun `AC10 zip without models stays a profile bundle`() {
        val router = router()
        router.onFileOffered(source = zipSource("bundle.zip", "printer/a.json", "bundle_structure.json"), displayName = "bundle.zip")
        dispatcher.scheduler.advanceTimeBy(1_100)
        assertTrue(targets.newProjects.isEmpty())
        assertEquals(listOf("bundle.zip"), router.state.value.profileImportNames)
    }

    // ---- Drop on the window (mac spec AC15) ----

    private fun IncomingContentRouter.drop(vararg names: String) =
        onFilesDropped(files = names.mapNotNull { importDropped(source = source(it), displayName = it) }, offered = names.size)

    @Test
    fun droppedModelStartsAProjectWhenNoneIsOpen() {
        router().drop("cube.stl")
        assertEquals(listOf("cube.stl"), targets.newProjects.map { it.second })
    }

    @Test
    fun droppedModelsWithoutA3mfAreAddedWithoutAQuestion() {
        targets.editorOpen = true
        val router = router()
        router.drop("b.stl", "a.STL")
        assertNull(router.state.value.dialog)
        assertEquals(listOf("a.STL", "b.stl"), targets.added.map { it.second })
        assertTrue(targets.newProjects.isEmpty())
        router.drop("whole.3MF")
        assertEquals(Strings.Incoming.dialogTitle("whole.3MF"), router.state.value.dialog?.title)
    }

    @Test
    fun droppedModelsAreOneQuestionAndAllAreAdded() {
        targets.editorOpen = true
        val router = router()
        router.drop("b.stl", "a.3mf", "c.stl")
        assertEquals(Strings.Incoming.dialogTitle(3), router.state.value.dialog?.title)
        assertFalse(router.acceptsDrop(), "not behind the question")
        router.onDialogAddClicked()
        assertEquals(listOf("a.3mf", "b.stl", "c.stl"), targets.added.map { it.second })
        assertNull(router.state.value.dialog)
        assertTrue(targets.added.none { Files.exists(it.first) }, "the copies are gone")
    }

    @Test
    fun droppedModelsWithoutAProjectEndInOneProject() {
        targets.openEditorOnNew = true
        router().drop("a.stl", "b.stl")
        assertEquals(listOf("a.stl"), targets.newProjects.map { it.second })
        assertEquals(listOf("b.stl"), targets.added.map { it.second })
    }

    @Test
    fun cancelledDropLeavesNothingBehind() {
        targets.editorOpen = true
        val router = router()
        router.drop("a.3mf", "b.stl")
        router.onDialogCancelled()
        assertTrue(targets.added.isEmpty() && targets.newProjects.isEmpty())
        assertTrue(Files.list("$dir/incoming").isEmpty())
    }

    @Test
    fun droppedUnsupportedFilesAreNamedInAToast() {
        val router = router()
        router.drop("notes.txt")
        assertEquals(Strings.Incoming.UNSUPPORTED, router.state.value.toast?.message)
        router.drop("notes.txt", "cube.stl")
        assertEquals(Strings.Incoming.SOME_UNSUPPORTED, router.state.value.toast?.message)
        assertEquals(listOf("cube.stl"), targets.newProjects.map { it.second })
    }

    @Test
    fun noDropWhereTheEditorTakesNone() {
        targets.acceptsDrop = false
        assertFalse(router().acceptsDrop())
    }
}
