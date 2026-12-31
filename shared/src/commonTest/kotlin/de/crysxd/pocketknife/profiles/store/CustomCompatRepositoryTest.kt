package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.profiles.ActiveFilamentResolver
import de.crysxd.pocketknife.profiles.ActivePrintProfileResolver
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.profiles.sharedTestLibrary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Custom filaments / print profiles are filtered by their own `compatible_printers` / condition (profiles.md). */
@OptIn(ExperimentalCoroutinesApi::class)
class CustomCompatRepositoryTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val repos = Repos(root = TestFiles.newDir(), library = sharedTestLibrary, io = dispatcher)

    private fun names(vararg n: String) = mapOf("compatible_printers" to ValueSerializer.escapeStrings(n.toList()))

    @Test
    fun `custom filaments are listed for printers their list or condition accepts`() = runTest(dispatcher) {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val any = repos.filaments.createCustom().getOrThrow()
        val other = repos.filaments.createCustom().getOrThrow()
        val parent = repos.filaments.createCustom().getOrThrow()
        val own = repos.filaments.createCustom().getOrThrow()
        val cond = repos.filaments.createCustom().getOrThrow()
        val badCond = repos.filaments.createCustom().getOrThrow()
        val based = repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow()
        fun set(id: String, values: Map<String, String>) = runTest(dispatcher) {
            repos.filaments.update(id = id, change = ProfileChange.values(values)).getOrThrow()
        }
        set(any.id, mapOf("compatible_printers" to "", "compatible_printers_condition" to ""))
        set(other.id, names("Satsuma 180 0.4 nozzle"))
        set(parent.id, names(P2S.name))
        set(own.id, names(printer.name))
        set(cond.id, mapOf("compatible_printers" to "", "compatible_printers_condition" to "nozzle_diameter[0]==0.6"))
        set(badCond.id, mapOf("compatible_printers" to "", "compatible_printers_condition" to "garbage ==="))

        val ids = repos.filaments.compatibleCustomIds(printer.id).getOrThrow()
        assertEquals(setOf(any.id, parent.id, own.id, badCond.id), ids)
        assertFalse(based.id in ids, "library based profiles are checked through their base")
        assertTrue(repos.filaments.isCustomCompatible(id = based.id, printerId = printer.id))
        assertFalse(repos.filaments.isCustomCompatible(id = other.id, printerId = printer.id))
    }

    @Test
    fun `custom print profiles use the same rule`() = runTest(dispatcher) {
        val printer = repos.printers.createFromLibrary(P2S).getOrThrow()
        val ok = repos.prints.createCustom().getOrThrow()
        val no = repos.prints.createCustom().getOrThrow()
        repos.prints.update(id = no.id, change = ProfileChange.values(names("Satsuma 180 0.4 nozzle"))).getOrThrow()
        assertEquals(setOf(ok.id), repos.prints.compatibleCustomIds(printer.id).getOrThrow())
    }

    @Test
    fun `an incompatible custom filament or print profile is switched like an incompatible library one`() {
        val seed = de.crysxd.pocketknife.profiles.library.Library.SEED_FILAMENT
        val keep = ActiveFilamentResolver.resolve(
            current = ActiveFilamentResolver.Current(base = null, name = "My PLA", type = "PLA", customCompatible = true),
            printerName = "P",
            compatible = emptyList(),
            typeOf = { "" },
        )
        assertEquals(ActiveFilamentResolver.Decision.Keep, keep)
        val switched = ActiveFilamentResolver.resolve(
            current = ActiveFilamentResolver.Current(base = null, name = "My PLA", type = "PLA", customCompatible = false),
            printerName = "P",
            compatible = emptyList(),
            typeOf = { "" },
        )
        assertEquals(seed, (switched as ActiveFilamentResolver.Decision.Switch).to)
        val print = ActivePrintProfileResolver.resolve(
            current = ActivePrintProfileResolver.Current(base = null, name = "Mine", layerHeight = "0.2", customCompatible = false),
            printerName = "P",
            compatible = emptyList(),
            layerHeightOf = { "" },
            default = null,
        )
        assertTrue(print is ActivePrintProfileResolver.Decision.Switch)
    }
}
