package de.crysxd.pocketknife.feature.paint

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.NativeResult
import de.crysxd.pocketknife.engine.PlateJson
import de.crysxd.pocketknife.feature.arrange.CloneGroups
import de.crysxd.pocketknife.feature.arrange.PlateBuilder
import de.crysxd.pocketknife.feature.project.ExportObject
import de.crysxd.pocketknife.feature.project.ExportPart
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ImportedPaint
import de.crysxd.pocketknife.feature.project.NativeThreeMf
import de.crysxd.pocketknife.feature.project.NewObject
import de.crysxd.pocketknife.feature.project.NewPart
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import de.crysxd.pocketknife.feature.project.ThreeMfSidecar
import de.crysxd.pocketknife.feature.project.Transform
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PKP3 files, project model, storage, plate, export, import parsing (the engine side is PaintEngineTest on Android). */
class ColorPaintStorageTest {
    private val root = TestFiles.newDir()
    private var now = 1_000L
    private val repo = FileProjectRepository(dir = "$root/projects", clock = { now++ })
    private val storage = PaintStorage(repo)
    private val fake = FakePaintBridge()
    private val bed = Bed(width = 256.0, depth = 256.0, height = 256.0)

    private fun stl(name: String): String = "$root/$name".also { TestFiles.write(it, TestFiles.boxStl(x = 1f, y = 1f, z = 1f)) }

    private fun project(): ProjectFile = repo.create(name = "p", objects = listOf(NewObject(name = "box", meshTempPath = stl("box.stl"))))

    /** A PKP3 file of a 12 triangle mesh: triangle i has slot `slots[i % size]`, [count] triangles painted. */
    private fun color(vararg slots: Int, count: Int = 4): ByteArray = fake.pkp3((0 until count).associateWith { slots[it % slots.size] })

    @Test
    fun `AC19 the header of a PKP3 file has the triangle count and the used slots mask`() {
        val head = assertNotNull(PaintFile.header(color(2, 5)))
        assertTrue(head.color)
        assertEquals(12, head.triangles)
        assertEquals((1 shl 2) or (1 shl 5), head.usedMask)
        assertEquals(listOf(1, 4), head.slots, "0-based slots")
        assertTrue(head.has(2))
        assertFalse(head.has(3))
        // Slot 24 is bit 24: the mask is 25 bits wide.
        val top = assertNotNull(PaintFile.header(color(24)))
        assertEquals(1 shl 24, top.usedMask)
        assertEquals(listOf(23), top.slots)
    }

    @Test
    fun `AC19 PKP2 keeps its 8 bit mask and is not a colour file`() {
        val head = assertNotNull(PaintFile.header(fake.pkp2(mapOf(0 to 1, 1 to 2))))
        assertFalse(head.color)
        assertEquals(0b111, head.usedMask)
        assertNull(PaintFile.header(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 'P'.code.toByte(), '3'.code.toByte(), 1, 0, 0, 0)), "a truncated PKP3 is not a header")
    }

    @Test
    fun `AC19 colour paint is stored as objects id color hash pkp - content addressed and immutable`() {
        val p = project()
        val owner = p.objects[0].id
        val bytes = color(2)
        val rel = assertNotNull(storage.write(projectId = p.id, owner = owner, mode = PaintMode.Color, bytes = bytes))
        assertTrue(rel.startsWith("objects/$owner.color."), rel)
        assertTrue(rel.endsWith(".pkp"))
        assertContentEquals(bytes, Files.readBytes(repo.filePath(p.id, rel)))
        assertEquals(rel, storage.write(projectId = p.id, owner = owner, mode = PaintMode.Color, bytes = bytes), "same bytes: same file")
        val other = assertNotNull(storage.write(projectId = p.id, owner = owner, mode = PaintMode.Color, bytes = color(3)))
        assertTrue(other != rel)
        assertEquals(PaintHeader(triangles = 12, usedMask = 1 shl 2, color = true), storage.header(p.id, rel))
        assertNull(storage.write(projectId = p.id, owner = owner, mode = PaintMode.Color, bytes = ByteArray(0)))
        // A part's owner is "<object>-<part>".
        assertTrue(storage.write(projectId = p.id, owner = "$owner-p1", mode = PaintMode.Color, bytes = bytes)!!.startsWith("objects/$owner-p1.color."))
    }

    @Test
    fun `AC19 project json keeps colorPaint relative and old projects load without it`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val old = """{"id":"o","name":"n","meshFile":"objects/o.stl","supportPaint":"objects/o.support.a.pkp","parts":[{"id":"p1","name":"a","meshFile":"objects/o-p1.stl"}]}"""
        val loaded = json.decodeFromString(ProjectObject.serializer(), old)
        assertNull(loaded.colorPaint)
        assertNull(loaded.parts[0].colorPaint)
        assertFalse(loaded.hasColorPaint)
        val painted = loaded.copy(colorPaint = "objects/o.color.b.pkp", parts = listOf(loaded.parts[0].copy(colorPaint = "objects/o-p1.color.c.pkp")))
        val text = json.encodeToString(ProjectObject.serializer(), painted)
        assertFalse("\"/" in text, "relative only: $text")
        assertEquals(painted, json.decodeFromString(ProjectObject.serializer(), text))
        assertTrue(painted.hasPaint && painted.hasColorPaint)
        assertEquals(listOf("objects/o.support.a.pkp", "objects/o.color.b.pkp", "objects/o-p1.color.c.pkp"), painted.paintFiles)
        assertTrue(ProjectObject(id = "x", name = "x", meshFile = "objects/x.stl", colorPaint = "objects/x.color.1.pkp").hasPaint, "colour paint alone counts as paint (Paint tile dot)")
    }

    @Test
    fun `AC20 the plate carries color_paint absolute - per part for multi-part objects`() {
        val one = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", colorPaint = "objects/a.color.1.pkp", supportPaint = "objects/a.support.1.pkp")
        val multi = ProjectObject(
            id = "b", name = "B", meshFile = "objects/b.stl",
            parts = listOf(
                ProjectPart(id = "p1", name = "Body", meshFile = "objects/b-p1.stl", colorPaint = "objects/b-p1.color.3.pkp"),
                ProjectPart(id = "p2", name = "Eyes", meshFile = "objects/b-p2.stl", filamentSlot = 1),
            ),
        )
        val plate = PlateBuilder.plate(objects = listOf(one, multi), meshPath = { "/proj/${it.meshFile}" }, bed = bed, slots = 2, partPath = { "/proj/${it.meshFile}" }, paintPath = { "/proj/$it" })
        assertEquals("/proj/objects/a.color.1.pkp", plate.objects[0].colorPaint)
        val parts = assertNotNull(plate.objects[1].parts)
        assertEquals("/proj/objects/b-p1.color.3.pkp", parts[0].colorPaint)
        assertNull(parts[1].colorPaint)
        assertNull(plate.objects[1].colorPaint)
        val json = PlateJson.encode(plate).replace(" ", "")
        assertTrue("\"color_paint\":\"/proj/objects/a.color.1.pkp\"" in json, json)
        assertTrue("\"color_paint\":\"/proj/objects/b-p1.color.3.pkp\"" in json, json)
        assertFalse("color_paint" in PlateJson.encode(PlateBuilder.plate(objects = listOf(ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl")), meshPath = { "/p/${it.meshFile}" }, bed = bed)))
    }

    @Test
    fun `AC12 slicing in one color leaves the colour paint out and keeps support and seam paint`() {
        val o = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", colorPaint = "objects/a.color.1.pkp", supportPaint = "objects/a.support.1.pkp")
        val plate = PlateBuilder.plate(objects = listOf(o), meshPath = { "/proj/${it.meshFile}" }, bed = bed, slots = 1, paintPath = { "/proj/$it" }, colorPaint = false)
        assertNull(plate.objects[0].colorPaint)
        assertEquals("/proj/objects/a.support.1.pkp", plate.objects[0].supportPaint)
    }

    @Test
    fun `AC21 the 3MF export plate carries color_paint`() {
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
                ExportObject(name = "A", meshPath = "/p/a.stl", transform = Transform(), colorPaint = "/p/a.color.pkp"),
                ExportObject(name = "B", meshPath = "/p/b.stl", transform = Transform(), parts = listOf(ExportPart(name = "Body", meshPath = "/p/b-p1.stl", filament = 2, colorPaint = "/p/b-p1.color.pkp"))),
            ),
            configPath = "/c.json",
            outPath = "${TestFiles.newDir()}/out.3mf",
        )
        val text = assertNotNull(bridge.plateText).replace(" ", "")
        assertTrue("\"color_paint\":\"/p/a.color.pkp\"" in text, text)
        assertTrue("\"mesh\":\"/p/b-p1.stl\"" in text && "\"color_paint\":\"/p/b-p1.color.pkp\"" in text, text)
    }

    @Test
    fun `AC23 linked copies share colour paint - an unlinked copy carries it - a project duplicate keeps the files`() {
        val a = ProjectObject(id = "a", name = "A", meshFile = "objects/a.stl", cloneGroup = "g", colorPaint = "objects/a.color.1.pkp")
        val b = ProjectObject(id = "b", name = "A", meshFile = "objects/a.stl", cloneGroup = "g")
        assertEquals(a.colorPaint, CloneGroups.syncShared(listOf(a, b), a)[1].colorPaint)
        assertEquals(a.colorPaint, CloneGroups.clones(source = a, group = "g", count = 1, newId = { "c" }).single().colorPaint)
        assertEquals(a.colorPaint, a.copy(id = "u", cloneGroup = null).colorPaint)
        val p = project()
        val rel = storage.write(p.id, p.objects[0].id, PaintMode.Color, color(2))!!
        repo.save(p.withObjects(listOf(p.objects[0].copy(colorPaint = rel))))
        val copy = repo.duplicate(p.id)!!
        assertEquals(rel, copy.objects.single().colorPaint)
        assertTrue(Files.exists(repo.filePath(copy.id, rel)))
    }

    @Test
    fun `AC23 colour paint that is missing - not PKP3 or a PKP3 where PKP2 belongs is dropped silently`() {
        val p = project()
        val owner = p.objects[0].id
        val good = storage.write(p.id, owner, PaintMode.Color, color(2))!!
        val pkp2 = storage.write(p.id, owner, PaintMode.Supports, fake.pkp2(mapOf(0 to 1)))!!
        val o = p.objects[0].copy(colorPaint = pkp2, supportPaint = good, seamPaint = null)
        val checked = storage.dropUnreadable(p.withObjects(listOf(o))).objects.single()
        assertNull(checked.colorPaint, "a PKP2 file is not colour paint")
        assertNull(checked.supportPaint, "a PKP3 file is not support paint")
        val ok = storage.dropUnreadable(p.withObjects(listOf(p.objects[0].copy(colorPaint = good)))).objects.single()
        assertEquals(good, ok.colorPaint)
        val missing = storage.dropUnreadable(p.withObjects(listOf(p.objects[0].copy(colorPaint = "objects/x.color.0.pkp")))).objects.single()
        assertNull(missing.colorPaint)
    }

    @Test
    fun `AC22 remapColor writes new immutable files through the engine and an emptied file becomes null`() {
        val p = project()
        val owner = p.objects[0].id
        val a = storage.write(p.id, owner, PaintMode.Color, color(2, 3))!!
        val b = storage.write("${p.id}", "$owner-p1", PaintMode.Color, color(3))!!
        val map = List(25) { if (it == 3) 2 else it }
        val out = storage.remapColor(projectId = p.id, bridge = fake, map = map, refs = listOf(a, b))
        assertNotNull(out[0])
        assertTrue(out[0] != a, "a new file, the old one stays")
        assertTrue(Files.exists(repo.filePath(p.id, a)))
        assertEquals(1 shl 2, storage.header(p.id, out[0]!!)!!.usedMask, "slots 2 and 3 became 2")
        assertTrue(out[0]!!.startsWith("objects/$owner.color."))
        assertTrue(out[1]!!.startsWith("objects/$owner-p1.color."))
        val erased = storage.remapColor(projectId = p.id, bridge = fake, map = List(25) { 0 }, refs = listOf(a))
        assertNull(erased[0], "nothing painted afterwards")
        assertEquals(emptyList(), storage.remapColor(projectId = p.id, bridge = fake, map = map, refs = emptyList()))
        assertEquals(map, fake.remapMaps.first())
        assertEquals(listOf(Files.exists("$root/none")), listOf(false))
    }

    @Test
    fun `AC24 the engine's sidecar names colour support and seam paint per part and the filaments they use`() {
        val text = """{"source":"bambu","application":"","origin":"","painted":true,"skipped_volumes":0,"filaments":[],
            "paintFilaments":[1,3],"paintClamped":true,"paintDropped":2,
            "objects":[{"name":"Dragon","stl":"/o/object-1.stl","parts":[
              {"name":"Body","stl":"/o/object-1-part-1.stl","extruder":1,"colorPaint":"object-1-part-1.color.pkp","paintFilaments":[1,3],"supportPaint":"object-1-part-1.support.pkp"},
              {"name":"Eyes","stl":"/o/object-1-part-2.stl","extruder":3,"seamPaint":"object-1-part-2.seam.pkp"}]},
             {"name":"Cube","stl":"/o/object-2.stl","colorPaint":"object-2-part-1.color.pkp","paintFilaments":[2],"parts":[{"name":"Cube","stl":"/o/object-2-part-1.stl","extruder":1,"colorPaint":"object-2-part-1.color.pkp","paintFilaments":[2]}]}]}"""
        val sidecar = assertNotNull(ThreeMfSidecar.parse(text = text, outDir = "/o"))
        assertEquals(listOf(1, 3), sidecar.info.paintFilaments)
        assertTrue(sidecar.info.paintClamped)
        assertEquals(2, sidecar.info.paintDropped)
        val body = sidecar.partsByMesh.getValue("/o/object-1.stl")[0]
        assertEquals("/o/object-1-part-1.color.pkp", body.paint.color)
        assertEquals("/o/object-1-part-1.support.pkp", body.paint.support)
        assertEquals(listOf(1, 3), body.paint.colorFilaments)
        assertEquals("/o/object-1-part-2.seam.pkp", sidecar.partsByMesh.getValue("/o/object-1.stl")[1].paint.seam)
        assertNull(sidecar.paintByMesh["/o/object-1.stl"], "an object of several parts has paint on its parts only")
        assertEquals(ImportedPaint(color = "/o/object-2-part-1.color.pkp", colorFilaments = listOf(2)), sidecar.paintByMesh.getValue("/o/object-2.stl"))
        assertNull(ThreeMfSidecar.parse(text = """{"source":"other","objects":[{"stl":"x","parts":[]}]}""", outDir = "/o")!!.paintByMesh["x"])
    }

    @Test
    fun `AC24 a 3MF import moves the paint files into the project per object and part`() {
        val colorFile = "$root/in.color.pkp".also { Files.writeBytes(it, color(2)) }
        val partFile = "$root/in-p.color.pkp".also { Files.writeBytes(it, color(3)) }
        val supportFile = "$root/in.support.pkp".also { Files.writeBytes(it, fake.pkp2(mapOf(0 to 1))) }
        val project = repo.create(
            name = "imp",
            objects = listOf(
                NewObject(name = "One", meshTempPath = stl("one.stl"), paint = ImportedPaint(color = colorFile, support = supportFile)),
                NewObject(name = "Two", meshTempPath = stl("two.stl"), parts = listOf(NewPart(name = "A", meshTempPath = stl("a.stl"), paint = ImportedPaint(color = partFile)), NewPart(name = "B", meshTempPath = stl("b.stl")))),
            ),
        )
        val one = project.objects[0]
        assertTrue(one.colorPaint!!.startsWith("objects/${one.id}.color."), one.colorPaint)
        assertTrue(one.supportPaint!!.startsWith("objects/${one.id}.support."))
        assertTrue(Files.exists(repo.filePath(project.id, one.colorPaint!!)))
        assertFalse(Files.exists(colorFile), "moved, not copied")
        val two = project.objects[1]
        assertNull(two.colorPaint)
        assertTrue(two.parts[0].colorPaint!!.startsWith("objects/${two.id}-p1.color."))
        assertNull(two.parts[1].colorPaint)
        assertEquals(PaintHeader(triangles = 12, usedMask = 1 shl 3, color = true), storage.header(project.id, two.parts[0].colorPaint!!))
        assertEquals(project.objects, repo.load(project.id)!!.objects)
    }

    @Test
    fun `AC2 the paint mode preference is stored as its name and starts at Supports`() {
        val dir = TestFiles.newDir()
        val prefs = FilePreferences(dir)
        assertEquals("Supports", prefs.paintMode)
        prefs.paintMode = "Color"
        assertEquals("Color", FilePreferences(dir).paintMode)
        prefs.paintMode = "Supports"
        assertEquals("Supports", FilePreferences(dir).paintMode)
    }
}
