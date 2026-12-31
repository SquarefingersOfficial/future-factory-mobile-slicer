package de.crysxd.pocketknife.feature.filaments

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Slot tray of the Filaments tab: multi-color spec AC1 to AC7 (the editor side is in EditorViewModelTest). */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FilamentsSlotsTest : FilamentsTestBase(UnconfinedTestDispatcher()) {
    private fun slot(id: String, name: String, color: Long, vararg users: String) = FilamentSlot(filamentId = id, name = name, color = color, users = users.toList())

    private fun slots(vararg s: FilamentSlot, active: Int = 0, fixed: Boolean = false, canAdd: Boolean = true) =
        FilamentSlots(slots = s.toList(), active = active, maxSlots = 24, fixed = fixed, canAdd = canAdd)

    private val one = slots(slot("a", "Generic PLA", 0xFFFF9A4DL))
    private val three = slots(
        slot("a", "Generic PLA", 0xFFFF9A4DL, "Cube"),
        slot("b", "Bambu PETG", 0xFF3D8BFFL, "Lid of Box", "Base of Box"),
        slot("a", "Generic PLA", 0xFFE5484DL),
        active = 1,
    )

    private suspend fun filamentId() = repos.filaments.createCustom().getOrThrow().id

    @Test
    fun `AC1 one slot shows one pill with the filament name and Add color`() = runTest(dispatcher) {
        val vm = vm()
        assertNull(vm.s.tray, "no project, no tray")
        vm.setSlots(one)
        val tray = vm.s.tray!!
        assertEquals(1, tray.pills.size)
        assertEquals("", tray.pills.single().number)
        assertEquals("Generic PLA", tray.pills.single().name)
        assertEquals("Add color", tray.addLabel)
        assertNull(tray.active)
        // One slot uses the same tab strip + tinted panel as several.
        assertTrue(tray.tabs)
        assertNotNull(tray.listTint)
        assertEquals("Filament", vm.s.title)
    }

    @Test
    fun `AC1 a pick with one slot sets slot 1 and shows no slot toast`() = runTest(dispatcher) {
        val id = filamentId()
        val vm = vm()
        vm.setSlots(one)
        vm.onFilamentPicked(id)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.Selected(id)), events)
        assertNull(vm.s.toast)
    }

    @Test
    fun `AC2 Add color waits for a pick that fills a new slot and shows no toast`() = runTest(dispatcher) {
        val id = filamentId()
        val vm = vm()
        val slotsAfter = slots(slot("a", "Generic PLA", 1), slot(id, "Custom", 2), active = 1)
        vm.onEvent = { e -> events += e; vm.setSlots(slotsAfter); true }
        vm.setSlots(one)
        vm.onAddSlotClicked()
        val tray = vm.s.tray!!
        assertEquals(listOf("1", "2"), tray.pills.map { it.number })
        assertTrue(tray.pills.last().empty && tray.pills.last().active)
        assertEquals("Pick a filament", tray.pills.last().name)
        assertEquals("Filaments", vm.s.title)
        assertTrue(vm.s.rows.none { it.selected }, "no row is checked while the new slot waits")
        vm.onFilamentPicked(id)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.SlotAdded(id)), events)
        assertEquals(2, vm.s.tray!!.pills.size)
        assertTrue(vm.s.tray!!.pills.none { it.empty })
        assertNull(vm.s.toast, "filling a slot shows no toast")
    }

    @Test
    fun `AC2 the empty new slot is dropped when the tab closes or another pill is tapped`() = runTest(dispatcher) {
        val vm = vm(visible = true)
        vm.setSlots(three)
        vm.onAddSlotClicked()
        assertTrue(vm.s.tray!!.pills.any { it.empty })
        vm.setVisible(false)
        assertFalse(vm.s.tray!!.pills.any { it.empty })
        vm.setVisible(true)
        vm.onAddSlotClicked()
        vm.onSlotPillTapped(0)
        assertFalse(vm.s.tray!!.pills.any { it.empty })
        assertEquals(listOf<FilamentEvent>(FilamentEvent.SlotSelected(0)), events)
    }

    @Test
    fun `AC2 an empty new slot can be removed at once and the previous slot is shown again`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onAddSlotClicked()
        assertTrue(vm.s.tray!!.active!!.canRemove, "remove is on while the new slot waits for a filament")
        vm.onActiveSlotRemoveClicked()
        assertFalse(vm.s.tray!!.pills.any { it.empty })
        assertEquals(1, vm.s.tray!!.pills.single { it.active }.index, "back on the previously active slot")
        assertTrue(events.isEmpty(), "the project never knew the slot")
    }

    @Test
    fun `AC2 Add color is hidden at the slot limit and on a tool changer`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(one.copy(canAdd = false))
        assertNull(vm.s.tray!!.addLabel)
        vm.setSlots(three.copy(fixed = true))
        assertNull(vm.s.tray!!.addLabel)
        vm.onAddSlotClicked()
        assertFalse(vm.s.tray!!.pills.any { it.empty }, "nothing happens")
    }

    @Test
    fun `AC42 a free user taps Add color and gets the paywall request first`() = runTest(dispatcher) {
        val vm = vm()
        val pro = TestPro(ProTier.Free)
        vm.pro = pro.access
        vm.setSlots(one)
        assertNotNull(vm.s.tray!!.addBadge)
        vm.onAddSlotClicked()
        assertEquals(ProFeature.MultiColor, pro.pending!!.feature)
        assertFalse(vm.s.tray!!.pills.any { it.empty }, "not added until granted")
        pro.gate.grant()
        assertTrue(vm.s.tray!!.pills.any { it.empty })
    }

    @Test
    fun `AC3 several slots show numbered pills a slot row and a tinted list`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        val tray = vm.s.tray!!
        assertEquals(listOf("1", "2", "3"), tray.pills.map { it.number })
        assertEquals(listOf(null, "Bambu PETG", null), tray.pills.map { it.name }, "only the active pill shows the name")
        assertEquals("Slot 2", tray.active!!.title)
        assertEquals(0x333D8BFFL, tray.listTint, "the active slot's colour at alpha 0.2")
        assertTrue(tray.tabs)
        assertFalse(tray.panelSquareStart, "slot 2 is active: the panel's top-left corner is round")
        assertEquals(listOf(null, 0x333D8BFFL, null), tray.pills.map { it.tint }, "only the active tab is tinted")
        assertEquals(LIGHT_TINT, tintOf(0xFFF2F2F0L), "near white: neutral grey, so the tab and panel still show on the sheet")
        assertEquals(LIGHT_TINT, tintOf(0xFFFFFFFFL), "white: neutral grey")
        assertEquals(DARK_TINT, tintOf(0xFF3A3D44L), "the menu's black: neutral grey that shows on the dark sheet")
        assertEquals(DARK_TINT, tintOf(0xFF000000L), "black")
        for (tint in listOf(LIGHT_TINT, DARK_TINT, PENDING_TINT)) for ((sheet, name) in listOf(0xF4 to "light", 0x0D to "dark")) {
            val alpha = (tint shr 24) / 255.0
            val shown = sheet * (1 - alpha) + (tint and 0xFF) * alpha
            assertTrue(kotlin.math.abs(shown - sheet) >= 20, "tint ${tint.toString(16)} shows on the $name sheet")
        }
        assertEquals(0x47FFD60AL, tintOf(0xFFFFD60AL), "yellow at 0.28")
        assertTrue(tray.active!!.canMoveLeft && tray.active!!.canMoveRight && tray.active!!.canRemove)
        vm.onSlotPillTapped(2)
        assertEquals(listOf<FilamentEvent>(FilamentEvent.SlotSelected(2)), events)
    }

    @Test
    fun `AC3 list rows show the numbers of the slots that use them and a pick shows no toast`() = runTest(dispatcher) {
        val a = filamentId()
        val b = filamentId()
        val vm = vm()
        vm.setSlots(slots(slot(a, "A", 1), slot(b, "B", 2), slot(a, "A", 3), active = 2))
        assertEquals(listOf("1", "3"), vm.s.row(a).slotBadges.map { it.number })
        assertEquals(listOf(false, true), vm.s.row(a).slotBadges.map { it.active })
        assertEquals(listOf("2"), vm.s.row(b).slotBadges.map { it.number })
        vm.onFilamentPicked(b)
        assertNull(vm.s.toast, "changing a slot's filament shows no toast")
    }

    @Test
    fun `AC3 a filament in many slots shows three badges and a count so the row keeps its width`() = runTest(dispatcher) {
        val a = filamentId()
        val vm = vm()
        vm.setSlots(slots(*Array(12) { slot(a, "A", it.toLong()) }, active = 0))
        assertEquals(listOf("1", "2", "3"), vm.s.row(a).slotBadges.map { it.number })
        assertEquals("+9", vm.s.row(a).slotBadgesMore)
        vm.setSlots(slots(*Array(12) { slot(a, "A", it.toLong()) }, active = 7))
        assertEquals(listOf("1", "2", "8"), vm.s.row(a).slotBadges.map { it.number }, "the active slot stays visible")
        assertEquals("+9", vm.s.row(a).slotBadgesMore)
        vm.setSlots(slots(slot(a, "A", 1), slot(a, "A", 2), slot(a, "A", 3)))
        assertNull(vm.s.row(a).slotBadgesMore)
    }

    @Test
    fun `AC4 Use filament color shows only while the slot has its own colour and resets it`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(slots(slot("a", "A", 0xFFE5484DL).copy(filamentColor = 0xFFFF9A4DL), slot("b", "B", 0xFF3D8BFFL), active = 0))
        vm.onActiveSlotColorClicked()
        assertEquals("Use filament color", vm.s.tray!!.menu!!.resetLabel)
        vm.onSlotColorReset()
        assertEquals(listOf<FilamentEvent>(FilamentEvent.SlotColorReset(0)), events)
        assertNull(vm.s.tray!!.menu)
        vm.setSlots(slots(slot("a", "A", 0xFFE5484DL).copy(filamentColor = 0xFFFF9A4DL), slot("b", "B", 0xFF3D8BFFL), active = 1))
        vm.onActiveSlotColorClicked()
        assertNull(vm.s.tray!!.menu!!.resetLabel, "slot 2 shows its filament's colour")
    }

    @Test
    fun `AC4 the colour button opens a menu with eight colours and tabs have no menu`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onSlotPillTapped(0)
        assertNull(vm.s.tray!!.menu, "a non-active tab selects")
        vm.onSlotPillTapped(1)
        assertNull(vm.s.tray!!.menu, "the active tab opens no menu")
        vm.onActiveSlotColorClicked()
        val menu = vm.s.tray!!.menu!!
        assertEquals("Slot 2 · Bambu PETG", menu.title)
        assertEquals(8, menu.colors.size)
        assertEquals(listOf("Orange", "Red", "Yellow", "Green", "Blue", "Purple", "White", "Black"), menu.colors.map { it.a11y })
        assertEquals(listOf(4), menu.colors.mapIndexedNotNull { i, c -> i.takeIf { c.selected } })
        vm.onSlotColorPicked(0xFF5CC27AL)
        assertEquals(FilamentEvent.SlotColor(index = 1, argb = 0xFF5CC27AL), events.last())
        assertNull(vm.s.tray!!.menu)
        vm.onActiveSlotColorClicked()
        vm.onSlotMenuDismissed()
        assertNull(vm.s.tray!!.menu)
    }

    @Test
    fun `AC5 move left and right are offered inside the slot range and send the move`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three.copy(active = 0))
        assertFalse(vm.s.tray!!.active!!.canMoveLeft)
        assertTrue(vm.s.tray!!.active!!.canMoveRight)
        vm.onActiveSlotMoved(-1)
        assertTrue(events.isEmpty(), "no slot to the left")
        vm.onActiveSlotMoved(1)
        assertEquals(FilamentEvent.SlotMoved(index = 0, delta = 1), events.last())
    }

    @Test
    fun `AC6 remove on a used slot opens the replacement picker with the other filled slots`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onActiveSlotRemoveClicked()
        assertTrue(events.isEmpty(), "nothing is removed before a replacement is picked")
        val picker = vm.s.tray!!.removePicker!!
        assertEquals("Replace slot 2 with", picker.title)
        assertEquals(listOf(0, 2), picker.rows.map { it.slot })
        assertEquals(listOf("1", "3"), picker.rows.map { it.number })
        assertEquals(listOf("Generic PLA", "Generic PLA"), picker.rows.map { it.name })
        assertEquals(listOf(0xFFFF9A4DL, 0xFFE5484DL), picker.rows.map { it.color })
        assertEquals("Cancel", picker.cancelLabel)
    }

    @Test
    fun `AC6 picking a replacement removes the slot and sends the replacement and shows a toast with undo`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onActiveSlotRemoveClicked()
        vm.onSlotRemoveReplacementPicked(2)
        assertEquals(FilamentEvent.SlotRemoved(index = 1, replacement = 2), events.last())
        assertNull(vm.s.tray!!.removePicker)
        val toast = vm.s.toast!!
        assertEquals("Slot 2 removed; its parts now print with slot 3", toast.message)
        assertEquals(Strings.Filaments.UNDO, toast.actionLabel)
        vm.onUndoDelete()
        assertEquals(FilamentEvent.SlotRemoveUndone, events.last(), "Undo asks the editor to bring the slot back")
        assertNull(vm.s.toast)
        vm.onUndoDelete()
        assertEquals(2, events.size, "the toast is gone: a second Undo does nothing")
    }

    @Test
    fun `AC6 dismissing the replacement picker removes nothing`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onActiveSlotRemoveClicked()
        vm.onSlotRemovePickerDismissed()
        assertNull(vm.s.tray!!.removePicker)
        assertTrue(events.isEmpty())
        assertNull(vm.s.toast)
        vm.onSlotRemoveReplacementPicked(0)
        assertTrue(events.isEmpty(), "a pick without an open picker does nothing")
    }

    @Test
    fun `AC6 remove on an unused slot removes at once with a plain toast`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three.copy(active = 2))
        vm.onActiveSlotRemoveClicked()
        assertNull(vm.s.tray!!.removePicker)
        assertEquals(FilamentEvent.SlotRemoved(index = 2), events.last())
        assertEquals("Slot 3 removed", vm.s.toast!!.message)
        assertEquals(Strings.Filaments.UNDO, vm.s.toast!!.actionLabel)
    }

    @Test
    fun `AC6 a slot only a filament change item uses counts as used`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three.copy(slots = three.slots.mapIndexed { i, s -> if (i == 2) s.copy(used = true) else s }, active = 2))
        vm.onActiveSlotRemoveClicked()
        assertEquals(listOf(0, 1), vm.s.tray!!.removePicker!!.rows.map { it.slot })
    }

    @Test
    fun `AC6 with two slots the picker has one row`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(slots(slot("a", "Generic PLA", 0xFFFF9A4DL, "Cube"), slot("b", "Bambu PETG", 0xFF3D8BFFL, "Lid"), active = 1))
        vm.onActiveSlotRemoveClicked()
        assertEquals(listOf(0), vm.s.tray!!.removePicker!!.rows.map { it.slot })
    }

    @Test
    fun `AC6 the last slot cannot be removed`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(one)
        vm.onActiveSlotRemoveClicked()
        assertTrue(events.isEmpty())
    }

    @Test
    fun `AC7 a tool changer shows fixed pills without move or remove`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three.copy(fixed = true))
        val active = vm.s.tray!!.active!!
        assertFalse(active.canMoveLeft || active.canMoveRight || active.canRemove)
        vm.onActiveSlotMoved(1)
        vm.onActiveSlotRemoveClicked()
        assertTrue(events.isEmpty())
    }

    // ---- Multi color settings tab (AC46 to AC52) ----

    private fun tower() = de.crysxd.pocketknife.feature.editor.PrimeTowerState(
        title = "Prime tower", subtitle = "Off", error = false, errorText = null, placeLabel = "", on = false, switchHint = "", wallTitle = "Wall type", wallValue = "Rib", wallOptions = emptyList(), wallA11y = "", widthTitle = "Width",
        widthValue = "60 mm", widthShown = true, canNarrower = true, canWider = true, brimTitle = "Brim", brimValue = "3 mm", canSmaller = true, canBigger = true,
        narrowerA11y = "", widerA11y = "", smallerA11y = "", biggerA11y = "", allSettingsLabel = "All prime tower settings", doneLabel = "", accessibilityLabel = "",
    )

    /** Two nozzles, three slots: raw value of nozzle N, from F, to T = N * 1000 + F * 10 + T; multiplier 0.5 and 1. */
    private fun flushData(auto: Boolean = true) = MultiColorData(
        tower = tower(),
        flush = FlushData(
            isAuto = auto,
            n = 3,
            nozzles = 2,
            matrix = (0 until 2).flatMap { n -> (0 until 3).flatMap { f -> (0 until 3).map { t -> if (f == t) 0.0 else (n * 1000 + f * 10 + t).toDouble() } } },
            autoMatrix = null,
            multiplier = listOf(0.5, 1.0),
            maxVolume = 20000.0,
        ),
    )

    @Test
    fun `AC47 each nozzle has its own matrix and multiplier`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.setMultiColor(flushData())
        vm.onSettingsTabTapped()
        vm.onFlushTableClicked()
        assertNull(vm.s.settings!!.flush!!.sheet, "auto: no sheet")
        vm.setMultiColor(flushData(auto = false))
        vm.onFlushTableClicked()
        var flush = vm.s.settings!!.flush!!
        assertEquals(listOf("Left nozzle", "Right nozzle"), flush.sheet!!.nozzles.map { it.label })
        assertEquals("0.5", flush.multiplierValue)
        // Nozzle 1 (multiplier 0.5): raw 1, 2 / 10, 12 / 20, 21 are shown halved and rounded.
        assertEquals(listOf("-", "1", "1"), flush.sheet!!.rows[0].cells.map { it.text })
        assertEquals(listOf("5", "-", "6"), flush.sheet!!.rows[1].cells.map { it.text })
        vm.onFlushNozzlePicked(1)
        flush = vm.s.settings!!.flush!!
        assertEquals("1.0", flush.multiplierValue)
        assertEquals("1010", flush.sheet!!.rows[1].cells[0].text)
        assertTrue(flush.sheet!!.nozzles[1].selected)
    }

    @Test
    fun `AC46 the tab drops away when the slots drop to one`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onSettingsTabTapped()
        assertNotNull(vm.s.settings)
        vm.setSlots(one)
        assertNull(vm.s.settings)
        assertNull(vm.s.tray!!.settingsTab)
        vm.setSlots(three)
        assertNull(vm.s.settings, "it does not come back by itself")
    }

    @Test
    fun `AC46 Add color leaves the settings tab`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.onSettingsTabTapped()
        vm.onAddSlotClicked()
        assertNull(vm.s.settings)
        assertTrue(vm.s.tray!!.pills.last().empty)
    }

    @Test
    fun `AC49 Save sends the raw value of the shown number and the multiplier is stepped by a tenth`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        vm.setMultiColor(flushData(auto = false))
        vm.onSettingsTabTapped()
        vm.onFlushTableClicked()
        vm.onFlushCellTapped(from = 1, to = 0)
        assertEquals("5", vm.s.settings!!.flush!!.sheet!!.edit!!.text)
        vm.onFlushEditChanged("40")
        vm.onFlushEditSaved()
        assertEquals(FilamentEvent.FlushCell(nozzle = 0, from = 1, to = 0, raw = 80.0), events.last(), "40 shown at multiplier 0.5 = raw 80")
        vm.onFlushMultiplierStepped(1)
        assertEquals(FilamentEvent.FlushMultiplier(nozzle = 0, value = 0.6), events.last())
        vm.onFlushAutoChanged(false)
        assertEquals(FilamentEvent.FlushAuto(false), events.last())
    }

    @Test
    fun `AC47 the cell text shows an edited value in the accent state only with auto off`() = runTest(dispatcher) {
        val vm = vm()
        vm.setSlots(three)
        val data = flushData(auto = false)
        val autoMatrix = data.flush!!.matrix.toMutableList().also { it[1] = 99.0 }
        vm.setMultiColor(data.copy(flush = data.flush!!.copy(autoMatrix = autoMatrix)))
        vm.onSettingsTabTapped()
        vm.onFlushTableClicked()
        val cells = vm.s.settings!!.flush!!.sheet!!.rows.flatMap { it.cells }
        assertEquals(1, cells.count { it.edited })
        assertTrue(cells[1].edited)
    }
}
