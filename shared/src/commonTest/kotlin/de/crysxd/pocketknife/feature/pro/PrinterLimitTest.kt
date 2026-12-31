package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PrinterIndex
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrinterLimitTest {
    private val open = mutableListOf<ProHarness>()

    private fun harness(prefs: ProPrefs = InMemoryProPrefs()) = ProHarness(prefs = prefs).also { open += it }

    @AfterTest
    fun cleanup() = open.forEach { it.close() }

    private val a1 = printer("a1", "A", "Alpha 0.4")
    private val a2 = printer("a2", "A", "Alpha 0.6")
    private val b1 = printer("b1", "B", "Beta")
    private val c1 = printer("c1", "C", "Gamma")

    /** Entitled by trial, then the trial ends. */
    private fun ProHarness.lapse() {
        entitlements.purchase(ConfigPlan.Trial)
        foreground(after = 73 * HOUR)
    }

    @Test
    fun `AC10a Free user can add the first printer and not a second model`() {
        val h = harness()
        assertTrue(h.state.canAddPrinter)
        h.printers.set(listOf(a1))
        assertFalse(h.state.canAddPrinter)
        // nozzle variants and duplicates of the same model stay one model: nothing is locked
        h.printers.set(listOf(a1, a2))
        assertFalse(h.state.canAddPrinter)
        assertTrue(h.state.lockedPrinterIds.isEmpty())
        assertNull(h.state.keptPrinterModel)
    }

    @Test
    fun `AC10a entitled users add printers freely`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.entitlements.purchase(ConfigPlan.Trial)
        assertTrue(h.state.canAddPrinter)
        assertTrue(h.state.lockedPrinterIds.isEmpty())
    }

    @Test
    fun `AC10a unknown printer list never locks anything`() {
        val h = harness()
        h.printers.set(null)
        assertTrue(h.state.canAddPrinter)
        assertTrue(h.state.lockedPrinterIds.isEmpty())
    }

    @Test
    fun `AC10a library variants of one model share the model key and custom printers do not`() {
        val index = PrinterIndex(
            listOf(
                PrinterIndex.VendorEntry(
                    name = "V",
                    display = "V",
                    models = listOf(
                        PrinterIndex.ModelEntry(
                            name = "Model X",
                            record = 0,
                            variants = listOf(variant("X 0.4"), variant("X 0.6")),
                        ),
                    ),
                ),
            ),
        )
        fun ref(name: String) = LibraryRef(kind = LibraryKind.Machine, vendor = "V", name = name)
        assertEquals(PrinterModels.keyOf("1", ref("X 0.4"), index), PrinterModels.keyOf("2", ref("X 0.6"), index))
        assertNotEquals(PrinterModels.keyOf("1", null, index), PrinterModels.keyOf("2", null, index))
        assertEquals("custom:7", PrinterModels.keyOf("7", null, null))
    }

    private fun variant(name: String) = PrinterIndex.VariantEntry(record = 0, name = name, nozzle = "0.4", bed = PrinterIndex.Bed(area = emptyList()))

    @Test
    fun `AC17 after a lapse with several models the keep choice is needed and Keep locks the others`() {
        val h = harness()
        h.printers.set(listOf(a1, a2, b1, c1))
        h.lapse()
        assertTrue(h.state.lapsed)
        assertTrue(h.state.needsKeepChoice)
        h.entitlements.onKeepConfirmed("lib:V/B")
        assertFalse(h.state.needsKeepChoice)
        assertEquals("lib:V/B", h.state.keptPrinterModel)
        assertEquals(setOf("a1", "a2", "c1"), h.state.lockedPrinterIds)
        assertTrue(h.entitlements.isPrinterLocked("a1"))
        assertFalse(h.entitlements.isPrinterLocked("b1"))
    }

    @Test
    fun `AC17 default and dismissed sheet keep the most recently used model`() {
        val h = harness()
        h.printers.set(listOf(a1, b1, c1))
        h.entitlements.recordPrinterUsed("b1")
        h.advance(HOUR)
        h.entitlements.recordPrinterUsed("c1")
        h.lapse()
        assertEquals(listOf("lib:V/C", "lib:V/B", "lib:V/A"), h.entitlements.printerModels().map { it.key })
        assertEquals("lib:V/C", h.state.keptPrinterModel)
        h.entitlements.onKeepDismissed()
        assertFalse(h.state.needsKeepChoice)
        assertEquals("lib:V/C", h.state.keptPrinterModel)
        assertEquals(setOf("a1", "b1"), h.state.lockedPrinterIds)
    }

    @Test
    fun `AC17 the keep prompt is due only at a foreground after the lapse and ends with the choice`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.entitlements.purchase(ConfigPlan.Trial)
        h.advance(73 * HOUR)
        h.printers.set(listOf(a1, b1, c1)) // refresh while in use: lapsed, but nothing is due yet
        assertTrue(h.state.needsKeepChoice)
        assertFalse(h.entitlements.keepPromptDue.value)
        h.foreground()
        assertTrue(h.entitlements.keepPromptDue.value)
        h.entitlements.onKeepDismissed()
        assertFalse(h.entitlements.keepPromptDue.value)
        h.foreground(after = HOUR)
        assertFalse(h.entitlements.keepPromptDue.value, "never twice")
    }

    @Test
    fun `AC17 the active printer counts as most recently used`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.entitlements.recordPrinterUsed("a1")
        h.printers.setActive("b1")
        h.lapse()
        assertEquals("lib:V/B", h.state.keptPrinterModel)
    }

    @Test
    fun `AC17 one model after a lapse shows no sheet and locks nothing`() {
        val h = harness()
        h.printers.set(listOf(a1, a2))
        h.lapse()
        assertTrue(h.state.lapsed)
        assertFalse(h.state.needsKeepChoice)
        assertTrue(h.state.lockedPrinterIds.isEmpty())
    }

    @Test
    fun `AC17 keep sheet rows name the most recently used printer of each model`() {
        val h = harness()
        h.printers.set(listOf(a1, a2, b1))
        h.entitlements.recordPrinterUsed("a1")
        h.advance(DAY)
        h.entitlements.recordPrinterUsed("a2")
        h.lapse()
        val model = h.entitlements.printerModels().first { it.key == "lib:V/A" }
        assertEquals("Alpha 0.6", model.name)
        assertEquals(listOf("a1", "a2"), model.printerIds)
        assertTrue(model.lastUsedAt != null)
    }

    @Test
    fun `AC18 one switch of the kept printer after the lapse`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.entitlements.recordPrinterUsed("a1")
        h.lapse()
        h.entitlements.onKeepConfirmed("lib:V/A")
        assertTrue(h.state.canSwitchKeptPrinter)
        h.entitlements.onKeptPrinterSwitched("lib:V/B")
        assertEquals("lib:V/B", h.state.keptPrinterModel)
        assertEquals(setOf("a1"), h.state.lockedPrinterIds)
        assertFalse(h.state.canSwitchKeptPrinter)
        // the second switch is ignored
        h.entitlements.onKeptPrinterSwitched("lib:V/A")
        assertEquals("lib:V/B", h.state.keptPrinterModel)
    }

    @Test
    fun `AC18 no switch while the keep sheet is still open`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.lapse()
        assertFalse(h.state.canSwitchKeptPrinter)
        val kept = h.state.keptPrinterModel
        h.entitlements.onKeptPrinterSwitched("lib:V/B")
        assertEquals(kept, h.state.keptPrinterModel)
        assertFalse(h.prefs.switchUsed)
    }

    @Test
    fun `AC4 keep choice and used switch survive a Pro period and a later lapse`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.entitlements.recordPrinterUsed("a1")
        h.lapse()
        h.entitlements.onKeepConfirmed("lib:V/A")
        h.entitlements.onKeptPrinterSwitched("lib:V/B")
        h.store.grant(sub("pro_monthly", h.now))
        assertTrue(h.state.lockedPrinterIds.isEmpty())
        assertNull(h.state.keptPrinterModel)
        h.store.revoke("pro_monthly")
        assertEquals("lib:V/B", h.state.keptPrinterModel)
        assertFalse(h.state.canSwitchKeptPrinter)
        assertFalse(h.state.needsKeepChoice)
    }

    @Test
    fun `AC17 kept printer deleted keeps the most recently used remaining model and not the switch`() {
        val h = harness()
        h.printers.set(listOf(a1, b1, c1))
        h.entitlements.recordPrinterUsed("c1")
        h.advance(HOUR)
        h.entitlements.recordPrinterUsed("b1")
        h.lapse()
        h.entitlements.onKeepConfirmed("lib:V/A")
        assertEquals("lib:V/A", h.state.keptPrinterModel)
        h.printers.set(listOf(b1, c1))
        assertEquals("lib:V/B", h.state.keptPrinterModel)
        assertEquals(setOf("c1"), h.state.lockedPrinterIds)
        assertTrue(h.state.canSwitchKeptPrinter)
    }

    @Test
    fun `edge only one model left removes the locks`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.lapse()
        h.entitlements.onKeepConfirmed("lib:V/A")
        h.printers.set(listOf(a1))
        assertTrue(h.state.lockedPrinterIds.isEmpty())
        assertNull(h.state.keptPrinterModel)
    }

    @Test
    fun `AC20 a locked printer is only a flag and nothing in the limit blocks slicing`() {
        val h = harness()
        h.printers.set(listOf(a1, b1))
        h.lapse()
        h.entitlements.onKeepConfirmed("lib:V/A")
        // The limit exposes "locked" for the printer list (AC18) and the printer picker. Slicing, project opening and the engine
        // never consult it (AC20); there is no API here that could stop them.
        assertTrue(h.state.isPrinterLocked("b1"))
    }

    // region review findings

    @Test
    fun `duplicating a custom printer keeps one model and nothing is locked for a Free user`() = kotlinx.coroutines.test.runTest {
        val repos = de.crysxd.pocketknife.profiles.store.Repos()
        repos.printers.load()
        val prefs = InMemoryProPrefs()
        val aliases = PrinterModelAliases(prefs)
        var publishedBeforeAlias = false
        repos.printers.onDuplicating = { source, copy ->
            publishedBeforeAlias = repos.printers.profiles.value.any { it.id == copy }
            aliases.recordDuplicate(sourceId = source, copyId = copy)
        }
        val source = repos.printers.createCustom().getOrThrow()
        val copy = repos.printers.duplicate(source.id).getOrThrow()
        assertFalse(publishedBeforeAlias, "the alias is saved before the copy is published, so no second model shows up for a moment")

        fun refs() = repos.printers.profiles.value.map {
            PrinterRef(id = it.id, name = it.name, modelKey = PrinterModels.keyOf(id = it.id, base = it.base, index = null, aliases = aliases.get()))
        }
        assertEquals(1, refs().map { it.modelKey }.toSet().size)
        val h = harness(prefs)
        h.printers.set(refs())
        assertTrue(h.state.lockedPrinterIds.isEmpty())
        assertFalse(h.state.needsKeepChoice)

        // a duplicate of the duplicate, then the source is deleted: the copies stay one model
        val second = repos.printers.duplicate(copy.id).getOrThrow()
        repos.printers.delete(source.id).getOrThrow()
        assertEquals(1, refs().map { it.modelKey }.toSet().size)
        assertEquals(setOf(copy.id, second.id), refs().map { it.id }.toSet())
        h.printers.set(refs())
        assertTrue(h.state.lockedPrinterIds.isEmpty())
        h.close()
    }

    @Test
    fun `two separately created custom printers are still two models`() {
        val aliases = mapOf("2" to "1")
        assertEquals("custom:1", PrinterModels.keyOf("2", null, null, aliases))
        assertNotEquals(PrinterModels.keyOf("1", null, null, aliases), PrinterModels.keyOf("3", null, null, aliases))
    }

    // endregion
}
