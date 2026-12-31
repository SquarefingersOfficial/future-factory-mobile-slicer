package de.crysxd.pocketknife.model

import de.crysxd.pocketknife.TestFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StlReaderTest {
    private val dir = TestFiles.newDir()

    @Test
    fun binaryBoxSize() {
        TestFiles.write("$dir/box.stl", TestFiles.boxStl(x = 20f, y = 30f, z = 40f))
        val info = StlReader.inspect("$dir/box.stl")
        assertEquals(12, info.triangles)
        assertEquals(Size3(x = 20.0, y = 30.0, z = 40.0), info.size)
    }

    @Test
    fun asciiSize() {
        val ascii = """
            solid test
              facet normal 0 0 1
                outer loop
                  vertex 0 0 0
                  vertex 10 0 0
                  vertex 0 5.5 2
                endloop
              endfacet
            endsolid test
        """.trimIndent()
        TestFiles.write("$dir/a.stl", ascii.encodeToByteArray())
        val info = StlReader.inspect("$dir/a.stl")
        assertEquals(1, info.triangles)
        assertEquals(Size3(x = 10.0, y = 5.5, z = 2.0), info.size)
    }

    @Test
    fun garbageIsRejected() {
        TestFiles.write("$dir/x.stl", "hello this is not an stl at all".encodeToByteArray())
        val e = assertFailsWith<InvalidStlException> { StlReader.inspect("$dir/x.stl") }
        assertEquals(InvalidStlException.Reason.NotStl, e.reason)
    }

    @Test
    fun emptyAsciiIsRejected() {
        TestFiles.write("$dir/e.stl", "solid empty\nendsolid empty\n".encodeToByteArray())
        val e = assertFailsWith<InvalidStlException> { StlReader.inspect("$dir/e.stl") }
        assertEquals(InvalidStlException.Reason.Empty, e.reason)
    }
}
