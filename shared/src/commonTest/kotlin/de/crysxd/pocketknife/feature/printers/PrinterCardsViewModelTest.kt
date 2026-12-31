package de.crysxd.pocketknife.feature.printers

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.Repos
import de.crysxd.pocketknife.profiles.VORON_350
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

/** Nozzle and Bed surface cards on the selected Printer tab row (nozzle-and-plate spec AC8 to AC10). */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterCardsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)
    private val events = mutableListOf<PrinterEvent>()
    private val models = mutableListOf<PrintersViewModel>()
    private var follow: suspend (PrinterEvent) -> Boolean = { true }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        models.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun vm(selected: String?): PrintersViewModel =
        PrintersViewModel(repository = repos.printers, log = {}).also {
            it.onEvent = { e -> events += e; follow(e) }
            models += it
            it.setSelected(selected)
        }

    private val PrintersViewModel.s get() = state.value

    private fun PrintersViewModel.row(id: String) = s.rows.single { it.id == id }

    /** A library variant whose printer offers no plate choice. */
    private suspend fun noPlateChoiceVariant(): LibraryRef {
        val index = repos.printers.library().getOrThrow()
        for (vendor in index.vendors) {
            for (model in vendor.models) {
                val variant = model.variants.firstOrNull { !(it.multiPlate && it.plates.size > 1) } ?: continue
                return LibraryRef(LibraryKind.Machine, vendor.name, variant.name)
            }
        }
        error("no printer without a plate choice in the test library")
    }

    @Test
    fun `AC8 the selected library printer shows nozzle and bed surface cards`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val voron = repos.printers.createFromLibrary(VORON_350).getOrThrow()
        val custom = repos.printers.createCustom().getOrThrow()
        val vm = vm(p2s.id)

        val cards = assertNotNull(vm.row(p2s.id).cards)
        assertEquals("0.4 mm", cards.nozzle.value)
        assertEquals(listOf("0.2", "0.4", "0.6", "0.8"), cards.nozzle.options.map { it.id })
        assertTrue(cards.nozzle.options.all { it.label.startsWith("${it.id} mm · ") }, cards.nozzle.options.toString())
        assertEquals(listOf("0.4"), cards.nozzle.options.filter { it.selected }.map { it.id })
        assertTrue(cards.nozzle.enabled)
        assertEquals("Bed surface", cards.plate.subtitle)
        assertTrue(cards.plate.options.size > 1)
        assertEquals(1, cards.plate.options.count { it.selected })
        assertFalse(cards.plate.value.endsWith(" Plate"))
        assertEquals(cards.plate.options.single { it.selected }.label, cards.plate.value)

        assertFalse("nozzle" in vm.row(p2s.id).subtitle, "the selected row's subtitle drops the nozzle: ${vm.row(p2s.id).subtitle}")
        assertNull(vm.row(voron.id).cards, "only the selected row has cards")
        assertTrue("nozzle" in vm.row(voron.id).subtitle)

        vm.setSelected(custom.id)
        assertNull(vm.row(custom.id).cards, "custom printers have no cards")
        assertNull(vm.row(p2s.id).cards)
    }

    @Test
    fun `AC8 a card without a choice is read only`() = runTest(dispatcher) {
        val printer = repos.printers.createFromLibrary(noPlateChoiceVariant()).getOrThrow()
        val vm = vm(printer.id)
        val cards = assertNotNull(vm.row(printer.id).cards)
        assertTrue(cards.plate.options.isEmpty(), "one plate: no choice, no chevron, not tappable")
        assertTrue(cards.plate.value.isNotBlank())
        assertEquals("Bed surface", cards.plate.subtitle)
    }

    @Test
    fun `AC9 a nozzle pick on the card re-bases at once without a toast`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        vm.onRowNozzlePicked(printerId = p2s.id, sizeId = "0.6")
        assertEquals("Bambu Lab P2S 0.6 nozzle", repos.printers.profiles.value.single().base?.name)
        assertEquals(listOf<PrinterEvent>(PrinterEvent.NozzleSwitched(p2s.id)), events, "the project follows the same way as after a Process sheet switch")
        assertNull(vm.s.toast, "no toast after a nozzle switch")
        val nozzle = vm.row(p2s.id).cards!!.nozzle
        assertEquals("0.6 mm", nozzle.value)
        assertEquals(listOf("0.6"), nozzle.options.filter { it.selected }.map { it.id })
        assertTrue(nozzle.enabled)
    }

    @Test
    fun `AC9 a second nozzle pick while the first runs is ignored and the picked size shows at once`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        vm.onRowNozzlePicked(printerId = p2s.id, sizeId = "0.4")
        assertTrue(events.isEmpty(), "the selected size does nothing")

        val gate = CompletableDeferred<Unit>()
        follow = { gate.await(); true }
        vm.onRowNozzlePicked(printerId = p2s.id, sizeId = "0.6")
        val busy = vm.row(p2s.id).cards!!.nozzle
        assertFalse(busy.enabled, "disabled while it runs")
        assertEquals("0.6 mm", busy.value, "no flash back to the old size")
        vm.onRowNozzlePicked(printerId = p2s.id, sizeId = "0.8")
        gate.complete(Unit)
        assertEquals(1, events.size)
        assertEquals("Bambu Lab P2S 0.6 nozzle", repos.printers.profiles.value.single().base?.name)
        assertTrue(vm.row(p2s.id).cards!!.nozzle.enabled)
    }

    @Test
    fun `AC9 when the project cannot follow the card keeps the old size and shows the failure toast`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val before = repos.printers.profiles.value.single()
        follow = { false }
        val vm = vm(p2s.id)
        vm.onRowNozzlePicked(printerId = p2s.id, sizeId = "0.6")
        assertEquals(before, repos.printers.profiles.value.single())
        assertEquals("Couldn't change the nozzle", vm.s.toast?.message)
        assertEquals("0.4 mm", vm.row(p2s.id).cards!!.nozzle.value)
        assertTrue(vm.row(p2s.id).cards!!.nozzle.enabled)
    }

    @Test
    fun `AC9 a plate pick on the card sets the project plate and the printer default`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        val current = vm.row(p2s.id).cards!!.plate.options
        val other = current.first { !it.selected }
        vm.onRowPlatePicked(printerId = p2s.id, plateId = other.id)
        assertEquals(listOf<PrinterEvent>(PrinterEvent.PlateChosen(other.id)), events, "the project takes it as its plate type (AC12)")
        val saved = repos.printers.profiles.value.single()
        assertEquals(other.id, saved.defaultPlate, "remembered as the printer default")
        assertEquals(0, saved.overrideCount, "never a printer change: no Modified")
        val plate = vm.row(p2s.id).cards!!.plate
        assertEquals(other.label, plate.value)
        assertEquals(listOf(other.id), plate.options.filter { it.selected }.map { it.id })

        // The project's own plate type wins over the printer default (AC11).
        val third = plate.options.first { !it.selected }
        vm.setPlate(third.id)
        assertEquals(third.label, vm.row(p2s.id).cards!!.plate.value)
    }

    @Test
    fun `AC10 the editor has no nozzle or plate for a library printer`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        vm.onEditClicked(p2s.id)
        val editor = assertNotNull(vm.s.editor)
        editor.onSectionOpened(id = "basic")
        val basic = editor.state.value.sections.flatMap { it.rows }.map { it.id }
        assertTrue("name" in basic && "bed_w" in basic, basic.toString())
        assertFalse("nozzle" in basic || "plate" in basic, "AC10: $basic")
        assertFalse("nozzle" in editor.state.value.menu.first { it.id == "basic" }.summary, "the Basic summary drops the nozzle")
    }

    @Test
    fun `AC10 the pencil shows on the selected row only`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val voron = repos.printers.createFromLibrary(VORON_350).getOrThrow()
        val vm = vm(p2s.id)
        assertTrue(vm.row(p2s.id).canEdit)
        assertFalse(vm.row(voron.id).canEdit)
        vm.setSelected(voron.id)
        assertFalse(vm.row(p2s.id).canEdit)
        assertTrue(vm.row(voron.id).canEdit)
    }
}
