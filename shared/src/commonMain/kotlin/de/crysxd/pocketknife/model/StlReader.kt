package de.crysxd.pocketknife.model

import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readFloatLe
import kotlinx.io.readLine
import kotlinx.io.readUIntLe

/** Size of a mesh in millimetres (axis-aligned bounding box). */
data class Size3(
    val x: Double,
    val y: Double,
    val z: Double,
)

data class StlInfo(
    val triangles: Long,
    val size: Size3,
)

class InvalidStlException(
    val reason: Reason,
    message: String,
) : Exception(message) {
    enum class Reason { NotStl, Empty }
}

/** Reads triangle count and bounding box of binary or ASCII STL files. Blocking, streams the file. */
object StlReader {

    fun inspect(path: String): StlInfo {
        val file = Path(path)
        val fileSize = SystemFileSystem.metadataOrNull(file)?.size ?: throw InvalidStlException(InvalidStlException.Reason.NotStl, "Missing file")
        if (fileSize < 15) throw InvalidStlException(InvalidStlException.Reason.NotStl, "File too small ($fileSize bytes)")

        val binaryCount = if (fileSize >= 84) {
            SystemFileSystem.source(file).buffered().use { source ->
                source.skip(80)
                source.readUIntLe().toLong()
            }
        } else {
            -1
        }
        // Binary STL files can start with "solid" too, so the size check decides.
        return if (binaryCount >= 0 && fileSize == 84 + binaryCount * 50) {
            SystemFileSystem.source(file).buffered().use { readBinary(it, binaryCount) }
        } else {
            SystemFileSystem.source(file).buffered().use { readAscii(it) }
        }
    }

    /**
     * Streams all vertices (x y z floats) in chunks of at most [chunkVertices] vertices to [sink] (array is reused between calls; only the
     * first `count * 3` floats are valid). Same format detection as [inspect]; blocking.
     */
    fun readVertices(path: String, chunkVertices: Int, sink: (vertices: FloatArray, count: Int) -> Unit) {
        val file = Path(path)
        val fileSize = SystemFileSystem.metadataOrNull(file)?.size ?: throw InvalidStlException(InvalidStlException.Reason.NotStl, "Missing file")
        val binaryCount = if (fileSize >= 84) {
            SystemFileSystem.source(file).buffered().use { source ->
                source.skip(80)
                source.readUIntLe().toLong()
            }
        } else {
            -1
        }
        val buffer = FloatArray(chunkVertices * 3)
        var filled = 0
        fun add(x: Float, y: Float, z: Float) {
            buffer[filled * 3] = x
            buffer[filled * 3 + 1] = y
            buffer[filled * 3 + 2] = z
            if (++filled == chunkVertices) {
                sink(buffer, filled)
                filled = 0
            }
        }
        if (binaryCount >= 0 && fileSize == 84 + binaryCount * 50) {
            SystemFileSystem.source(file).buffered().use { source ->
                source.skip(84)
                repeat(binaryCount.toInt()) {
                    source.skip(12)
                    repeat(3) { add(source.readFloatLe(), source.readFloatLe(), source.readFloatLe()) }
                    source.skip(2)
                }
            }
        } else {
            SystemFileSystem.source(file).buffered().use { source ->
                while (true) {
                    val line = source.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("vertex")) continue
                    val parts = trimmed.split(' ', '\t').filter { it.isNotEmpty() }
                    if (parts.size < 4) throw InvalidStlException(InvalidStlException.Reason.NotStl, "Bad vertex line")
                    add(
                        parts[1].toFloatOrNull() ?: throw InvalidStlException(InvalidStlException.Reason.NotStl, "Bad vertex line"),
                        parts[2].toFloatOrNull() ?: throw InvalidStlException(InvalidStlException.Reason.NotStl, "Bad vertex line"),
                        parts[3].toFloatOrNull() ?: throw InvalidStlException(InvalidStlException.Reason.NotStl, "Bad vertex line"),
                    )
                }
            }
        }
        if (filled > 0) sink(buffer, filled)
    }

    private fun readBinary(source: Source, count: Long): StlInfo {
        if (count == 0L) throw InvalidStlException(InvalidStlException.Reason.Empty, "No triangles")
        source.skip(84)
        val box = Box()
        repeat(count.toInt()) {
            source.skip(12) // normal
            repeat(3) {
                box.add(source.readFloatLe().toDouble(), source.readFloatLe().toDouble(), source.readFloatLe().toDouble())
            }
            source.skip(2)
        }
        return StlInfo(triangles = count, size = box.size())
    }

    private fun readAscii(source: Source): StlInfo {
        val first = source.readLine()?.trimStart().orEmpty()
        if (!first.startsWith("solid")) throw InvalidStlException(InvalidStlException.Reason.NotStl, "Not an STL file")
        val box = Box()
        var vertices = 0L
        while (true) {
            val line = source.readLine() ?: break
            val trimmed = line.trim()
            if (!trimmed.startsWith("vertex")) continue
            val parts = trimmed.split(' ', '\t').filter { it.isNotEmpty() }
            if (parts.size < 4) throw InvalidStlException(InvalidStlException.Reason.NotStl, "Bad vertex line")
            val x = parts[1].toDoubleOrNull()
            val y = parts[2].toDoubleOrNull()
            val z = parts[3].toDoubleOrNull()
            if (x == null || y == null || z == null) throw InvalidStlException(InvalidStlException.Reason.NotStl, "Bad vertex line")
            box.add(x, y, z)
            vertices++
        }
        if (vertices < 3) throw InvalidStlException(InvalidStlException.Reason.Empty, "No triangles")
        return StlInfo(triangles = vertices / 3, size = box.size())
    }

    private class Box {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var minZ = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var maxZ = Double.NEGATIVE_INFINITY

        fun add(x: Double, y: Double, z: Double) {
            if (x.isNaN() || y.isNaN() || z.isNaN()) throw InvalidStlException(InvalidStlException.Reason.NotStl, "NaN vertex")
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (z < minZ) minZ = z
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            if (z > maxZ) maxZ = z
        }

        fun size() = Size3(x = maxX - minX, y = maxY - minY, z = maxZ - minZ)
    }
}
