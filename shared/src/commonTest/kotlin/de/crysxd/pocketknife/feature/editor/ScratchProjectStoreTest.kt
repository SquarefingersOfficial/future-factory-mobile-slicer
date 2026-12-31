package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class ScratchProjectStoreTest {
    @Test
    fun modelSurvivesMovedContainer() {
        // iOS moves the app container on reinstall/update; stored paths must be relative.
        val root = TestFiles.newDir()
        TestFiles.write("$root/in.stl", TestFiles.boxStl(x = 1f, y = 1f, z = 1f))
        val saved = FileScratchProjectStore("$root/old").saveModel(tempPath = "$root/in.stl", name = "cube")
        val fileName = saved.path.substringAfterLast('/')
        Files.mkdirs("$root/new")
        Files.move("$root/old/$fileName", "$root/new/$fileName")
        Files.move("$root/old/model.txt", "$root/new/model.txt")

        val loaded = FileScratchProjectStore("$root/new").loadModel()
        assertEquals(StoredModel(path = "$root/new/$fileName", name = "cube"), loaded)
    }
}
