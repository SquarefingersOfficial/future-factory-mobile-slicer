package de.crysxd.pocketknife.settings.schema

import de.crysxd.pocketknife.settings.filament.FilamentDependencies
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import de.crysxd.pocketknife.settings.printer.PrinterDependencies
import de.crysxd.pocketknife.settings.printer.PrinterSchema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HidingRulesTest {
    @Test
    fun `every printer and filament hide rule key is a row of its schema`() {
        val printer = CompiledSchema(PrinterSchema.build()).fieldsByKey.keys
        val filament = CompiledSchema(FilamentSchema.build(activePlate = null)).fieldsByKey.keys
        assertEquals(emptySet(), PrinterDependencies.hide.keys - printer, "printer rule keys that are no rows")
        assertEquals(emptySet(), FilamentDependencies.hide.keys - filament, "filament rule keys that are no rows")
        assertTrue(PrinterDependencies.hide.isNotEmpty() && FilamentDependencies.hide.isNotEmpty())
    }
}
