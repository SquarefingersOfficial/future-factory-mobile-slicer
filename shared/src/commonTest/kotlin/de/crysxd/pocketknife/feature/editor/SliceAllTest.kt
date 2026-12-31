package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.formatGrams
import de.crysxd.pocketknife.core.formatPrintTime
import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.time.Duration.Companion.minutes

/** Multi-plate (multi-plate spec AC9 to AC14): the split Slice button and Slice all. */
@OptIn(ExperimentalCoroutinesApi::class)
class SliceAllTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { 1L })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val sliced = mutableListOf<SliceRequest>()
    private val background = FakeBackgroundSlicing(notificationsEnabled = true)

    /** When true every slice waits for [release]; [gates] has one entry per started slice. */
    private var gated = false
    private val gates = mutableListOf<CompletableDeferred<Unit>>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun release(index: Int) = gates[index].complete(Unit)

    private fun viewModel() = EditorViewModel(
        threeMf = FakeThreeMf(),
        projectId = null,
        repository = repository,
        profiles = profiles,
        engine = object : SlicingEngine {
            override val version = "test"
            override fun slice(request: SliceRequest): Flow<SliceEvent> = flow {
                sliced += request
                if (gated) CompletableDeferred<Unit>().also { gates += it }.await()
                Files.writeText(request.outputPath, "G1 X1 E1\n")
                emit(SliceEvent.Completed(gcodePath = request.outputPath, printTime = (60 + sliced.size).minutes, filamentGrams = 14.2, filamentMillimetres = 1000.0))
            }
        },
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        background = background,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun EditorViewModel.add(name: String, x: Float = 20f) {
        val path = "$dir/$name"
        TestFiles.write(path, TestFiles.boxStl(x = x, y = 20f, z = 20f))
        onFilePicked(source = path, fileName = name)
        onArrangeDone()
    }

    private fun EditorViewModel.pick(index: Int) {
        onPlateMenuClicked()
        onPlatePicked(s.plateMenu!!.rows[index].id)
    }

    private fun EditorViewModel.addPlate() {
        onPlateMenuClicked()
        onAddPlateClicked()
    }

    /** Plates "Plate 1" (a) and "Plate 2" (b), plate 1 current. */
    private fun twoPlates(): EditorViewModel = viewModel().also { vm ->
        vm.add("a.stl")
        vm.addPlate()
        vm.add("b.stl")
        vm.pick(0)
    }

    private fun EditorViewModel.statuses(): List<String> {
        onPlateMenuClicked()
        // Sliced rows carry a check (Success tone) instead of a "Sliced" prefix; tests read them as "Sliced · <time> · <grams>".
        val rows = s.plateMenu!!.rows.map { if (it.statusTone == Tone.Success) "Sliced \u00b7 ${it.status}" else it.status }
        onPlateMenuDismissed()
        return rows
    }

    @Test
    fun `AC9 one plate has a plain Slice button and two plates a split one with the menu`() {
        val vm = viewModel()
        vm.add("a.stl")
        assertFalse(vm.s.sliceButton!!.split)
        vm.onSliceMenuClicked()
        assertNull(vm.s.sliceButton!!.menu, "no arrow with one plate")
        vm.addPlate()
        vm.add("b.stl")
        val button = vm.s.sliceButton!!
        assertTrue(button.split)
        assertEquals("More slice options", button.moreLabel)
        assertNull(button.menu)
        vm.onSliceMenuClicked()
        val menu = assertNotNull(vm.s.sliceButton!!.menu)
        assertEquals("Slice this plate", menu.thisLabel)
        assertEquals("Plate 2", menu.thisSubtitle)
        assertEquals("Slice all 2 plates", menu.allLabel)
        assertEquals("One after the other; switch plates to see each result", menu.allSubtitle)
        vm.onSliceMenuDismissed()
        assertNull(vm.s.sliceButton!!.menu)
        // Slice this plate = the main part's intent.
        vm.onSliceMenuClicked()
        vm.onSliceClicked()
        assertNull(vm.s.sliceButton?.menu)
        assertEquals(1, sliced.size)
        assertNotNull(vm.s.preview)
    }

    @Test
    fun `AC10 Slice all slices one engine run per plate and skips empty and sliced plates`() {
        val vm = twoPlates()
        vm.addPlate()
        vm.pick(0)
        // Plate 2 is sliced before; plate 3 is empty.
        vm.pick(1)
        vm.onSliceClicked()
        assertEquals(1, sliced.size)
        vm.pick(0)
        vm.onSliceMenuClicked()
        vm.onSliceAllClicked()
        assertEquals(2, sliced.size, "only plate 1 was left to slice")
        assertEquals(listOf(true, true, false), listOf(0, 1, 2).map { i -> vm.statuses()[i].startsWith("Sliced") })
        assertEquals("Empty", vm.statuses()[2])
        // The shown plate got the preview, the other plate still has its own result.
        assertNotNull(vm.s.preview)
        vm.pick(1)
        assertNotNull(vm.s.preview)
        assertEquals(2, sliced.size)
    }

    @Test
    fun `AC10 results land in each plate slot and a plate keeps its own result`() {
        val vm = twoPlates()
        vm.onSliceAllClicked()
        assertEquals(2, sliced.size)
        val first = vm.statuses()
        assertTrue(first.all { it.startsWith("Sliced · ") }, first.toString())
        assertTrue(first[0] != first[1], "each plate has its own time: $first")
        vm.pick(1)
        assertNotNull(vm.s.preview, "no re-slice when switching")
        assertEquals(2, sliced.size)
    }

    @Test
    fun `AC10 a plate with a model outside the bed is marked Failed and the run continues`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.addPlate()
        vm.add("big.stl", x = 900f)
        vm.addPlate()
        vm.add("c.stl")
        vm.pick(0)
        vm.onSliceAllClicked()
        assertEquals(2, sliced.size, "plates 1 and 3 were sliced")
        val rows = vm.statuses()
        assertTrue(rows[0].startsWith("Sliced"))
        assertEquals("Failed", rows[1])
        assertTrue(rows[2].startsWith("Sliced"))
        assertEquals("1 of 3 plates sliced".takeIf { false } ?: "2 of 3 plates sliced", vm.s.toast?.message)
    }

    @Test
    fun `AC10 the plate on screen outside the bed gets the Arrange dialog and nothing starts`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.addPlate()
        vm.add("big.stl", x = 900f)
        vm.onSliceAllClicked()
        assertNotNull(vm.s.outsideBedDialog)
        assertTrue(sliced.isEmpty())
        assertNull(vm.s.progress)
    }

    @Test
    fun `AC11 the card shows plate i of m and rows with status and the dropdown is off`() {
        gated = true
        val vm = twoPlates()
        vm.onSliceAllClicked()
        val card = assertNotNull(vm.s.progress)
        assertEquals("Slicing plate 1 of 2", card.title)
        assertTrue(card.stage.startsWith("Plate 1"), card.stage)
        assertEquals("Cancel", card.cancelLabel)
        assertEquals(listOf("Slicing…", "Waiting"), card.rows.map { it.status })
        assertEquals(listOf(Tone.Accent, Tone.Neutral), card.rows.map { it.tone })
        assertEquals(listOf("Plate 1", "Plate 2"), card.rows.map { it.name })
        assertFalse(vm.s.plateSwitcher!!.enabled)
        assertNull(vm.s.sliceButton)
        release(0)
        val second = assertNotNull(vm.s.progress)
        assertEquals("Slicing plate 2 of 2", second.title)
        assertEquals(Tone.Success, second.rows[0].tone)
        assertTrue(second.rows[0].status.isNotEmpty())
        assertEquals("Slicing…", second.rows[1].status)
        assertEquals(0.5f, second.fraction!!, 0.1f)
        release(1)
        assertNull(vm.s.progress)
        assertTrue(vm.s.plateSwitcher!!.enabled)
    }

    @Test
    fun `AC12 Cancel stops the running plate and keeps the finished ones`() {
        gated = true
        val vm = twoPlates()
        vm.onSliceAllClicked()
        release(0)
        vm.onCancelClicked()
        assertNull(vm.s.progress)
        assertNotNull(vm.s.preview, "plate 1 finished and is shown")
        val rows = vm.statuses()
        assertTrue(rows[0].startsWith("Sliced"))
        assertEquals("1 model · not sliced", rows[1])
        assertNull(vm.s.toast?.message?.takeIf { it.contains("sliced") })
        assertFalse(background.running)
    }

    @Test
    fun `AC12 the run continues in the background as one session and the notification names the result`() {
        val vm = twoPlates()
        gated = true
        vm.onSliceAllClicked()
        assertEquals(1, background.started)
        assertEquals("Slicing plate 1 of 2", background.subtitle)
        vm.onAppBackgrounded()
        release(0)
        assertEquals("Slicing plate 2 of 2", background.subtitle)
        release(1)
        assertEquals(1, background.started)
        assertEquals(1, background.finished)
        assertEquals("All 2 plates sliced", background.notifications.last()?.text)
    }

    @Test
    fun `AC12 the notification says k of m when a plate failed`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.addPlate()
        vm.add("big.stl", x = 900f)
        vm.pick(0)
        vm.onAppBackgrounded()
        vm.onSliceAllClicked()
        assertEquals("1 of 2 plates sliced", background.notifications.last()?.text)
    }

    @Test
    fun `AC13 the end toast and the current preview and the all sliced subtitle`() {
        val vm = twoPlates()
        vm.onSliceAllClicked()
        assertEquals("All 2 plates sliced", vm.s.toast?.message)
        val preview = assertNotNull(vm.s.preview)
        assertTrue("plates sliced" !in preview.material, preview.material)
        assertNotNull(preview.allPlatesLink)
        // After an edit of the other plate the subtitle is gone.
        vm.pick(1)
        vm.add("c.stl")
        vm.pick(0)
        assertFalse(vm.s.preview!!.material.contains("all 2 plates"))
    }

    @Test
    fun `AC14 Failed stays in the menu and opening the plate shows edit`() {
        val vm = viewModel()
        vm.add("a.stl")
        vm.addPlate()
        vm.add("big.stl", x = 900f)
        vm.pick(0)
        vm.onSliceAllClicked()
        assertEquals("Failed", vm.statuses()[1])
        vm.pick(1)
        assertNull(vm.s.preview)
        assertEquals("Failed", vm.statuses()[1], "still failed after visiting")
        // Plate 1 is sliced; going back and forth keeps the status.
        vm.pick(0)
        assertEquals("Failed", vm.statuses()[1])
    }

    @Test
    fun `plate menu totals sum time and filament of the sliced plates`() {
        val vm = twoPlates()
        vm.onPlateMenuClicked()
        assertNull(vm.s.plateMenu!!.summary, "nothing sliced yet")
        vm.onPlateMenuDismissed()
        vm.onSliceClicked()
        vm.onPlateMenuClicked()
        assertEquals("1 of 2 plates sliced \u00b7 ${61.minutes.formatPrintTime()} \u00b7 ${formatGrams(14.2)}", vm.s.plateMenu!!.summary)
        vm.onPlateMenuDismissed()
        vm.pick(1)
        vm.onSliceClicked()
        vm.onPlateMenuClicked()
        assertEquals("Total ${(61 + 62).minutes.formatPrintTime()} \u00b7 ${formatGrams(28.4)}", vm.s.plateMenu!!.summary)
    }
}
