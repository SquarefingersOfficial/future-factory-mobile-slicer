package de.crysxd.pocketknife.profiles.store

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class NameRulesTest {
    @Test
    fun `the model name is the variant name without the nozzle suffix`() {
        assertEquals("Voron 2.4 350", NameRules.modelName("Voron 2.4 350 0.4 nozzle"))
        assertEquals("Bambu Lab P2S", NameRules.modelName("Bambu Lab P2S 0.4 nozzle"))
        assertEquals("Ender-3 V3", NameRules.modelName("Ender-3 V3 0.25 nozzle"))
        assertEquals("No suffix here", NameRules.modelName("No suffix here"))
        assertEquals("0.4 nozzle", NameRules.modelName("0.4 nozzle"), "a name that is only a suffix stays")
    }

    @Test
    fun `a taken name gets 2 3 and so on`() {
        assertEquals("Voron 2.4 350", NameRules.forLibraryPrinter("Voron 2.4 350 0.4 nozzle", emptyList()))
        assertEquals("Voron 2.4 350 2", NameRules.forLibraryPrinter("Voron 2.4 350 0.4 nozzle", listOf("Voron 2.4 350")))
        assertEquals("Voron 2.4 350 3", NameRules.forLibraryPrinter("Voron 2.4 350 0.6 nozzle", listOf("Voron 2.4 350", "Voron 2.4 350 2")))
    }

    @Test
    fun `AC4 duplicates are named copy then copy 2`() {
        assertEquals("X copy", NameRules.copyOf("X", listOf("X")))
        assertEquals("X copy 2", NameRules.copyOf("X", listOf("X", "X copy")))
        assertEquals("X copy 3", NameRules.copyOf("X", listOf("X", "X copy", "X copy 2")))
    }

    @Test
    fun `new library printers are named by the rule and existing ones keep their names`() = runTest {
        val repos = Repos()
        val first = repos.printers.createFromLibrary(P2S).getOrThrow()
        val second = repos.printers.createFromLibrary(P2S).getOrThrow()
        assertEquals("Bambu Lab P2S", first.name)
        assertEquals("Bambu Lab P2S 2", second.name)
        assertEquals("Bambu Lab P2S copy", repos.printers.duplicate(first.id).getOrThrow().name)
        assertEquals("Bambu PLA Basic @BBL P2S", repos.filaments.createFromLibrary(BAMBU_PLA).getOrThrow().name, "only printers lose the suffix")
    }
}
