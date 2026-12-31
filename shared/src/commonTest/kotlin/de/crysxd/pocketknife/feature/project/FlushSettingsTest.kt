package de.crysxd.pocketknife.feature.project

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [FlushSettings]: the matrix helpers and the project file field (multi-color spec AC47 to AC52). */
class FlushSettingsTest {
    private val matrix2 = listOf(0.0, 12.0, 21.0, 0.0)

    @Test
    fun `AC51 move permutes rows and columns together`() {
        val moved = FlushSettings.reshaped(matrix = listOf(0.0, 12.0, 13.0, 21.0, 0.0, 23.0, 31.0, 32.0, 0.0), oldN = 3, nozzles = 1, order = listOf(0, 2, 1)) { _, _, _ -> -1.0 }
        assertEquals(listOf(0.0, 13.0, 12.0, 31.0, 0.0, 32.0, 21.0, 23.0, 0.0), moved)
    }

    @Test
    fun `AC51 remove drops a row and a column`() {
        val removed = FlushSettings.reshaped(matrix = listOf(0.0, 12.0, 13.0, 21.0, 0.0, 23.0, 31.0, 32.0, 0.0), oldN = 3, nozzles = 1, order = listOf(0, 2)) { _, _, _ -> -1.0 }
        assertEquals(listOf(0.0, 13.0, 31.0, 0.0), removed)
    }

    @Test
    fun `AC51 add takes the new row and column from the fill and keeps the diagonal at zero`() {
        val added = FlushSettings.reshaped(matrix = matrix2, oldN = 2, nozzles = 1, order = listOf(0, 1, null)) { _, from, to -> (from * 10 + to).toDouble() }
        assertEquals(listOf(0.0, 12.0, 2.0, 21.0, 0.0, 12.0, 20.0, 21.0, 0.0), added)
    }

    @Test
    fun `AC51 every nozzle is reshaped on its own`() {
        val two = matrix2 + listOf(0.0, 112.0, 121.0, 0.0)
        val removed = FlushSettings.reshaped(matrix = two + two.map { it }.take(0), oldN = 2, nozzles = 2, order = listOf(1, 0)) { _, _, _ -> -1.0 }
        assertEquals(listOf(0.0, 21.0, 12.0, 0.0, 0.0, 121.0, 112.0, 0.0), removed)
    }

    @Test
    fun `AC49 the shown number is the raw value times the multiplier and back`() {
        assertEquals(31, FlushSettings.display(raw = 102.0, multiplier = 0.3))
        assertEquals(1667.0, FlushSettings.raw(display = 500.0, multiplier = 0.3))
        assertEquals(0.0, FlushSettings.raw(display = 500.0, multiplier = 0.0))
    }

    @Test
    fun `AC48 only an edited matrix of the right size is used`() {
        assertTrue(FlushSettings(auto = false, matrix = matrix2).usesMatrix(n = 2, nozzles = 1))
        assertFalse(FlushSettings(auto = false, matrix = matrix2).usesMatrix(n = 2, nozzles = 2))
        assertFalse(FlushSettings(auto = true, matrix = matrix2).usesMatrix(n = 2, nozzles = 1))
        assertFalse(FlushSettings(auto = false, matrix = null).usesMatrix(n = 2, nozzles = 1))
    }

    @Test
    fun `the config text keeps whole numbers short`() {
        assertEquals("0,1667,201.5,0", FlushSettings.text(listOf(0.0, 1667.0, 201.5, 0.0)))
    }

    @Test
    fun `a project file without flush reads as automatic and a stored one reads back`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val file = ProjectFile(id = "p", name = "n", createdAt = 1, modifiedAt = 1, printerId = "x", printProfileId = "y", filamentIds = listOf("a"), plates = listOf(de.crysxd.pocketknife.feature.project.ProjectPlate(id = "pl", name = "Plate 1")))
        assertNull(json.decodeFromString<ProjectFile>(json.encodeToString(ProjectFile.serializer(), file)).flush)
        val text = json.encodeToString(ProjectFile.serializer(), file.copy(flush = FlushSettings(auto = false, matrix = matrix2, multiplier = listOf(0.4))))
        assertEquals(FlushSettings(auto = false, matrix = matrix2, multiplier = listOf(0.4)), json.decodeFromString<ProjectFile>(text).flush)
        assertNull(json.decodeFromString<ProjectFile>(text.replace(Regex(""","flush":\{.*\}\}$"""), "}")).flush)
    }
}
