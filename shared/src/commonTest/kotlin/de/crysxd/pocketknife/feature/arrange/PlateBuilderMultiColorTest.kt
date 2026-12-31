package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.engine.PlateJson
import de.crysxd.pocketknife.engine.parseFilamentStats
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** multi-color spec AC24 / AC27 / AC25 on the plate the engine gets and the statistics it returns. */
class PlateBuilderMultiColorTest {
    private val bed = Bed(width = 256.0, depth = 256.0, height = 256.0)
    private val single = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", filamentSlot = 1)
    private val multiPart = ProjectObject(
        id = "b", name = "B", meshFile = "objects/b.stl",
        parts = listOf(
            ProjectPart(id = "p1", name = "Body", meshFile = "objects/b-p1.stl", filamentSlot = 0),
            ProjectPart(id = "p2", name = "Eyes", meshFile = "objects/b-p2.stl", filamentSlot = 5),
        ),
    )

    private fun plate(slots: Int) = PlateBuilder.plate(
        objects = listOf(single, multiPart),
        meshPath = { "/m/${it.meshFile}" },
        bed = bed,
        slots = slots,
        partPath = { "/m/${it.meshFile}" },
    )

    @Test
    fun `AC27 one slot sends no filament keys and no parts`() {
        val p = plate(slots = 1)
        assertTrue(p.objects.all { it.filament == null && it.parts == null })
        val json = PlateJson.encode(p)
        assertFalse("\"filament\"" in json, json)
        assertFalse("\"parts\"" in json, json)
    }

    @Test
    fun `AC24 several slots send 1-based slots and the parts clamped to the slot count`() {
        val p = plate(slots = 3)
        assertEquals(2, p.objects[0].filament)
        val parts = p.objects[1].parts!!
        assertEquals(listOf("Body" to 1, "Eyes" to 3), parts.map { it.name to it.filament })
        assertEquals("/m/objects/b-p2.stl", parts[1].meshPath)
        assertNull(p.objects[0].parts)
        assertFalse("null" in PlateJson.encode(p))
    }

    @Test
    fun `clones of a multi-part object are one plate object with instances and the parts filaments`() {
        val clone = multiPart.copy(id = "c", cloneGroup = "g", transform = Transform(position = listOf(50.0, 0.0, 0.0)))
        val original = multiPart.copy(cloneGroup = "g")
        val p = PlateBuilder.plate(
            objects = listOf(single, original, clone),
            meshPath = { "/m/${it.meshFile}" },
            bed = bed,
            slots = 6,
            partPath = { "/m/${it.meshFile}" },
        )
        assertEquals(2, p.objects.size)
        val group = p.objects[1]
        assertEquals(2, group.instances.size)
        assertEquals(listOf(1, 6), group.parts!!.map { it.filament })
        assertEquals(50.0, group.instances[1].position[0])
        assertEquals(2, p.objects[0].filament)
    }

    @Test
    fun `AC25 the engine statistics parse into per-slot usage`() {
        val (changes, filaments) = parseFilamentStats(
            """{"filament_changes": 100, "filaments": [{"slot": 1, "used_mm": 4506.3, "used_g": 13.66, "model_g": 3.63, "support_g": 0,
               "tower_g": 3.09, "flush_g": 6.93}, {"slot": 2, "used_mm": 4607.9, "used_g": 13.97, "model_g": 3.63, "support_g": 0,
               "tower_g": 2.04, "flush_g": 8.29}]}""",
        )
        assertEquals(100, changes)
        assertEquals(listOf(1, 2), filaments.map { it.slot })
        assertEquals(6.93, filaments[0].flushGrams)
        assertEquals(13.97, filaments[1].grams)
    }
}
