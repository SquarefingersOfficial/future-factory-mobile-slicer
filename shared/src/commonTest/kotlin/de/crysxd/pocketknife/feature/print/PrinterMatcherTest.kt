package de.crysxd.pocketknife.feature.print

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Spec AC8 and AC9 over handoff contract section 6, driven by the shared fixtures (match-cases.json x printers-v1.json). */
class PrinterMatcherTest {
    private val printers = (OctoAppReading.interpret(RawOctoApp(true, true, fixture("printers-v1.json"))) as OctoAppAvailability.Ready).printers
    private val cases = Json.parseToJsonElement(fixture("match-cases.json")).jsonObject["cases"]!!.jsonArray

    private fun pkPrinter(case: JsonObject): PkPrinter {
        val facts = case["pocketKnife"]!!.jsonObject
        val volume = facts["volume"]!!.jsonObject
        return PkPrinter(
            id = null,
            name = facts["name"]!!.jsonPrimitive.content,
            printerModel = facts["printerModel"]!!.jsonPrimitive.content,
            gcodeFlavor = facts["gcodeFlavor"]!!.jsonPrimitive.content,
            volume = Volume(volume["x"]!!.jsonPrimitive.content.toDouble(), volume["y"]!!.jsonPrimitive.content.toDouble(), volume["z"]!!.jsonPrimitive.content.toDouble()),
        )
    }

    private fun matchOf(name: String) = when (name) {
        "exact" -> Match.Exact
        "larger" -> Match.Larger
        "mismatch" -> Match.Mismatch
        "blocked" -> Match.Blocked
        "unknown" -> Match.Unknown
        else -> error(name)
    }

    @Test
    fun `AC8 every case of match-cases json matches`() {
        assertEquals(6, cases.size)
        for (entry in cases) {
            val case = entry.jsonObject
            val pk = pkPrinter(case)
            val matched = printers.map { it to PrinterMatcher.match(pk, it) }
            for ((id, expected) in case["expected"]!!.jsonObject) {
                val actual = matched.first { it.first.id == id }.second
                val list = (expected as JsonArray)
                assertEquals(matchOf(list[0].jsonPrimitive.content), actual.match, "${pk.name} vs $id")
                val tag = list[1].let { if (it is JsonNull) null else it.jsonPrimitive.content }
                assertEquals(tag, actual.tag, "${pk.name} vs $id tag")
            }
            val preselect = case["preselect"]!!.let { if (it is JsonNull) null else it.jsonPrimitive.content }
            assertEquals(preselect, PrinterMatcher.preselect(matched, remembered = null), "${pk.name} preselect")
        }
    }

    @Test
    fun `AC8 unknown family or volume is never preselected by fit`() {
        val unknownPk = PkPrinter(id = null, name = "Custom", printerModel = "", gcodeFlavor = "", volume = Volume(220.0, 220.0, 250.0))
        val rows = printers.map { it to PrinterMatcher.match(unknownPk, it) }
        assertNull(PrinterMatcher.preselect(rows, remembered = null))
        assertEquals(emptyList(), rows.filter { it.second.match == Match.Exact || it.second.match == Match.Larger })
        assertEquals(null, rows.first { it.second.match == Match.Unknown }.second.tag)
    }

    @Test
    fun `AC9 a remembered printer wins over the only exact match but not when it mismatches`() {
        val pk = voronPrinter().copy(volume = Volume(350.0, 350.0, 325.0))
        val rows = printers.map { it to PrinterMatcher.match(pk, it) }
        assertEquals("voron350-garage", PrinterMatcher.preselect(rows, remembered = "voron350-garage"))
        assertEquals("ratrig500", PrinterMatcher.preselect(rows, remembered = "ratrig500"))
        assertNull(PrinterMatcher.preselect(rows, remembered = "mk4"))
        assertNull(PrinterMatcher.preselect(rows, remembered = "p2s"))
    }

    @Test
    fun `family and model rules of the contract`() {
        assertEquals("a1mini", PrinterMatcher.normalizeBambuModel("A1 mini"))
        assertEquals("x1c", PrinterMatcher.normalizeBambuModel("X1 Carbon"))
        assertEquals("p2s", PrinterMatcher.normalizeBambuModel(" P2S"))
        assertNull(PrinterMatcher.normalizeBambuModel("A2L"))
        assertEquals("centauri2", PkPrinter(null, "x", "Elegoo Centauri Carbon 2", "klipper", null).model)
        assertEquals("centauri", PkPrinter(null, "x", "Elegoo Centauri Carbon", "klipper", null).model)
        assertEquals(PkPrinter.FAMILY_MARLIN, PkPrinter(null, "x", "", "reprapfirmware", null).family)
    }

    @Test
    fun `detail line leaves out missing parts`() {
        assertEquals("Moonraker · Klipper · 355 × 355 × 340 mm", PrinterMatcher.detail(printers.first { it.id == "voron350" }))
        assertEquals("Bambu Lab · 256 × 256 × 256 mm", PrinterMatcher.detail(printers.first { it.id == "p2s" }))
        assertEquals("Moonraker · Klipper", PrinterMatcher.detail(printers.first { it.id == "no-profile" }))
    }

    @Test
    fun `fixture documents of the contract parse`() {
        assertEquals(OctoAppAvailability.NoPrinters, OctoAppReading.interpret(RawOctoApp(true, true, fixture("printers-empty.json"))))
        assertEquals(OctoAppAvailability.UpdateNeeded, OctoAppReading.interpret(RawOctoApp(true, true, fixture("printers-v2-unknown.json"))))
        assertEquals(12, printers.size)
        assertEquals(true, printers.first { it.id == "octo-default" }.volumeIsDefault)
        assertNull(printers.first { it.id == "bambu-new" }.volume)
    }
}
