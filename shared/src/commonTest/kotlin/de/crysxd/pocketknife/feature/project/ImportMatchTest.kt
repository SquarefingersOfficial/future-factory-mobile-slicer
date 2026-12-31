package de.crysxd.pocketknife.feature.project

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The matcher behind "Match filaments" (multi-color AC39, AC40) and the parsers of the engine's 3MF sidecar. */
class ImportMatchTest {
    private fun filament(color: Long?, name: String = "") = FileFilament(color = color, name = name, orcaId = "", type = "PLA")

    private fun build(colors: List<Long?>, profile: (Int) -> SlotOption, base: List<SlotOption> = emptyList(), max: Int = 24) = ImportMatch.build(
        fileName = "x.3mf",
        info = ThreeMfInfo(filaments = colors.map { filament(it) }),
        used = colors.indices.toList(),
        objects = colors.indices.map { NewObject(name = "o$it", meshTempPath = "", filamentSlot = it) },
        profileOf = profile,
        base = base,
        maxSlots = max,
    )

    private val pla = SlotOption(ref = "pla", name = "PLA", color = 0xFFFF9A4D)
    private val petg = SlotOption(ref = "petg", name = "PETG", color = 0xFF3D8BFF)

    @Test
    fun oneSlotPerFilamentWithTheFileColourAndIdenticalOnesMerged() {
        val match = build(colors = listOf(0xFFFF0000, 0xFF00FF00, 0xFFFF0000), profile = { pla })
        assertEquals(listOf(0, 1, 0), match.targets)
        assertEquals(listOf(0xFFFF0000, 0xFF00FF00), match.slots.map { it.color })
    }

    @Test
    fun sameColourButOtherProfileGetsItsOwnSlot() {
        val match = build(colors = listOf(0xFFFF0000, 0xFFFF0000), profile = { if (it == 0) pla else petg })
        assertEquals(listOf(0, 1), match.targets)
    }

    @Test
    fun projectSlotsAreReusedForTheSameProfileAndACloseColourOnly() {
        val base = listOf(pla.copy(color = 0xFF204060))
        val close = build(colors = listOf(0xFF254565), profile = { pla }, base = base)
        assertEquals(listOf(0), close.targets, "RGB distance 8.7")
        val far = build(colors = listOf(0xFF507090), profile = { pla }, base = base)
        assertEquals(listOf(1), far.targets, "RGB distance 83")
        val otherProfile = build(colors = listOf(0xFF204060), profile = { petg }, base = base)
        assertEquals(listOf(1), otherProfile.targets)
        assertEquals(1, close.slots.size, "no slot created when reused")
    }

    @Test
    fun filamentsWithoutAColourAreNotMergedIntoOneSlot() {
        val match = build(colors = listOf(null, null, null), profile = { pla })
        assertEquals(listOf(0, 1, 2), match.targets)
    }

    @Test
    fun overTheLimitTheRestSharesTheLastSlot() {
        val colors = (1..27).map { 0xFF000000 or (it * 9L shl 16) or (it * 5L shl 8) or (255L - it * 7) }
        val match = build(colors = colors, profile = { pla })
        assertEquals(24, match.slots.size)
        assertEquals(listOf(24, 25, 26), match.overflowRows)
        assertEquals(List(3) { 23 }, match.targets.takeLast(3))
    }

    @Test
    fun unusedCreatedSlotsAreDroppedWhenTheFinalSlotsAreWorkedOut() {
        val match = build(colors = listOf(0xFFFF0000, 0xFF00FF00, 0xFF0000FF), profile = { pla }).withPick(row = 1, slot = 0)
        val done = match.finish(match.targets.indices.map { NewObject(name = "o$it", meshTempPath = "", filamentSlot = it) })
        assertEquals(listOf(0xFFFF0000, 0xFF0000FF), done.newSlots.map { it.color })
        assertEquals(listOf(0, 0, 1), done.objects.map { it.filamentSlot })
    }

    @Test
    fun sourceNameIsMakerWorldWhenTheFileSaysSoElseTheSlicer() {
        assertEquals("MakerWorld", ImportMatch.sourceName(ThreeMfInfo(source = ThreeMfSource.Bambu, origin = "MakerWorld")))
        assertEquals("Bambu Studio", ImportMatch.sourceName(ThreeMfInfo(source = ThreeMfSource.Bambu)))
        assertEquals("PrusaSlicer", ImportMatch.sourceName(ThreeMfInfo(source = ThreeMfSource.Prusa)))
        assertNull(ImportMatch.sourceName(ThreeMfInfo()))
    }

    @Test
    fun sidecarOfTheEngineIsParsedIntoPartsFilamentsAndFlags() {
        val sidecar = assertNotNull(
            ThreeMfSidecar.parse(
                """{"source":"bambu","application":"BambuStudio-02.01","origin":"MakerWorld","painted":true,"skipped_volumes":2,
                  "filaments":[{"color":"#F3F4F6","name":"Bambu PLA Basic @BBL X1C","id":"GFA00","type":"PLA"},{"color":"","name":"","id":"","type":""}],
                  "objects":[{"name":"Dragon","stl":"/t/object-0.stl","parts":[{"name":"Body","stl":"/t/object-0-part-0.stl","extruder":1},{"name":"Eyes","stl":"/t/object-0-part-1.stl","extruder":3}]}]}""",
            ),
        )
        assertEquals(ThreeMfSource.Bambu, sidecar.info.source)
        assertTrue(sidecar.info.painted)
        assertEquals(2, sidecar.info.skippedVolumes)
        assertEquals(FileFilament(color = 0xFFF3F4F6, name = "Bambu PLA Basic @BBL X1C", orcaId = "GFA00", type = "PLA"), sidecar.info.filaments[0])
        assertNull(sidecar.info.filaments[1].color)
        assertEquals(listOf("Body" to 1, "Eyes" to 3), sidecar.partsByMesh["/t/object-0.stl"]!!.map { it.name to it.extruder })
        assertNull(ThreeMfSidecar.parse("not json"))
    }

    @Test
    fun prusaConfigFillsTheFilamentsOrcasLoaderLeavesEmpty() {
        val info = PrusaConfig.enrich(
            info = ThreeMfInfo(source = ThreeMfSource.Prusa, filaments = List(2) { FileFilament(color = null, name = "", orcaId = "", type = "") }),
            config = "; extruder_colour = \"\";\"#112233\"\n; filament_colour = #FF8000;#2563EB\n; filament_settings_id = \"Prusament PLA\";\"Generic PETG\"\n; filament_type = PLA;PETG\n",
        )
        assertEquals(listOf(0xFFFF8000, 0xFF112233), info.filaments.map { it.color }, "an extruder colour wins over the filament colour")
        assertEquals(listOf("Prusament PLA", "Generic PETG"), info.filaments.map { it.name })
        assertEquals(listOf("PLA", "PETG"), info.filaments.map { it.type })
        val untouched = ThreeMfInfo(source = ThreeMfSource.Prusa, filaments = List(2) { filament(null) })
        assertEquals(untouched, PrusaConfig.enrich(info = untouched, config = "; nothing = here"))
    }
}
