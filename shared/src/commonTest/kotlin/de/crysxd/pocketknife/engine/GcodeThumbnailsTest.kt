package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.ThumbnailSize
import de.crysxd.pocketknife.core.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** gcode-thumbnails spec. */
class GcodeThumbnailsTest {

    private val handoff = ThumbnailSize(256, 256)

    // AC1: Orca's format, legacy sizes without format, default when unset; AC8: plus the OctoApp picture
    @Test
    fun sizesFollowTheThumbnailsOption() {
        assertEquals(listOf(ThumbnailSize(48, 48), ThumbnailSize(300, 300), handoff), GcodeThumbnails.sizes(value = null, bambu = false))
        assertEquals(listOf(ThumbnailSize(32, 32), ThumbnailSize(400, 300), handoff), GcodeThumbnails.sizes(value = "32x32/QOI, 400x300/PNG", bambu = false))
        assertEquals(listOf(ThumbnailSize(96, 96), ThumbnailSize(300, 300), handoff), GcodeThumbnails.sizes(value = "96x96,300x300", bambu = false))
        assertEquals(listOf(ThumbnailSize(16, 16), handoff), GcodeThumbnails.sizes(value = "\"16x16/PNG\"", bambu = false))
        assertEquals(listOf(handoff), GcodeThumbnails.sizes(value = "256x256/PNG", bambu = false))
    }

    // AC5: empty = none in the G-code (only the OctoApp picture); bad / duplicate / huge entries are skipped (the engine reports an invalid value)
    @Test
    fun emptyOrBadEntriesGiveNoSize() {
        assertEquals(listOf(handoff), GcodeThumbnails.sizes(value = "", bambu = false))
        assertEquals(listOf(ThumbnailSize(48, 48), handoff), GcodeThumbnails.sizes(value = "48x48/PNG,foo,48x48/JPG,0x10,5000x5000", bambu = false))
    }

    // AC8: the OctoApp picture of a slice
    @Test
    fun platePictureIsTheBambuPictureOrTheHandoffSize() {
        val dir = TestFiles.newDir()
        assertEquals(null, GcodeThumbnails.platePicture(dir))
        Files.writeBytes("$dir/256x256.png", byteArrayOf(1))
        assertEquals("$dir/256x256.png", GcodeThumbnails.platePicture(dir))
        Files.writeBytes("$dir/512x512.png", byteArrayOf(1))
        assertEquals("$dir/512x512.png", GcodeThumbnails.platePicture(dir))
    }

    // AC3: Bambu printers only need the 3MF plate picture
    @Test
    fun bambuGetsThePlatePicture() {
        assertEquals(listOf(ThumbnailSize(512, 512)), GcodeThumbnails.sizes(value = "48x48/PNG", bambu = true))
    }

    @Test
    fun picturesAreWrittenAsPngFiles() {
        val dir = TestFiles.newDir() + "/thumbs"
        val written = GcodeThumbnails.write(
            images = listOf(
                CanvasEvent.ThumbnailImage(width = 48, height = 48, dataUrl = "data:image/png;base64,iVBORw0KGgoAAQID"),
                CanvasEvent.ThumbnailImage(width = 300, height = 300, dataUrl = "data:image/png;base64,%%%"),
            ),
            dir = dir,
        )
        assertEquals(1, written)
        assertContentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 1, 2, 3), Files.readBytes("$dir/48x48.png"))
        assertFalse(Files.exists("$dir/300x300.png"))
    }
}
