package de.crysxd.pocketknife.profiles

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Custom profiles honour `compatible_printers` / `compatible_printers_condition` like Orca's `is_compatible_with_printer` (profiles.md). */
class CustomCompatTest {
    private val voron = CompatPrinter(
        name = "My Voron",
        parentName = "Voron 2.4 300 0.4 nozzle",
        values = mapOf(
            "printer_notes" to "PRINTER_VENDOR_VORON\nPRINTER_MODEL_V24",
            "nozzle_diameter" to "0.4",
            "single_extruder_multi_material" to "0",
        ),
    )
    private val custom = CompatPrinter(name = "Satsuma 180 0.4 nozzle", parentName = null, values = mapOf("nozzle_diameter" to "0.4,0.4"))

    private fun ok(profile: Map<String, String>, printer: CompatPrinter = voron) = CustomCompat.isCompatible(profile = profile, printer = printer)

    private fun cond(condition: String, printer: CompatPrinter = voron) =
        ok(mapOf("compatible_printers" to "", "compatible_printers_condition" to condition), printer)

    @Test
    fun `empty list and no condition is compatible with every printer`() {
        assertTrue(ok(emptyMap()))
        assertTrue(ok(mapOf("compatible_printers" to "", "compatible_printers_condition" to "")))
    }

    @Test
    fun `a list naming another printer is not compatible`() {
        assertFalse(ok(mapOf("compatible_printers" to "\"Satsuma 180 0.4 nozzle\"")))
        assertTrue(ok(mapOf("compatible_printers" to "\"Satsuma 180 0.4 nozzle\""), printer = custom))
    }

    @Test
    fun `a list naming the printer is compatible also among several`() {
        assertTrue(ok(mapOf("compatible_printers" to "\"My Voron\"")))
        assertTrue(ok(mapOf("compatible_printers" to "\"Satsuma 180 0.4 nozzle\";\"My Voron\"")))
    }

    @Test
    fun `a list naming the library parent of a user printer is compatible`() {
        assertTrue(ok(mapOf("compatible_printers" to "\"Voron 2.4 300 0.4 nozzle\"")))
        // a custom printer has no parent
        assertFalse(ok(mapOf("compatible_printers" to "\"Voron 2.4 300 0.4 nozzle\""), printer = custom))
    }

    @Test
    fun `a list wins over the condition`() {
        val profile = mapOf("compatible_printers" to "\"Satsuma 180 0.4 nozzle\"", "compatible_printers_condition" to "nozzle_diameter[0]==0.4")
        assertFalse(ok(profile))
    }

    @Test
    fun `condition true and false`() {
        assertTrue(cond("nozzle_diameter[0]==0.4"))
        assertFalse(cond("nozzle_diameter[0]==0.6"))
        assertTrue(cond("printer_notes=~/.*PRINTER_VENDOR_VORON.*/"))
        assertFalse(cond("printer_notes!~/.*PRINTER_VENDOR_VORON.*/"))
        assertFalse(cond("printer_notes=~/.*PRINTER_VENDOR_BBL.*/ and nozzle_diameter[0]==0.4"))
        assertTrue(cond("printer_notes=~/.*PRINTER_VENDOR_BBL.*/ or nozzle_diameter[0]==0.4"))
        assertTrue(cond("!single_extruder_multi_material"))
        assertTrue(cond("(nozzle_diameter[0] < 0.5) && not (nozzle_diameter[0] > 0.5)"))
        assertTrue(cond("printer_preset==\"My Voron\""))
        assertTrue(cond("num_extruders==2", printer = custom))
        assertFalse(cond("num_extruders==2"))
        assertTrue(cond("nozzle_diameter[0]*2==0.8"))
    }

    @Test
    fun `malformed or unsupported condition counts as compatible like Orca`() {
        assertTrue(cond("nozzle_diameter[0]=="))
        assertTrue(cond("this is not an expression"))
        assertTrue(cond("unknown_key==1"))
        assertTrue(cond("nozzle_diameter==0.4"), "a vector needs an index")
        assertTrue(cond("printer_notes=~/(/"), "bad regex")
        assertTrue(cond("nozzle_diameter[0]"), "not a boolean")
        assertTrue(cond("max(1,2)==2"), "functions are not supported")
        assertTrue(cond("printer_notes=~/.*VORON/ and unknown_key==1"), "no short circuit: an error anywhere is an error")
    }
}
