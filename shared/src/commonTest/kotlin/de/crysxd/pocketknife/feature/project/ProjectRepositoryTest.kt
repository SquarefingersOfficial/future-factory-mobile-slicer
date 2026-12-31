package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.editor.FileScratchProjectStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectRepositoryTest {
    private val root = TestFiles.newDir()
    private var now = 1_000L
    private val repo = FileProjectRepository(dir = "$root/projects", clock = { now++ })

    private fun stl(name: String = "in-${now}.stl"): String =
        "$root/$name".also { TestFiles.write(it, TestFiles.boxStl(x = 1f, y = 1f, z = 1f)) }

    @Test
    fun ac2ScratchModelMigratesOnceIntoAProject() {
        val scratchDir = "$root/scratch"
        val scratch = FileScratchProjectStore(scratchDir)
        scratch.saveModel(tempPath = stl(), name = "benchy")
        scratch.slicingInterrupted = true

        val project = assertNotNull(repo.migrateScratch(scratch, scratchDir))
        assertEquals("benchy", project.name)
        assertEquals(1, project.objects.size)
        assertTrue(Files.exists(repo.meshPath(project.id, project.objects.single())))
        assertTrue(repo.isSlicingInterrupted(project.id))
        assertFalse(Files.exists(scratchDir))
        assertNull(repo.migrateScratch(FileScratchProjectStore(scratchDir), scratchDir))
        assertEquals(1, repo.list().size)
    }

    @Test
    fun ac2FailedMigrationKeepsTheScratchFolder() {
        val scratchDir = "$root/scratch"
        val scratch = FileScratchProjectStore(scratchDir)
        val model = scratch.saveModel(tempPath = stl(), name = "benchy")
        // Block the project folder by making `projects` a file.
        TestFiles.write("$root/projects", ByteArray(1))
        runCatching { repo.migrateScratch(scratch, scratchDir) }
        assertTrue(Files.exists(model.path))
    }

    // instances.md AC18: a 3MF object with several instances lists one entry per instance with the same mesh
    @Test
    fun `AC18 entries sharing a mesh become one clone group with one mesh file`() {
        val shared = stl()
        val single = stl(name = "single.stl")
        val t2 = Transform(position = listOf(50.0, 0.0, 0.0))
        val project = repo.create(
            name = "plate",
            objects = listOf(
                NewObject(name = "gear", meshTempPath = shared),
                NewObject(name = "gear", meshTempPath = shared, transform = t2),
                NewObject(name = "lid", meshTempPath = single),
            ),
        )
        val (a, b, c) = project.objects
        assertEquals(a.meshFile, b.meshFile)
        assertNotNull(a.cloneGroup)
        assertEquals(a.cloneGroup, b.cloneGroup)
        assertEquals(t2, b.transform)
        assertNull(c.cloneGroup)
        assertEquals(2, Files.list("$root/projects/${project.id}/objects").size)
    }

    @Test
    fun `instances of a multi-part 3MF object become clones sharing slot parts and part meshes`() {
        val merged = stl()
        val body = stl(name = "body.stl")
        val eyes = stl(name = "eyes.stl")
        val t2 = Transform(position = listOf(50.0, 0.0, 0.0))
        fun part(name: String, path: String, slot: Int) = NewPart(name = name, meshTempPath = path, filamentSlot = slot)
        val project = repo.create(
            name = "plate",
            objects = listOf(
                NewObject(name = "toy", meshTempPath = merged, parts = listOf(part("Body", body, 0), part("Eyes", eyes, 1))),
                NewObject(name = "toy", meshTempPath = merged, transform = t2, parts = listOf(part("Body", body, 0), part("Eyes", eyes, 1))),
            ),
        )
        val (a, b) = project.objects
        assertEquals(a.cloneGroup, b.cloneGroup)
        assertNotNull(a.cloneGroup)
        assertEquals(a.parts, b.parts)
        assertEquals(listOf(0, 1), b.parts.map { it.filamentSlot })
        assertEquals(t2, b.transform)
        assertEquals(3, Files.list("$root/projects/${project.id}/objects").size, "merged mesh and two part meshes once")
        assertTrue(b.parts.all { Files.exists(repo.partPath(project.id, it)) })
    }

    @Test
    fun failedCreateLeavesNoFolderAndFailedReplaceKeepsTheProject() {
        val bad = listOf(NewObject(name = "a", meshTempPath = stl()), NewObject(name = "b", meshTempPath = "$root/missing.stl"))
        assertFailsWith<Exception> { repo.create(name = "x", objects = bad) }
        assertEquals(0, repo.list().size)

        val a = repo.create(name = "cube", meshTempPath = stl())
        assertFailsWith<Exception> { repo.replaceObjects(id = a.id, objects = bad) }
        assertEquals(a.objects, repo.load(a.id)?.objects)
        assertEquals(1, Files.list("$root/projects/${a.id}/objects").size)
    }

    @Test
    fun ac16ImportingAnExistingNameGetsACopySuffix() {
        val a = repo.create(name = "skull", meshTempPath = stl())
        val b = repo.create(name = "skull", meshTempPath = stl())
        val c = repo.create(name = "skull", meshTempPath = stl())
        assertEquals(listOf("skull", "skull copy", "skull copy 2"), listOf(a.name, b.name, c.name))
    }

    @Test
    fun ac11DuplicateNamesCountUpAndCopyIsNewest() {
        val a = repo.create(name = "cube", meshTempPath = stl())
        val first = assertNotNull(repo.duplicate(a.id))
        val second = assertNotNull(repo.duplicate(a.id))
        assertEquals("cube copy", first.name)
        assertEquals("cube copy 2", second.name)
        assertTrue(second.modifiedAt > a.modifiedAt)
        assertTrue(Files.exists(repo.meshPath(first.id, first.objects.single())))
    }

    @Test
    fun ac13DeletedProjectIsHiddenAndRestorableAndPurged() {
        val a = repo.create(name = "cube", meshTempPath = stl())
        repo.markDeleted(a.id)
        assertEquals(0, repo.list().size)
        repo.restore(a.id)
        assertEquals(1, repo.list().size)
        repo.markDeleted(a.id)
        repo.purgePending()
        assertFalse(Files.exists("$root/projects/${a.id}"))
    }

    @Test
    fun ac19SaveBumpsModifiedAtAndRenamePersists() {
        val a = repo.create(name = "cube", meshTempPath = stl())
        val renamed = assertNotNull(repo.rename(a.id, "bigger cube"))
        assertTrue(renamed.modifiedAt > a.modifiedAt)
        assertEquals("bigger cube", repo.load(a.id)?.name)
        assertFalse(Files.exists("$root/projects/${a.id}/project.json.tmp"))
    }

    @Test
    fun ac22ReplaceSwapsObjectsAndRemovesOldMesh() {
        val a = repo.create(name = "cube", meshTempPath = stl("one.stl"))
        val oldMesh = repo.meshPath(a.id, a.objects.single())
        val b = repo.replaceWithModel(id = a.id, name = "other", meshTempPath = stl("two.stl"))
        assertEquals(1, b.objects.size)
        assertFalse(Files.exists(oldMesh))
        assertTrue(Files.exists(repo.meshPath(b.id, b.objects.single())))
    }

    @Test
    fun ac26UnknownNewerVersionAndCorruptJsonAreFlagged() {
        val a = repo.create(name = "cube", meshTempPath = stl())
        val tooNew = repo.create(name = "future", meshTempPath = stl())
        Files.writeText(
            "$root/projects/${tooNew.id}/project.json",
            """{"formatVersion":99,"name":"future","modifiedAt":5,"somethingNew":true}""",
        )
        val damaged = repo.create(name = "broken", meshTempPath = stl())
        Files.writeText("$root/projects/${damaged.id}/project.json", "{nope")

        val byId = repo.list().associateBy { it.id }
        assertEquals(ProjectStatus.Ok, byId.getValue(a.id).status)
        assertEquals(ProjectStatus.TooNew, byId.getValue(tooNew.id).status)
        assertEquals("future", byId.getValue(tooNew.id).name)
        assertEquals(ProjectStatus.Damaged, byId.getValue(damaged.id).status)
        assertNull(repo.load(tooNew.id))
        assertNull(repo.load(damaged.id))
    }

    @Test
    fun ac26ProjectJsonHoldsOnlyRelativePaths() {
        val a = repo.create(name = "cube", meshTempPath = stl())
        val text = assertNotNull(Files.readText("$root/projects/${a.id}/project.json"))
        assertFalse(text.contains(root))
        assertEquals("objects/${a.objects.single().id}.stl", a.objects.single().meshFile)
    }

    // A rewritten thumbnail (same path) must show in the Projects list, so its version goes up.
    @Test
    fun rewritingTheThumbnailBumpsItsVersion() {
        val project = repo.create(name = "cube", meshTempPath = stl())
        assertEquals(0, repo.list().single { it.id == project.id }.thumbnailVersion)
        repo.saveThumbnail(id = project.id, png = byteArrayOf(1, 2, 3))
        val first = repo.list().single { it.id == project.id }
        repo.saveThumbnail(id = project.id, png = byteArrayOf(4, 5, 6))
        val second = repo.list().single { it.id == project.id }
        assertEquals(first.thumbnailPath, second.thumbnailPath)
        assertTrue(second.thumbnailVersion > first.thumbnailVersion)
    }

    // multi-plate AC22: v2 -> v3
    @Test
    fun `AC22 a v2 project migrates into one plate Plate 1`() {
        val created = repo.create(name = "old", meshTempPath = stl())
        val v2 = """{"formatVersion":2,"id":"${created.id}","name":"old","createdAt":1,"modifiedAt":2,"printerId":"p","printProfileId":"q","filamentIds":["f"],
            "objects":[{"id":"o1","name":"cube","meshFile":"objects/o1.stl"}],"primeTower":{"x":10.0,"y":20.0},
            "layerItems":[{"id":"l1","printZ":1.0,"type":"Pause"}]}"""
        Files.writeText("$root/projects/${created.id}/project.json", v2)
        val loaded = assertNotNull(repo.load(created.id))
        assertEquals(3, loaded.formatVersion)
        assertEquals(listOf("Plate 1"), loaded.plates.map { it.name })
        assertEquals(0, loaded.currentPlate)
        assertEquals(listOf("o1"), loaded.plates.single().objects.map { it.id })
        assertEquals(PrimeTowerPlacement(10.0, 20.0), loaded.plates.single().primeTower)
        assertEquals(listOf("l1"), loaded.plates.single().layerItems.map { it.id })
        assertTrue(loaded.clipboard.isEmpty())
        // Saved again it is v3 on disk.
        repo.save(loaded)
        assertTrue(Files.readText("$root/projects/${created.id}/project.json")!!.contains("\"plates\""))
    }

    @Test
    fun `AC22 plates current plate and clipboard round trip`() {
        val created = repo.create(name = "multi", meshTempPath = stl())
        val obj = created.objects.single()
        val saved = repo.save(
            created.copy(
                plates = created.plates + ProjectPlate(id = "p2", name = "Second", objects = listOf(obj.copy(id = "o2")), primeTower = PrimeTowerPlacement(1.0, 2.0)),
                currentPlate = 1,
                clipboard = listOf(obj.copy(id = "cut")),
            ),
        )
        val loaded = assertNotNull(repo.load(saved.id))
        assertEquals(listOf("Plate 1", "Second"), loaded.plates.map { it.name })
        assertEquals(1, loaded.currentPlate)
        assertEquals("o2", loaded.objects.single().id)
        assertEquals(listOf("cut"), loaded.clipboard.map { it.id })
        assertEquals(PrimeTowerPlacement(1.0, 2.0), loaded.primeTower)
    }

    // multi-plate AC25
    @Test
    fun `AC25 the summary counts the objects of all plates and not the clipboard`() {
        val created = repo.create(name = "multi", meshTempPath = stl())
        val obj = created.objects.single()
        repo.save(
            created.copy(
                plates = created.plates + ProjectPlate(id = "p2", name = "Second", objects = listOf(obj.copy(id = "o2"), obj.copy(id = "o3"))),
                clipboard = listOf(obj.copy(id = "cut")),
            ),
        )
        assertEquals(3, repo.list().single().objectCount)
    }

    @Test
    fun `AC7 replacing the objects keeps meshes that other plates or the clipboard still use`() {
        val created = repo.create(name = "multi", meshTempPath = stl())
        val obj = created.objects.single()
        repo.save(created.copy(plates = created.plates + ProjectPlate(id = "p2", name = "Second", objects = listOf(obj.copy(id = "o2")))))
        repo.replaceObjects(id = created.id, objects = listOf(NewObject(name = "new", meshTempPath = stl("new.stl"))))
        assertTrue(Files.exists(repo.meshPath(created.id, obj)), "plate 2 still uses it")
    }

    @Test
    fun `addObjects puts the models on the named plate`() {
        val created = repo.create(name = "multi", meshTempPath = stl())
        val withSecond = repo.save(created.copy(plates = created.plates + ProjectPlate(id = "p2", name = "Second")))
        val added = repo.addObjects(id = created.id, objects = listOf(NewObject(name = "x", meshTempPath = stl("x.stl"))), plateId = "p2")
        assertEquals(1, added.plates.first { it.id == "p2" }.objects.size)
        assertEquals(1, added.plates.first { it.id != "p2" }.objects.size)
        assertEquals(withSecond.plates.size, added.plates.size)
    }
}
