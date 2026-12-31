package de.crysxd.pocketknife.feature.paint

import de.crysxd.pocketknife.core.Files

/** What a paint file stores (painting spec AC8). [engineMode] is the mode number of the native paint API. */
enum class PaintMode(val fileTag: String, val engineMode: Int) {
    Supports("support", 0),
    Seam("seam", 1),

    /** Colour paint: state = filament slot 1..24, 0 = the part's own slot; `PKP3` files. */
    Color("color", 2),
}

/**
 * The header of a paint file: the triangle count of the mesh it belongs to and which states it uses. [usedMask] bit n = state n: 8 bits in a
 * `PKP2` file (support / seam), 25 bits in a `PKP3` file ([color], slots 1..24).
 */
data class PaintHeader(val triangles: Int, val usedMask: Int, val color: Boolean = false) {
    /** At least one triangle (part) has [state] (1 enforcer, 2 blocker; colour: the slot number). */
    fun has(state: Int): Boolean = (usedMask shr state) and 1 == 1

    /** Colour paint: the painted slots, 0-based (state n = slot n - 1), ascending. */
    val slots: List<Int> get() = (1..MAX_COLOR_STATE).filter { has(it) }.map { it - 1 }

    companion object {
        const val MAX_COLOR_STATE = 24
    }
}

/**
 * The paint file format (painting spec AC21): `PKP2` (colour paint, color-painting spec AC19: `PKP3` = the same with the mask
 * widened to a uint32 LE, header 12 bytes), uint32 LE triangle count, uint8 mask of used states (bit n = state n,
 * 1 enforcer, 2 blocker), then Orca's `TriangleSplittingData` written by the engine (native/pocketknife/pk_paint.hpp). Only the engine
 * reads and writes the payload; Kotlin reads the header. Files are immutable and content addressed (the name carries a hash of the
 * bytes), so they are never rewritten. `PKP1` files of development builds are not valid and are dropped when a project loads.
 */
object PaintFile {
    /** Header size of a `PKP2` file. */
    const val HEADER_SIZE = 9

    /** Header size of a `PKP3` file; reading this many bytes covers both. */
    const val HEADER_SIZE_PKP3 = 12
    private val MAGIC = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 'P'.code.toByte(), '2'.code.toByte())
    private val MAGIC3 = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 'P'.code.toByte(), '3'.code.toByte())

    private fun u32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or ((bytes[at + 1].toLong() and 0xFF) shl 8) or ((bytes[at + 2].toLong() and 0xFF) shl 16) or ((bytes[at + 3].toLong() and 0xFF) shl 24)

    /** The header of [bytes] (a whole file or its first [HEADER_SIZE_PKP3] bytes), null when it is neither a `PKP2` nor a `PKP3` file. */
    fun header(bytes: ByteArray): PaintHeader? {
        if (bytes.size >= HEADER_SIZE_PKP3 && MAGIC3.indices.all { bytes[it] == MAGIC3[it] }) {
            val n = u32(bytes, 4)
            val mask = u32(bytes, 8)
            return if (n <= Int.MAX_VALUE && mask <= Int.MAX_VALUE) PaintHeader(triangles = n.toInt(), usedMask = mask.toInt(), color = true) else null
        }
        if (bytes.size < HEADER_SIZE || !MAGIC.indices.all { bytes[it] == MAGIC[it] }) return null
        val n = u32(bytes, 4)
        return if (n <= Int.MAX_VALUE) PaintHeader(triangles = n.toInt(), usedMask = bytes[8].toInt() and 0xFF) else null
    }

    /** The header of the paint file at [path] without reading the payload; null when missing or not a paint file. */
    fun header(path: String): PaintHeader? = Files.readHead(path = path, count = HEADER_SIZE_PKP3)?.let(::header)

    /** 64 bit FNV-1a of [bytes] as 16 hex digits (the content address). */
    fun hash(bytes: ByteArray): String {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (b in bytes) {
            h = h xor (b.toLong() and 0xFF)
            h *= 0x100000001b3L
        }
        return h.toULong().toString(16).padStart(16, '0')
    }
}
