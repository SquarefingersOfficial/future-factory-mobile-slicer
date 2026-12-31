package de.crysxd.pocketknife.feature.editor

import kotlin.test.Test
import kotlin.test.assertEquals

/** Multi-plate AC16: the file Print / Share send always carries the plate number. */
class PrintFileNameTest {

    @Test
    fun `AC16 one plate with the default name gets the plate number`() {
        assertEquals("Benchy - Plate 1", PrintFileName.of(project = "Benchy", plateName = "Plate 1", number = 1))
    }

    @Test
    fun `AC16 blank plate name falls back to the default name`() {
        assertEquals("Benchy - Plate 3", PrintFileName.of(project = "Benchy", plateName = "  ", number = 3))
    }

    @Test
    fun `AC16 renamed plates keep the number so equal names never collide`() {
        assertEquals("Benchy - 2 Supports", PrintFileName.of(project = "Benchy", plateName = "Supports", number = 2))
        assertEquals("Benchy - 3 Supports", PrintFileName.of(project = "Benchy", plateName = "Supports", number = 3))
    }

    @Test
    fun `AC16 a plate named after another plate's default name still gets its own number`() {
        assertEquals("Benchy - 2 Plate 3", PrintFileName.of(project = "Benchy", plateName = "Plate 3", number = 2))
    }
}
