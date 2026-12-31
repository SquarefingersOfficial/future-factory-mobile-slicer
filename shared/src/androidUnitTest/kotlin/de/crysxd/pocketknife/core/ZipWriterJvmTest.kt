package de.crysxd.pocketknife.core

import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ZipWriterJvmTest {
    @Test
    fun `java zip file reads deflated entries`() {
        val text = "hello hello hello hello\n".repeat(5000).encodeToByteArray()
        val file = File.createTempFile("pk-zip", ".zip")
        try {
            file.writeBytes(ZipWriter.write(listOf("a/app.log" to text, "b.txt" to "hi".encodeToByteArray())))
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("a/app.log")
                assertEquals(ZipEntry.DEFLATED, entry.method)
                assertEquals(text.size.toLong(), entry.size)
                assertContentEquals(text, zip.getInputStream(entry).readBytes())
                assertEquals(ZipEntry.STORED, zip.getEntry("b.txt").method)
            }
        } finally {
            file.delete()
        }
    }
}
