package de.crysxd.pocketknife.canvas

import de.crysxd.pocketknife.feature.arrange.MeshHull
import de.crysxd.pocketknife.feature.project.Transform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlateScriptTest {
    @Test
    fun sceneIsSerialized() {
        val js = PlateScript.setScene(
            state = CanvasState(
                bed = Bed(width = 350.0, depth = 350.0, height = 340.0),
                objects = listOf(
                    CanvasObject(
                        id = "a",
                        meshPath = "/a/model.stl",
                        transform = Transform(position = listOf(10.0, 20.0, 0.0), rotation = listOf(0.0, 0.0, 90.0)),
                        color = 0xFFFF9A4D,
                        selected = true,
                        error = false,
                    ),
                    CanvasObject(id = "b", meshPath = "/a/model.stl", transform = Transform(), color = 0xFFFF9A4D, error = true),
                ),
                gcodePath = null,
                visibleMoves = 12,
            ),
            fileUrl = { "pk://app/file$it" },
        )
        assertEquals(
            """pk.setScene({"bed":{"width":350.0,"depth":350.0,"height":340.0},"objects":[{"id":"a","mesh":"pk://app/file/a/model.stl","position":[10.0,20.0,0.0],"rotation":[0.0,0.0,90.0],"scale":[1.0,1.0,1.0],"color":"#ff9a4d","selected":true,"error":false},{"id":"b","mesh":"pk://app/file/a/model.stl","position":[0.0,0.0,0.0],"rotation":[0.0,0.0,0.0],"scale":[1.0,1.0,1.0],"color":"#ff9a4d","selected":false,"error":true}],"gcodeOpacity":1.0,"gcode":null,"visibleMoves":12,"focusFrom":null,"focusTo":null,"nozzle":false,"cameraView":null,"cameraRequestId":null,"insets":{"top":0.15,"bottom":0.2,"left":0.04,"right":0.04},"dragEnabled":false,"layOnFace":null,"resetViewRequestId":0,"selectionColor":"#3b82f6"})""",
            js,
        )
    }

    @Test
    fun `painting AC36 the fill angle reaches the canvas even at its default`() {
        val js = PlateScript.setScene(
            state = CanvasState(
                bed = Bed(width = 350.0, depth = 350.0, height = 340.0),
                objects = emptyList(),
                gcodePath = null,
                visibleMoves = 0,
                paint = CanvasPaint(
                    objectId = "a",
                    ready = true,
                    epoch = 1,
                    mode = de.crysxd.pocketknife.feature.paint.PaintMode.Color,
                    brush = de.crysxd.pocketknife.feature.paint.PaintBrush.entries.first(),
                    sizeMm = 4,
                    fill = true,
                    penMode = false,
                    fingerPaints = true,
                ),
            ),
            fileUrl = { "pk://app/file$it" },
        )
        assertTrue("\"fillAngleDeg\":2" in js, "2 deg must be sent (the canvas falls back to 30 deg otherwise)")
    }

    // gcode-thumbnails.md AC2
    @Test
    fun thumbnailsAreRequestedAndParsed() {
        assertEquals(
            "pk.thumbnails(3,[[48,48],[300,200]])",
            PlateScript.thumbnails(ThumbnailRequest(id = 3, sizes = listOf(ThumbnailSize(48, 48), ThumbnailSize(300, 200)))),
        )
        assertEquals(
            CanvasEvent.Thumbnails(id = 3, images = listOf(CanvasEvent.ThumbnailImage(width = 48, height = 48, dataUrl = "data:image/png;base64,AA=="))),
            PlateScript.parseEvent("""thumbnails|{"id":3,"images":[{"width":48,"height":48,"dataUrl":"data:image/png;base64,AA=="}]}"""),
        )
    }

    @Test
    fun eventsAreParsed() {
        assertEquals(CanvasEvent.Ready, PlateScript.parseEvent("ready|"))
        assertEquals(CanvasEvent.Tap, PlateScript.parseEvent("tap|"))
        assertEquals(
            CanvasEvent.ToolpathsLoaded(
                layerEnds = listOf(3, 7),
                features = listOf(CanvasEvent.Feature(name = "Outer wall", color = 0xFFFF7D38)),
            ),
            PlateScript.parseEvent("""gcode|{"layerEnds":[3,7],"roles":[{"name":"Outer wall","color":"#ff7d38"}]}"""),
        )
        assertEquals(
            CanvasEvent.ToolpathsLoaded(layerEnds = listOf(5), features = emptyList(), alwaysMoves = 2, fullFrameMs = 31.5),
            PlateScript.parseEvent("""gcode|{"layerEnds":[5],"roles":[],"alwaysMoves":2,"fullFrameMs":31.5}"""),
        )
        assertEquals(CanvasEvent.Error("boom"), PlateScript.parseEvent("""error|{"message":"boom"}"""))
    }

    @Test
    fun pickingStateIsSerialized() {
        val js = PlateScript.setScene(
            state = CanvasState(
                bed = Bed(width = 100.0, depth = 100.0, height = 100.0, excluded = listOf(ExcludedArea(x = 0.0, y = 0.0, w = 10.0, d = 10.0))),
                objects = listOf(
                    CanvasObject(
                        id = "a",
                        meshPath = "/a.stl",
                        transform = Transform(),
                        color = 0xFFFF9A4D,
                        selected = true,
                        footprint = listOf(0.0 to 0.0, 10.0 to 0.0, 10.0 to 20.0),
                        colorPainted = true,
                    ),
                ),
                gcodePath = null,
                visibleMoves = null,
                dragEnabled = true,
                highlightedExcluded = listOf(0),
                layOnFaceObjectId = "a",
                resetViewRequest = 3,
            ),
            fileUrl = { "pk://app/file$it" },
        )
        assertTrue(""""excluded":[{"x":0.0,"y":0.0,"w":10.0,"d":10.0}],"excludedHot":[0]""" in js, js)
        assertTrue(""""footprint":[[0.0,0.0],[10.0,0.0],[10.0,20.0]]""" in js, js)
        assertTrue(""""colorPainted":true""" in js, js)
        assertTrue(""""dragEnabled":true,"layOnFace":"a","resetViewRequestId":3""" in js, js)
    }

    @Test
    fun pickingEventsAreParsed() {
        assertEquals(CanvasEvent.ObjectTapped(id = "a"), PlateScript.parseEvent("""objectTap|{"id":"a"}"""))
        assertEquals(CanvasEvent.ObjectMoved(id = "a", x = 12.5, y = -3.0), PlateScript.parseEvent("""objectMoved|{"id":"a","x":12.5,"y":-3}"""))
        assertEquals(CanvasEvent.FacePicked(x = 0.0, y = -1.0, z = 0.0), PlateScript.parseEvent("""facePicked|{"x":0,"y":-1,"z":0}"""))
        assertEquals(CanvasEvent.FaceCleared, PlateScript.parseEvent("faceCleared|"))
        assertTrue(PlateScript.parseEvent("objectMoved|{") is CanvasEvent.Error)
    }

    @Test
    fun hullIsSentOncePerMesh() {
        val hull = MeshHull(vertices = doubleArrayOf(0.0, 0.0, 0.0, 10.0, 0.0, 0.0, 0.0, 5.5, 2.0), triangles = 12)
        val state = CanvasState(
            bed = Bed(width = 100.0, depth = 100.0, height = 100.0),
            gcodePath = null,
            visibleMoves = null,
            hulls = mapOf("/a/model.stl" to hull),
        )
        val sync = HullSync()
        val first = sync.pending(state = state, fileUrl = { "pk://app/file$it" })
        assertEquals(listOf("""pk.setHull("pk://app/file/a/model.stl",[0.0,0.0,0.0,10.0,0.0,0.0,0.0,5.5,2.0])"""), first)
        assertEquals(emptyList(), sync.pending(state = state, fileUrl = { "pk://app/file$it" }))
        sync.reset()
        assertEquals(1, sync.pending(state = state, fileUrl = { "pk://app/file$it" }).size)
    }

    @Test
    fun ghostCubeToggleIsSent() {
        fun js(on: Boolean) = PlateScript.setScene(
            state = CanvasState(bed = Bed(width = 220.0, depth = 220.0, height = 250.0), gcodePath = null, visibleMoves = null, ghostCube = on),
            fileUrl = { it },
        )
        assertTrue(js(on = true).contains("\"ghost\":true"))
        assertFalse(js(on = false).contains("\"ghost\""))
    }

    @Test
    fun teardownIsSafeBeforeThePageIsReady() {
        // destroy() can run before the page defined window.pk; the script must not throw then
        assertTrue(PlateScript.TEARDOWN.startsWith("window.pk && "))
        assertTrue(PlateScript.TEARDOWN.endsWith("pk.teardown()"))
    }

    // Selection-only updates
    private fun plate(selected: String?, color: Long = SelectionColor.BLUE, partsDimmed: Boolean = false) = CanvasState(
        bed = Bed(width = 200.0, depth = 200.0, height = 200.0),
        objects = listOf("a", "b").map { id ->
            CanvasObject(
                id = id,
                meshPath = "/m/$id.stl",
                transform = Transform(),
                color = 0xFFFF9A4D,
                selected = id == selected,
                footprint = if (id == selected) listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0) else null,
                parts = listOf(
                    CanvasPart(meshPath = "/m/$id-1.stl", color = 0xFFFF0000, outlined = id == selected, dimmed = partsDimmed && id != selected),
                    CanvasPart(meshPath = "/m/$id-2.stl", color = 0xFF00FF00),
                ),
            )
        },
        gcodePath = null,
        visibleMoves = null,
        selectionColor = color,
    )

    @Test
    fun selectionOnlyChangeIsRecognised() {
        val none = plate(selected = null)
        assertFalse(isSelectionOnlyChange(none, none)) // nothing changed: no message at all is not a selection change
        assertTrue(isSelectionOnlyChange(none, plate(selected = "a")))
        assertTrue(isSelectionOnlyChange(plate(selected = "a"), plate(selected = "b", color = SelectionColor.PURPLE, partsDimmed = true)))
        assertTrue(isSelectionOnlyChange(plate(selected = "b", partsDimmed = true), none))
    }

    @Test
    fun anyOtherChangeSendsTheWholeScene() {
        val before = plate(selected = "a")
        assertFalse(isSelectionOnlyChange(before, before.copy(visibleMoves = 5)))
        assertFalse(isSelectionOnlyChange(before, before.copy(focusRequest = FocusRequest(objectId = "a", id = 1))))
        assertFalse(isSelectionOnlyChange(before, before.copy(insets = ViewportInsets.Preview)))
        assertFalse(isSelectionOnlyChange(before, before.copy(objects = before.objects.map { it.copy(error = true) })))
        assertFalse(isSelectionOnlyChange(before, before.copy(objects = before.objects.map { it.copy(transform = Transform(position = listOf(1.0, 0.0, 0.0))) })))
        assertFalse(isSelectionOnlyChange(before, before.copy(objects = before.objects.reversed())))
        // a selection change that also carries a changed part colour is not selection only
        assertFalse(
            isSelectionOnlyChange(
                before,
                plate(selected = "b").let { n -> n.copy(objects = n.objects.map { o -> o.copy(parts = o.parts.map { p -> p.copy(color = 0xFF0000FF) }) }) },
            ),
        )
    }

    @Test
    fun selectionMessageCarriesOnlyTheSelection() {
        val js = PlateScript.setSelection(plate(selected = "a", color = SelectionColor.PURPLE, partsDimmed = true))
        assertEquals(
            """pk.setSelection({"selectionColor":"#8b5cf6","objects":[{"id":"a","selected":true,"footprint":[[0.0,0.0],[1.0,0.0],[1.0,1.0]],"parts":[{"outlined":true,"dimmed":false},{"outlined":false,"dimmed":false}]},{"id":"b","selected":false,"parts":[{"outlined":false,"dimmed":true},{"outlined":false,"dimmed":false}]}]})""",
            js,
        )
    }

    @Test
    fun `dark-mode AC13 only a dark appearance is sent to the canvas`() {
        fun js(dark: Boolean) = PlateScript.setScene(
            state = CanvasState(
                bed = Bed(width = 350.0, depth = 350.0, height = 340.0),
                objects = emptyList(),
                gcodePath = null,
                visibleMoves = 0,
                dark = dark,
            ),
            fileUrl = { it },
        )
        assertTrue("\"dark\":true" in js(true))
        assertTrue("\"dark\"" !in js(false), "light is the page's default")
    }
}
