package de.crysxd.pocketknife.core

import de.crysxd.pocketknife.TestFiles
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ZipWriterTest {
    private fun readBack(zip: ByteArray, name: String): ByteArray {
        val path = "${TestFiles.newDir()}/z.zip"
        TestFiles.write(path, zip)
        return FileSystem.SYSTEM.openZip(path.toPath()).source("/$name".toPath()).buffer().use { it.readByteArray() }
    }

    @Test
    fun `deflated entries round trip`() {
        val text = buildString { repeat(2000) { append("line $it of the log, very repetitive\n") } }.encodeToByteArray()
        val noise = Random(7).nextBytes(5000)
        val zip = ZipWriter.write(listOf("app.log" to text, "dir/" to ByteArray(0), "empty.txt" to ByteArray(0), "noise.bin" to noise))
        assertContentEquals(text, readBack(zip, "app.log"))
        assertContentEquals(noise, readBack(zip, "noise.bin"))
        assertEquals(0, readBack(zip, "empty.txt").size)
    }

    @Test
    fun `compressible two megabyte entry shrinks below twenty percent`() {
        val text = buildString { while (length < 2_000_000) append("2026-11-19 12:00:00 I/Engine: slicing layer ${length % 977}\n") }.encodeToByteArray()
        val zip = ZipWriter.write(listOf("app.log" to text))
        assertTrue(zip.size < text.size / 5, "zip ${zip.size} of ${text.size}")
        assertContentEquals(text, readBack(zip, "app.log"))
    }

    @Test
    fun `incompressible entry is stored`() {
        val noise = Random(1).nextBytes(4000)
        val zip = ZipWriter.write(listOf("x.3mf" to noise))
        assertTrue(zip.size < noise.size + 200, "no growth beyond headers")
        // local header method field at offset 8
        assertEquals(0, (zip[8].toInt() and 0xff) or ((zip[9].toInt() and 0xff) shl 8))
    }
}
