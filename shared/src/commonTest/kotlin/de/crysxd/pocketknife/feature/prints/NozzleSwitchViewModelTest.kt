package de.crysxd.pocketknife.feature.prints

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.printers.PrinterEvent
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.profiles.NozzleSwitch
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.P2S
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KOBRA = LibraryRef(LibraryKind.Machine, "Anycubic", "Anycubic Kobra 3 Max 0.4 nozzle")

/** Process sheet nozzle and bed surface cards (nozzle-and-plate spec AC1 to AC7, AC12): the project printer's Printer tab cards. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NozzleSwitchViewModelTest {
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()
    private val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)
    private val events = mutableListOf<PrinterEvent>()
    private val models = mutableListOf<ViewModel>()
    private var follow: suspend (PrinterEvent) -> Boolean = { true }

    init {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        models.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private class Wired(val prints: PrintsViewModel, val printers: PrintersViewModel)

    /** The editor's wiring: the Printer side owns the cards, the Process sheet renders them. */
    private fun vm(printerId: String?): Wired {
        val printers = PrintersViewModel(repository = repos.printers, log = {}).also {
            it.nozzleSwitch = NozzleSwitch(printers = repos.printers, prints = repos.prints)
            it.onEvent = { e -> events += e; follow(e) }
            models += it
        }
        val prints = PrintsViewModel(repository = repos.prints, printers = repos.printers, log = {}).also {
            it.setPrinter(printerId)
            it.setSelected("lib:process/BBL/0.20mm Standard @BBL P2S")
            it.showCardsOf(printers)
            models += it
        }
        printers.setSelected(printerId)
        return Wired(prints, printers)
    }

    private val Wired.s get() = prints.state.value

    @Test
    fun `AC1 the Process sheet shows the project printer's nozzle and bed surface cards`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val cards = assertNotNull(vm(p2s.id).s.cards)
        assertEquals("0.4 mm", cards.nozzle.value)
        assertEquals(listOf("0.2", "0.4", "0.6", "0.8"), cards.nozzle.options.map { it.id })
        assertEquals(listOf("0.4"), cards.nozzle.options.filter { it.selected }.map { it.id })
        assertTrue(cards.nozzle.enabled)
        assertEquals("Bed surface", cards.plate.subtitle)

        val kobra = repos.printers.createFromLibrary(KOBRA).getOrThrow()
        assertEquals(listOf("0.4", "0.6", "0.8"), vm(kobra.id).s.cards?.nozzle?.options?.map { it.id })
    }

    @Test
    fun `AC1 no cards for a custom printer a project without a printer and a printer that is gone`() = runTest(dispatcher) {
        val custom = repos.printers.createCustom().getOrThrow()
        assertNull(vm(custom.id).s.cards)
        assertNull(vm(null).s.cards)
        assertNull(vm("deleted-printer").s.cards, "Project only printer")
    }

    @Test
    fun `AC2 a nozzle pick on the Process card re-bases at once without a toast`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val printsBefore = repos.prints.profiles.value.map { it.id }.toSet()
        val vm = vm(p2s.id)
        vm.prints.onNozzleCardPicked("0.6")
        assertEquals("Bambu Lab P2S 0.6 nozzle", repos.printers.profiles.value.single().base?.name)
        assertEquals(listOf<PrinterEvent>(PrinterEvent.NozzleSwitched(p2s.id)), events)
        assertNull(vm.s.toast, "no toast after a nozzle switch")
        assertEquals("0.6 mm", vm.s.cards?.nozzle?.value, "the card follows the printer")
        assertTrue(repos.prints.profiles.value.any { it.id !in printsBefore }, "AC4: the profiles of the variant joined the list")
        assertTrue(vm.s.cards?.nozzle?.enabled == true)
    }

    @Test
    fun `AC6 the selected size does nothing and a second pick while the first runs is ignored`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        vm.prints.onNozzleCardPicked("0.4")
        assertTrue(events.isEmpty())
        assertNull(vm.s.toast)

        val gate = CompletableDeferred<Unit>()
        follow = { gate.await(); true }
        vm.prints.onNozzleCardPicked("0.6")
        assertFalse(vm.s.cards?.nozzle?.enabled == true, "disabled while the re-base runs")
        assertEquals("0.6 mm", vm.s.cards?.nozzle?.value, "the pick shows at once, no flash back to 0.4")
        vm.prints.onNozzleCardPicked("0.8")
        gate.complete(Unit)
        assertEquals(1, events.size)
        assertEquals("Bambu Lab P2S 0.6 nozzle", repos.printers.profiles.value.single().base?.name)
        assertTrue(vm.s.cards?.nozzle?.enabled == true)
        assertEquals("0.6 mm", vm.s.cards?.nozzle?.value)
    }

    @Test
    fun `AC7 when the project cannot follow nothing changes and the Process toast has no Undo`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        repos.printers.update(p2s.id, ProfileChange.values(mapOf("retraction_length" to "9"))).getOrThrow()
        val summaryBefore = repos.printers.profiles.value.single()
        val printsBefore = repos.prints.profiles.value
        follow = { false }
        val vm = vm(p2s.id)
        vm.prints.onNozzleCardPicked("0.6")
        assertEquals(summaryBefore, repos.printers.profiles.value.single())
        assertEquals(printsBefore, repos.prints.profiles.value)
        assertEquals("Couldn't change the nozzle", vm.s.toast?.message)
        assertNull(vm.s.toast?.actionLabel)
        assertTrue(vm.s.cards?.nozzle?.enabled == true)
    }

    @Test
    fun `a plate pick on the Process card sets the project plate and the printer default`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        val plate = assertNotNull(vm.s.cards).plate.options.first { !it.selected }
        vm.prints.onPlateCardPicked(plate.id)
        assertEquals(listOf<PrinterEvent>(PrinterEvent.PlateChosen(plate.id)), events)
        assertEquals(plate.id, repos.printers.profiles.value.single().defaultPlate)
        assertEquals(plate.label, vm.s.cards?.plate?.options?.single { it.selected }?.label)
    }

    @Test
    fun `the Printer tab and the Process cards show the same values after a pick on either`() = runTest(dispatcher) {
        val p2s = repos.printers.createFromLibrary(P2S).getOrThrow()
        val vm = vm(p2s.id)
        vm.prints.onNozzleCardPicked("0.6")
        assertEquals(vm.printers.state.value.rows.single().cards, vm.s.cards)
        vm.printers.onRowNozzlePicked(printerId = p2s.id, sizeId = "0.8")
        assertEquals("0.8 mm", vm.s.cards?.nozzle?.value)
        assertEquals(vm.printers.state.value.rows.single().cards, vm.s.cards)
    }
}
