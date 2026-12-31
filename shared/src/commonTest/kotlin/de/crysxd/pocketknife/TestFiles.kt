package de.crysxd.pocketknife

import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeFloatLe
import kotlinx.io.writeIntLe
import kotlinx.io.writeShortLe
import kotlin.random.Random

/** Temp files for tests (JVM + iOS simulator). */
object TestFiles {
    fun newDir(): String {
        val dir = Path(SystemTemporaryDirectory, "pk-test-${Random.nextLong(0, Long.MAX_VALUE).toString(36)}")
        SystemFileSystem.createDirectories(dir)
        return dir.toString()
    }

    fun write(path: String, bytes: ByteArray) {
        SystemFileSystem.sink(Path(path)).buffered().use { it.write(bytes) }
    }

    /** Binary STL of an axis-aligned box (12 triangles). */
    fun boxStl(x: Float, y: Float, z: Float): ByteArray {
        val v = listOf(
            floatArrayOf(0f, 0f, 0f), floatArrayOf(x, 0f, 0f), floatArrayOf(x, y, 0f), floatArrayOf(0f, y, 0f),
            floatArrayOf(0f, 0f, z), floatArrayOf(x, 0f, z), floatArrayOf(x, y, z), floatArrayOf(0f, y, z),
        )
        val faces = listOf(
            intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
            intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
            intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7),
        )
        val buffer = Buffer()
        buffer.write(ByteArray(80))
        buffer.writeIntLe(faces.size)
        faces.forEach { f ->
            repeat(3) { buffer.writeFloatLe(0f) }
            f.forEach { i -> v[i].forEach { buffer.writeFloatLe(it) } }
            buffer.writeShortLe(0)
        }
        return buffer.readByteArrayCompat()
    }

    private fun Buffer.readByteArrayCompat(): ByteArray {
        val out = ByteArray(size.toInt())
        var i = 0
        while (!exhausted()) out[i++] = readByte()
        return out
    }
}
