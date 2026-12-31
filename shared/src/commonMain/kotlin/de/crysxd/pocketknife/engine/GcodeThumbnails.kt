package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.canvas.CanvasEvent
import de.crysxd.pocketknife.canvas.ThumbnailSize
import de.crysxd.pocketknife.core.Files
import kotlin.io.encoding.Base64

/** G-code thumbnails: which pictures a slice needs and where the engine reads them. */
object GcodeThumbnails {

    /** Reserved engine override line (native/pocketknife/pocketknife.h): folder with `<W>x<H>.png`. */
    const val DIR_KEY = "pk_thumbnail_dir"

    /** Orca's default of `thumbnails` (used when the printer profile does not set it). */
    const val ORCA_DEFAULT = "48x48/PNG,300x300/PNG"

    /** `Metadata/plate_1.png` of a Bambu `.gcode.3mf` (AC3); also the picture OctoApp shows for Bambu printers (AC8). */
    val BAMBU_PLATE = ThumbnailSize(width = 512, height = 512)

    /** Picture OctoApp's upload sheet shows for other printers (AC8, handoff `thumb`); never written into the G-code. */
    val HANDOFF = ThumbnailSize(width = 256, height = 256)

    private const val MAX_SIDE = 1024
    private val SIZE = Regex("""^\s*"?\s*(\d+)\s*[xX]\s*(\d+)""")

    /**
     * Sizes to render for a printer config ([value] = its `thumbnails`, null = not set) plus the OctoApp picture ([HANDOFF], AC8). Bambu
     * printers: only the 3MF plate picture, their G-code carries none (AC3). Unparsable or out of range entries are skipped; the engine
     * reports an invalid value itself (AC5).
     */
    fun sizes(value: String?, bambu: Boolean): List<ThumbnailSize> {
        if (bambu) return listOf(BAMBU_PLATE)
        return (gcodeSizes(value) + HANDOFF).distinct()
    }

    /** The sizes the G-code itself gets (the printer's `thumbnails`). */
    private fun gcodeSizes(value: String?): List<ThumbnailSize> =
        (value ?: ORCA_DEFAULT).split(',')
            .mapNotNull { entry ->
                val match = SIZE.find(entry) ?: return@mapNotNull null
                val width = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val height = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE) null else ThumbnailSize(width = width, height = height)
            }
            .distinct()

    /** The plate picture of a slice for OctoApp (AC8): the 3MF picture of a Bambu slice, else [HANDOFF]; null when none was rendered. */
    fun platePicture(dir: String): String? =
        listOf(BAMBU_PLATE, HANDOFF).map { path(dir, it) }.firstOrNull { Files.exists(it) }

    /** The picture file of [size] in [dir]. */
    fun path(dir: String, size: ThumbnailSize): String = "$dir/${size.width}x${size.height}.png"

    /** Blocking. Writes the canvas pictures as PNG files into [dir]; returns how many were written (bad data URLs are skipped). */
    fun write(images: List<CanvasEvent.ThumbnailImage>, dir: String): Int {
        Files.mkdirs(dir)
        var written = 0
        for (image in images) {
            val png = runCatching { Base64.decode(image.dataUrl.substringAfter("base64,")) }.getOrNull() ?: continue
            if (png.size < 8) continue
            Files.writeBytes(path = path(dir, ThumbnailSize(width = image.width, height = image.height)), bytes = png)
            written++
        }
        return written
    }
}
