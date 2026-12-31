package de.crysxd.pocketknife.feature.paint

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.NativeResult
import de.crysxd.pocketknife.engine.PlateJson
import de.crysxd.pocketknife.feature.arrange.CloneGroups
import de.crysxd.pocketknife.feature.arrange.PlateBuilder
import de.crysxd.pocketknife.feature.arrange.UndoStack
import de.crysxd.pocketknife.feature.project.ExportObject
import de.crysxd.pocketknife.feature.project.ExportPart
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.NativeThreeMf
import de.crysxd.pocketknife.feature.project.NewObject
import de.crysxd.pocketknife.feature.project.NewPart
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import de.crysxd.pocketknife.feature.project.Transform
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** painting spec AC21 to AC25 (project model + storage); the engine side is checked by PaintEngineTest (Android) and pk_paint_bench. */
class PaintStorageTest {
    private val root = TestFiles.newDir()
    private var now = 1_000L
    private val repo = FileProjectRepository(dir = "$root/projects", clock = { now++ })
    private val storage = PaintStorage(repo)
    private val bed = Bed(width = 256.0, depth = 256.0, height = 256.0)

    private fun stl(name: String): String = "$root/$name".also { TestFiles.write(it, TestFiles.boxStl(x = 1f, y = 1f, z = 1f)) }

    /** A project with one box object (12 triangles). */
    private fun project(): ProjectFile = repo.create(name = "p", objects = listOf(NewObject(name = "box", meshTempPath = stl("box.stl"))))

    private val fake = FakePaintBridge()

    /** A PKP2 file of a 12 triangle mesh with [painted] enforcer triangles (the fake engine's payload; the header is the real one). */
    private fun paint(count: Int = 12, painted: Int = 3, state: Int = 1): ByteArray = fake.pkp2((0 until painted).associateWith { state }, triangles = count)

    @Test
    fun `AC21 a paint file is written as given and content addressed`() {
        val p = project()
        val bytes = paint()
        val a = assertNotNull(storage.write(projectId = p.id, owner = p.objects[0].id, mode = PaintMode.Supports, bytes = bytes))
        assertTrue(a.startsWith("objects/${p.objects[0].id}.support."), a)
        assertTrue(a.endsWith(".pkp"), a)
        val path = repo.filePath(p.id, a)
        assertContentEquals(bytes, Files.readBytes(path))
        assertEquals(PaintHeader(triangles = 12, usedMask = 0b011), storage.header(p.id, a))
        // Same content: same file, never rewritten (a second write leaves the bytes alone).
        assertEquals(a, storage.write(projectId = p.id, owner = p.objects[0].id, mode = PaintMode.Supports, bytes = bytes))
        assertContentEquals(bytes, Files.readBytes(path))
        // Other content: another file, the first one stays (the editor's Undo points back at it).
        val b = assertNotNull(storage.write(projectId = p.id, owner = p.objects[0].id, mode = PaintMode.Supports, bytes = paint(painted = 4)))
        assertNotEquals(a, b)
        assertTrue(Files.exists(path))
    }

    @Test
    fun `AC21 a mode without paint stores nothing`() {
        val p = project()
        assertNull(storage.write(projectId = p.id, owner = p.objects[0].id, mode = PaintMode.Seam, bytes = ByteArray(0)))
        assertEquals(1, Files.list(repo.meshesDir(p.id)).filter { it.endsWith(".stl") }.size)
        assertFalse(Files.list(repo.meshesDir(p.id)).any { it.endsWith(".pkp") })
    }

    @Test
    fun `AC21 the header of a PKP2 file is read and PKP1 is not a paint file`() {
        val header = PaintFile.header(paint(count = 300, painted = 2, state = 2))
        assertEquals(PaintHeader(triangles = 300, usedMask = 0b101), header)
        assertTrue(header!!.has(2))
        assertFalse(header.has(1))
        assertNull(PaintFile.header(byteArrayOf(80, 75, 80, 49, 3, 0, 0, 0, 0, 1, 2)), "PKP1 of development builds")
        assertNull(PaintFile.header(byteArrayOf(80, 75, 80, 50, 3, 0)), "truncated")
    }

    @Test
    fun `AC21 project json stores relative paths and old projects load unpainted`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val old = """{"id":"o","name":"n","meshFile":"objects/o.stl","parts":[{"id":"p1","name":"a","meshFile":"objects/o-p1.stl"}]}"""
        val loaded = json.decodeFromString(ProjectObject.serializer(), old)
        assertFalse(loaded.hasPaint)
        assertNull(loaded.supportPaint)
        assertNull(loaded.parts[0].seamPaint)

        val painted = loaded.copy(supportPaint = "objects/o.support.abc.pkp", parts = listOf(loaded.parts[0].copy(seamPaint = "objects/o-p1.seam.d.pkp")))
        val text = json.encodeToString(ProjectObject.serializer(), painted)
        assertFalse("/Users" in text || "\"/" in text, "relative only: $text")
        assertEquals(painted, json.decodeFromString(ProjectObject.serializer(), text))
        assertTrue(painted.hasPaint)
        assertEquals(listOf("objects/o.support.abc.pkp", "objects/o-p1.seam.d.pkp"), painted.paintFiles)
    }

    @Test
    fun `AC21 a saved project keeps its paint`() {
        val p = project()
        val rel = storage.write(p.id, p.objects[0].id, PaintMode.Supports, paint())!!
        repo.save(p.withObjects(listOf(p.objects[0].copy(supportPaint = rel))))
        val loaded = repo.load(p.id)!!.objects.single()
        assertEquals(rel, loaded.supportPaint)
    }

    @Test
    fun `AC22 linked copies share paint`() {
        val a = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", cloneGroup = "g", supportPaint = "objects/a.support.1.pkp", seamPaint = "objects/a.seam.2.pkp")
        val b = ProjectObject(id = "b", name = "A", meshFile = "objects/a.stl", cloneGroup = "g")
        val synced = CloneGroups.syncShared(listOf(a, b), a)
        assertEquals(a.supportPaint, synced[1].supportPaint)
        assertEquals(a.seamPaint, synced[1].seamPaint)
        // A new clone (source.copy) carries the paint as well.
        assertEquals(a.supportPaint, CloneGroups.clones(source = a, group = "g", count = 1, newId = { "c" }).single().supportPaint)
    }

    @Test
    fun `AC22 an unlinked copy gets the paint as it is and a later change does not touch the original`() {
        val a = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", supportPaint = "objects/a.support.1.pkp")
        val copy = a.copy(id = "b", cloneGroup = null)
        assertEquals(a.supportPaint, copy.supportPaint)
        // Painting the copy later writes a new immutable file; the original still points at the old one.
        val repainted = copy.copy(supportPaint = "objects/b.support.2.pkp")
        assertEquals("objects/a.support.1.pkp", a.supportPaint)
        assertNotEquals(a.supportPaint, repainted.supportPaint)
    }

    @Test
    fun `AC22 duplicating a project keeps paint`() {
        val p = project()
        val rel = storage.write(p.id, p.objects[0].id, PaintMode.Supports, paint())!!
        repo.save(p.withObjects(listOf(p.objects[0].copy(supportPaint = rel))))
        val copy = repo.duplicate(p.id)!!
        val o = copy.objects.single()
        assertEquals(rel, o.supportPaint)
        assertTrue(Files.exists(repo.filePath(copy.id, rel)))
        assertEquals(PaintHeader(triangles = 12, usedMask = 0b011), storage.header(copy.id, rel))
    }

    @Test
    fun `AC23 the plate carries absolute paint paths and sends painted parts even with one slot`() {
        val one = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", supportPaint = "objects/a.support.1.pkp", seamPaint = "objects/a.seam.2.pkp")
        val multi = ProjectObject(
            id = "b", name = "B", meshFile = "objects/b.stl",
            parts = listOf(
                ProjectPart(id = "p1", name = "Body", meshFile = "objects/b-p1.stl", supportPaint = "objects/b-p1.support.3.pkp"),
                ProjectPart(id = "p2", name = "Eyes", meshFile = "objects/b-p2.stl"),
            ),
        )
        val plain = ProjectObject(id = "c", name = "C", meshFile = "objects/c.stl", parts = listOf(ProjectPart(id = "p1", name = "X", meshFile = "objects/c-p1.stl")))
        val plate = PlateBuilder.plate(
            objects = listOf(one, multi, plain),
            meshPath = { "/proj/${it.meshFile}" },
            bed = bed,
            slots = 1,
            partPath = { "/proj/${it.meshFile}" },
            paintPath = { "/proj/$it" },
        )
        assertEquals("/proj/objects/a.support.1.pkp", plate.objects[0].supportPaint)
        assertEquals("/proj/objects/a.seam.2.pkp", plate.objects[0].seamPaint)
        assertNull(plate.objects[0].parts)
        val parts = assertNotNull(plate.objects[1].parts)
        assertEquals("/proj/objects/b-p1.support.3.pkp", parts[0].supportPaint)
        assertNull(parts[1].supportPaint)
        assertEquals(listOf(1, 1), parts.map { it.filament })
        assertNull(plate.objects[1].supportPaint)
        assertNull(plate.objects[2].parts, "unpainted multi-part objects stay merged with one slot")
        val json = PlateJson.encode(plate)
        assertTrue("\"support_paint\":\"/proj/objects/a.support.1.pkp\"" in json.replace(" ", ""), json)
        assertTrue("\"seam_paint\"" in json)
    }

    @Test
    fun `AC23 an unpainted plate has no paint keys`() {
        val plate = PlateBuilder.plate(objects = listOf(ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl")), meshPath = { "/p/${it.meshFile}" }, bed = bed)
        val json = PlateJson.encode(plate)
        assertFalse("paint" in json, json)
    }

    @Test
    fun `AC24 the 3MF export plate carries paint like the slice plate`() {
        class Bridge : NativeBridge {
            override val version = "fake"
            var plateText: String? = null
            override fun slice(workDir: String, modelPath: String?, configPath: String?, overrides: String?, outputPath: String, onProgress: (Int, String) -> Unit) =
                NativeResult(code = 0, error = null, printTimeSeconds = 0.0, filamentGrams = 0.0, filamentMillimetres = 0.0)
            override fun cancel() = Unit
            override fun export3mfPlate(workDir: String, platePath: String, configPath: String?, overrides: String?, outPath: String): String? {
                plateText = Files.readText(platePath)
                return null
            }
        }
        val bridge = Bridge()
        NativeThreeMf(bridge = bridge, workDir = TestFiles.newDir()).export(
            objects = listOf(
                ExportObject(name = "A", meshPath = "/p/a.stl", transform = Transform(), supportPaint = "/p/a.support.pkp", seamPaint = "/p/a.seam.pkp"),
                ExportObject(
                    name = "B", meshPath = "/p/b.stl", transform = Transform(),
                    parts = listOf(ExportPart(name = "Body", meshPath = "/p/b-p1.stl", filament = 1, supportPaint = "/p/b-p1.support.pkp")),
                ),
            ),
            configPath = "/c.json",
            outPath = "${TestFiles.newDir()}/out.3mf",
        )
        val text = assertNotNull(bridge.plateText).replace(" ", "")
        assertTrue("\"support_paint\":\"/p/a.support.pkp\"" in text, text)
        assertTrue("\"seam_paint\":\"/p/a.seam.pkp\"" in text, text)
        assertTrue("\"mesh\":\"/p/b-p1.stl\"" in text && "\"support_paint\":\"/p/b-p1.support.pkp\"" in text, text)
    }

    @Test
    fun `AC21 AC25 paint files that are missing or not PKP2 are dropped silently`() {
        val p = project()
        val good = storage.write(p.id, p.objects[0].id, PaintMode.Supports, paint())!!
        val old = "objects/${p.objects[0].id}.seam.0.pkp"
        Files.writeBytes(repo.filePath(p.id, old), byteArrayOf(80, 75, 80, 49, 3, 0, 0, 0, 0, 1, 2))
        val withPaint = p.withObjects(listOf(p.objects[0].copy(supportPaint = good, seamPaint = old)))
        val o = storage.dropUnreadable(withPaint).objects.single()
        assertEquals(good, o.supportPaint)
        assertNull(o.seamPaint)
        val ok = p.withObjects(listOf(p.objects[0].copy(supportPaint = good)))
        assertEquals(ok, storage.dropUnreadable(ok))
        val missing = p.withObjects(listOf(p.objects[0].copy(supportPaint = "objects/x.support.0.pkp")))
        assertNull(storage.dropUnreadable(missing).objects.single().supportPaint)
    }

    @Test
    fun `AC25 per part paint is checked file by file`() {
        val p = repo.create(
            name = "multi",
            objects = listOf(NewObject(name = "duo", meshTempPath = stl("m.stl"), parts = listOf(NewPart("a", stl("a.stl")), NewPart("b", stl("b.stl"))))),
        )
        val o = p.objects.single()
        val a = storage.write(p.id, "${o.id}-p1", PaintMode.Supports, paint())!!
        val painted = o.copy(parts = listOf(o.parts[0].copy(supportPaint = a), o.parts[1].copy(supportPaint = "objects/gone.pkp")))
        val checked = storage.dropUnreadable(p.withObjects(listOf(painted))).objects.single()
        assertEquals(a, checked.parts[0].supportPaint)
        assertNull(checked.parts[1].supportPaint)
    }

    @Test
    fun `AC25 the toast text names the object`() {
        assertEquals("Paint on box was removed because the model changed", Strings.Paint.removedBecauseModelChanged("box"))
        assertEquals("This model can't be painted because the model is not repairable", Strings.Paint.NOT_REPAIRABLE)
    }

    @Test
    fun `AC21 files that undo steps point at are still referenced`() {
        val painted = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", supportPaint = "objects/a.support.1.pkp")
        val undo = UndoStack()
        undo.push(before = listOf(painted), affectedId = "a", mergeKey = null, nowMs = 0)
        assertEquals(setOf("objects/a.support.1.pkp"), undo.referencedPaintFiles())
    }

    @Test
    fun `AC21 replacing the objects removes their paint files`() {
        val p = project()
        val rel = storage.write(p.id, p.objects[0].id, PaintMode.Supports, paint())!!
        repo.save(p.withObjects(listOf(p.objects[0].copy(supportPaint = rel))))
        repo.replaceObjects(id = p.id, objects = listOf(NewObject(name = "new", meshTempPath = stl("n.stl"))))
        assertFalse(Files.exists(repo.filePath(p.id, rel)))
    }

    @Test
    fun `AC14 AC31 paint settings persist and the brush is clamped`() {
        val dir = TestFiles.newDir()
        val prefs = FilePreferences(dir)
        assertEquals(4, prefs.paintBrushMm)
        assertFalse(prefs.penUsed)
        prefs.paintBrushMm = 9
        prefs.penUsed = true
        assertEquals(9, FilePreferences(dir).paintBrushMm)
        assertTrue(FilePreferences(dir).penUsed)
        prefs.paintBrushMm = 99
        assertEquals(20, prefs.paintBrushMm)
        prefs.paintBrushMm = 0
        assertEquals(1, prefs.paintBrushMm)
    }
}
