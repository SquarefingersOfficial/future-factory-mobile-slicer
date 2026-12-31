package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.ArrangeItem
import de.crysxd.pocketknife.engine.ArrangeRequest
import de.crysxd.pocketknife.engine.ArrangeTower
import de.crysxd.pocketknife.engine.ArrangedItem
import de.crysxd.pocketknife.engine.NativeBridge
import de.crysxd.pocketknife.engine.Plate
import de.crysxd.pocketknife.engine.PlateArranger
import de.crysxd.pocketknife.engine.PlateInstance
import de.crysxd.pocketknife.engine.PlateJson
import de.crysxd.pocketknife.engine.PlateObject
import de.crysxd.pocketknife.feature.arrange.MeshHull
import de.crysxd.pocketknife.feature.arrange.PlateAxis
import de.crysxd.pocketknife.feature.arrange.PlateBuilder
import de.crysxd.pocketknife.feature.arrange.PlateArrangement
import de.crysxd.pocketknife.feature.arrange.PlateGeometry
import de.crysxd.pocketknife.feature.arrange.PlateOps
import de.crysxd.pocketknife.feature.project.GcodeThreeMfRequest
import de.crysxd.pocketknife.feature.project.NativeGcodeThreeMf
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceFailure
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.model.Polygons
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.print.ModelSettingsSession
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.time.TimeSource

/**
 * Real-engine check of the plate interface, shared by the Android instrumented test
 * (`RealEngineTest`) and the debug device check (`PK_DEBUG=engineCheck`):
 * plate slicing keeps positions (P2S + Voron), per-object overrides, config error for a non-per-object key, outside-bed, two instances,
 * the arrange scenarios and the plate 3MF round trip (positions / rotations / scales and two instances).
 *
 * @return one report line per scenario; throws [IllegalStateException] on the first violated expectation.
 */
suspend fun runPlateEngineScenarios(
    engine: SlicingEngine,
    arranger: PlateArranger,
    bridge: NativeBridge,
    workDir: String,
    library: Library,
    dir: String,
): List<String> {
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    val report = mutableListOf<String>()
    val mesh = "$dir/cube20.stl"
    Files.writeText(mesh, centredCubeStl(20.0))

    val samples = listOf(
        "P2S" to LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle"),
        "Voron" to LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 350 0.4 nozzle"),
    )
    for ((label, printer) in samples) {
        val sub = "$dir/$label"
        val preferences = FilePreferences(dir = "$sub/preferences")
        var now = 1L
        val clock = { now++ }
        val printers = PrinterRepository(filesDir = sub, library = library, preferences = preferences, clock = clock)
        val profiles = ProjectProfiles(
            printers = printers,
            filaments = FilamentRepository(filesDir = sub, library = library, preferences = preferences, clock = clock, printers = printers),
            prints = PrintProfileRepository(filesDir = sub, library = library, preferences = preferences, clock = clock, printers = printers),
            library = library,
            configDir = "$sub/engine",
        )
        printers.createFromLibrary(printer).getOrThrow()
        val resolved = profiles.resolve(profiles.newProjectProfiles().getOrThrow()).getOrThrow()
        val assembled = profiles.assemble(resolved).getOrThrow()

        fun cube(name: String, x: Double, y: Double, overrides: Map<String, String> = emptyMap()) =
            PlateObject(name, mesh, overrides, listOf(PlateInstance(position = listOf(x, y, 10.0))))

        suspend fun slice(name: String, plate: Plate): String {
            val out = "$sub/$name.gcode"
            val events = engine.slice(SliceRequest(configPath = assembled.path, overrides = assembled.overrides, outputPath = out, plate = plate)).toList()
            check(events.last() is SliceEvent.Completed) { "$label $name: no Completed event" }
            return Files.readText(out).orEmpty()
        }

        // 1. positions are kept
        val two = Plate(listOf(cube("CubeA", 60.0, 60.0), cube("CubeB", 180.0, 160.0)))
        val plain = PlateGcode.parse(slice("two", two))
        check(plain.size == 2) { "$label: expected 2 labelled objects in the G-code, got ${plain.keys}" }
        for ((name, x, y) in listOf(Triple("CubeA", 60.0, 60.0), Triple("CubeB", 180.0, 160.0))) {
            val extent = plain.entries.firstOrNull { it.key.startsWith("$name ") }?.value ?: error("$label: no object $name in ${plain.keys}")
            check(abs(extent.centreX - x) <= 0.5 && abs(extent.centreY - y) <= 0.5) {
                "$label $name: extrusion centre (${extent.centreX}, ${extent.centreY}), expected ($x, $y)"
            }
        }

        // 2. per-object wall_loops on B only
        val withOverride = PlateGcode.parse(slice("override", Plate(listOf(cube("CubeA", 60.0, 60.0), cube("CubeB", 180.0, 160.0, mapOf("wall_loops" to "5"))))))
        val aPlain = plain.entries.first { it.key.startsWith("CubeA ") }.value
        val bPlain = plain.entries.first { it.key.startsWith("CubeB ") }.value
        val aOver = withOverride.entries.first { it.key.startsWith("CubeA ") }.value
        val bOver = withOverride.entries.first { it.key.startsWith("CubeB ") }.value
        check(bOver.wallLength > aOver.wallLength * 1.3) { "$label: B wall length ${bOver.wallLength} vs A ${aOver.wallLength}" }
        check(bOver.wallLength > bPlain.wallLength * 1.3) { "$label: B with override ${bOver.wallLength} vs without ${bPlain.wallLength}" }
        check(abs(aOver.wallLength - aPlain.wallLength) < 1e-3) { "$label: A changed by the override on B: ${aPlain.wallLength} -> ${aOver.wallLength}" }

        // 3. a key that is not per-object
        val config = runCatching { slice("config", Plate(listOf(cube("CubeA", 60.0, 60.0, mapOf("printable_height" to "100"))))) }.exceptionOrNull()
        check(config is SliceFailure && config.kind == SliceFailure.Kind.Config && config.message!!.contains("printable_height")) { "$label: per-object config error: got $config" }

        // 4. outside the bed
        val outsidePath = "$sub/outside.gcode"
        val outside = runCatching {
            engine.slice(
                SliceRequest(
                    configPath = assembled.path, overrides = assembled.overrides, outputPath = outsidePath,
                    plate = Plate(listOf(cube("CubeA", 60.0, 60.0), cube("CubeB", 400.0, 400.0))),
                ),
            ).toList()
        }.exceptionOrNull()
        check(outside is SliceFailure && outside.kind == SliceFailure.Kind.OutsideBed && outside.outside == listOf(1 to 0)) { "$label: outside bed: got $outside" }
        check(!Files.exists(outsidePath)) { "$label: G-code written for an outside-bed plate" }

        // 4b. gcode-thumbnails.md AC1 / AC3: pictures from the thumbnail folder end up in the G-code (not for Bambu, as Orca); a missing size is skipped
        val thumbs = "$sub/thumbs"
        Files.mkdirs(thumbs)
        Files.writeBytes("$thumbs/48x48.png", solidPng(48, 48))
        Files.writeBytes("$thumbs/32x32.png", solidPng(32, 32))
        val thumbOverrides = assembled.overrides + mapOf("pk_thumbnail_dir" to thumbs, "thumbnails" to "48x48/PNG,32x32/QOI,300x300/PNG")
        val thumbOut = "$sub/thumbs.gcode"
        val thumbEvents = engine.slice(SliceRequest(configPath = assembled.path, overrides = thumbOverrides, outputPath = thumbOut, plate = Plate(listOf(cube("CubeA", 60.0, 60.0))))).toList()
        check(thumbEvents.last() is SliceEvent.Completed) { "$label thumbnails: no Completed event" }
        val thumbHead = Files.readText(thumbOut).orEmpty().take(200_000)
        val bambu = label == "P2S"
        check(thumbHead.contains("; thumbnail begin 48x48 ") == !bambu) { "$label: 48x48 PNG thumbnail ${if (bambu) "written for Bambu" else "missing"}" }
        check(thumbHead.contains("; thumbnail_QOI begin 32x32 ") == !bambu) { "$label: 32x32 QOI thumbnail ${if (bambu) "written for Bambu" else "missing"}" }
        check(!thumbHead.contains("begin 300x300")) { "$label: 300x300 written without a picture" }
        report += "$label thumbnails ok (bambu=$bambu)"

        // 5. one object, two instances
        val instances = Plate(
            listOf(PlateObject("Twin", mesh, emptyMap(), listOf(PlateInstance(listOf(70.0, 70.0, 10.0)), PlateInstance(listOf(150.0, 120.0, 10.0))))),
        )
        val twin = PlateGcode.parse(slice("instances", instances))
        check(twin.size == 2) { "$label: two instances should give two labelled objects, got ${twin.keys}" }
        val centres = twin.values.map { it.centreX.toInt() / 10 * 10 to it.centreY.toInt() / 10 * 10 }.sortedBy { it.first }
        check(twin.values.any { abs(it.centreX - 70) <= 0.5 && abs(it.centreY - 70) <= 0.5 } && twin.values.any { abs(it.centreX - 150) <= 0.5 && abs(it.centreY - 120) <= 0.5 }) {
            "$label: instance positions $centres"
        }

        // 5b. A starting Z (floating at 50, lowest point at 40) is dropped onto the bed: same height as the cube that starts on the bed
        // Highest Z at which the printer extrudes (z-hops and end lifts do not count).
        fun topZ(gcode: String): Double {
            var z = 0.0
            var top = 0.0
            for (raw in gcode.lineSequence()) {
                if (!raw.startsWith("G1 ") && !raw.startsWith("G0 ")) continue
                val words = raw.substringBefore(';').trim().split(' ').filter { it.isNotEmpty() }
                words.firstOrNull { it.startsWith("Z") }?.drop(1)?.toDoubleOrNull()?.let { z = it }
                val extrudes = words.any { it.startsWith("E") && (it.drop(1).toDoubleOrNull() ?: 0.0) > 0.0 }
                if (extrudes && words.any { it.startsWith("X") || it.startsWith("Y") }) top = maxOf(top, z)
            }
            return top
        }
        val onBed = topZ(slice("z-bed", Plate(listOf(PlateObject("ZBed", mesh, emptyMap(), listOf(PlateInstance(listOf(100.0, 100.0, 10.0))))))))
        val floating = topZ(slice("z-float", Plate(listOf(PlateObject("ZFloat", mesh, emptyMap(), listOf(PlateInstance(listOf(100.0, 100.0, 50.0))))))))
        check(abs(onBed - 20.0) < 0.3 && abs(floating - onBed) < 1e-6) { "$label: Z drop: cube on the bed tops out at $onBed, the one starting at Z 50 at $floating (expected 20)" }

        // 6. Project objects (STL as stored, not centred, placed / rotated / scaled by the plate logic) reach the engine where the logic says
        val bedGeometry = PrinterGeometry.bed(resolved.printer)
        val raw = "$dir/raw30.stl"
        Files.writeText(raw, boxStl(30.0, 20.0, 10.0))
        val hull = MeshHull.compute(raw)
        val flat = PlateOps.moveTo(hull, PlateOps.rotateBy(hull, PlateOps.initial(hull, bedGeometry), PlateAxis.Z, 30.0), 70.0, 90.0)
        val lying = PlateOps.moveTo(hull, PlateOps.scaleUniform(hull, PlateOps.rotateBy(hull, PlateOps.initial(hull, bedGeometry), PlateAxis.X, 90.0), 1.5), 160.0, 140.0)
        val projectObjects = listOf(
            ProjectObject(id = "p1", name = "RawA", meshFile = "raw.stl", transform = flat),
            ProjectObject(id = "p2", name = "RawB", meshFile = "raw.stl", transform = lying),
        )
        val fitCheck = PlateGeometry.fits(projectObjects, { hull }, bedGeometry)
        check(fitCheck.values.none { it.error }) { "$label: project objects should fit: $fitCheck" }
        val projectPlate = PlateGcode.parse(slice("project", PlateBuilder.plate(projectObjects, { raw }, bedGeometry)))
        check(projectPlate.size == 2) { "$label: expected 2 project objects in the G-code, got ${projectPlate.keys}" }
        for (o in projectObjects) {
            val (cx, cy) = PlateOps.centre(hull, o.transform)
            val extent = projectPlate.entries.firstOrNull { it.key.startsWith("${o.name} ") }?.value ?: error("$label: no object ${o.name} in ${projectPlate.keys}")
            check(abs(extent.centreX - (cx + bedGeometry.originX)) <= 1.0 && abs(extent.centreY - (cy + bedGeometry.originY)) <= 1.0) {
                "$label ${o.name}: extrusion centre (${extent.centreX}, ${extent.centreY}), plate logic says ($cx, $cy)"
            }
        }
        // 7. Overrides set in Model settings (the editor state path: session, editor, Done) reach only that object's G-code
        var stored: Map<String, String>? = null
        kotlinx.coroutines.coroutineScope {
            val session = ModelSettingsSession(
                objectName = "RawB",
                plate = resolved.print,
                overrides = emptyMap(),
                facts = ProfileFacts(source = ProfileSource.Custom, nozzleDiameter = resolved.printer["nozzle_diameter"]?.firstValue()?.toDoubleOrNull(), activePlate = null, extra = emptyMap()),
                apply = { stored = it; true },
            )
            val editor = SettingsEditor(scope = this, schema = session.schema, session = session)
            editor.onTextChanged(rowId = "wall_loops", text = "5")
            editor.onTextChanged(rowId = "sparse_infill_density", text = "40")
            editor.onSave()
            withTimeout(10.seconds) { editor.state.first { it.closed } }
        }
        val objectOverrides = stored ?: error("$label: Model settings stored nothing")
        check(objectOverrides.keys == setOf("wall_loops", "sparse_infill_density")) { "$label: Model settings overrides $objectOverrides" }
        val withSettings = PlateGcode.parse(
            slice("settings", PlateBuilder.plate(listOf(projectObjects[0], projectObjects[1].copy(overrides = objectOverrides)), { raw }, bedGeometry)),
        )
        val rawA = projectPlate.entries.first { it.key.startsWith("RawA ") }.value
        val rawB = projectPlate.entries.first { it.key.startsWith("RawB ") }.value
        val setA = withSettings.entries.first { it.key.startsWith("RawA ") }.value
        val setB = withSettings.entries.first { it.key.startsWith("RawB ") }.value
        check(setB.wallLength > rawB.wallLength * 1.3) { "$label: Model settings wall loops 5: B wall length ${setB.wallLength} vs ${rawB.wallLength}" }
        check(setB.infillLength > rawB.infillLength * 1.5) { "$label: Model settings infill 40%: B infill length ${setB.infillLength} vs ${rawB.infillLength}" }
        check(abs(setA.wallLength - rawA.wallLength) < 1e-3 && abs(setA.infillLength - rawA.infillLength) < 1e-3) {
            "$label: A changed by the override on B: wall ${rawA.wallLength} -> ${setA.wallLength}, infill ${rawA.infillLength} -> ${setA.infillLength}"
        }
        report += "$label model settings ok: overrides=$objectOverrides; B wall ${rawB.wallLength.r1()} -> ${setB.wallLength.r1()}, B infill ${rawB.infillLength.r1()} -> ${setB.infillLength.r1()}; " +
            "A wall ${rawA.wallLength.r1()} -> ${setA.wallLength.r1()}, A infill ${rawA.infillLength.r1()} -> ${setA.infillLength.r1()}"
        if (label == "P2S") {
            report += gcode3mfScenario(
                engine = engine,
                bridge = bridge,
                workDir = workDir,
                configPath = assembled.path,
                overrides = assembled.overrides,
                plate = two,
                dir = "$sub/gcode3mf",
            )
        }
        report += "$label project plate ok: ${projectObjects.map { PlateOps.centre(hull, it.transform) }}"

        // 8. Orca 2.5.3: "No sparse layers" (print by layer) gives the tower a keep-out zone for arrange; without it there is none
        suspend fun tower(noSparse: String) = engine.wipeTower(
            SliceRequest(
                configPath = assembled.path,
                overrides = assembled.overrides + mapOf("enable_prime_tower" to "1", "wipe_tower_no_sparse_layers" to noSparse),
                outputPath = "$sub/tower-$noSparse.gcode",
                plate = two,
            ),
        ) ?: error("$label: no tower estimate")
        val compactedTower = tower("1")
        val keepOut = compactedTower.compacted ?: error("$label: no compacted keep-out with No sparse layers")
        check(keepOut.zone.minOf { it.first } < compactedTower.outline.minOf { it.first } && keepOut.zone.maxOf { it.second } > compactedTower.outline.maxOf { it.second }) {
            "$label: keep-out zone ${keepOut.zone} does not enclose the outline ${compactedTower.outline}"
        }
        check(keepOut.bodyRadius > 0 && keepOut.rodHeight > 0) { "$label: compacted clearances $keepOut" }
        check(tower("0").compacted == null) { "$label: keep-out without No sparse layers" }
        report += "$label compacted tower ok: zone x ${keepOut.zone.minOf { it.first }.r1()}..${keepOut.zone.maxOf { it.first }.r1()}, body ${keepOut.bodyRadius}, rod ${keepOut.rodHeight} / ${keepOut.rodDistance}"

        report += "$label ok: centres A=(${aPlain.centreX.r1()}, ${aPlain.centreY.r1()}) B=(${bPlain.centreX.r1()}, ${bPlain.centreY.r1()}); " +
            "wall length A=${aOver.wallLength.r1()} B(5 loops)=${bOver.wallLength.r1()} B(default)=${bPlain.wallLength.r1()}; outside=${outside.outside}; instances=${twin.keys}"
    }

    report += arrangeScenarios(arranger)
    report += threeMfRoundTrip(bridge = bridge, workDir = workDir, mesh = mesh, dir = "$dir/3mf")
    return report
}

private fun Double.r1(): String = (kotlin.math.round(this * 10) / 10).toString()

private fun square(x: Double, y: Double, size: Double) = listOf(listOf(x, y), listOf(x + size, y), listOf(x + size, y + size), listOf(x, y + size))

private fun translated(hull: List<List<Double>>, item: ArrangedItem) = hull.map { listOf(it[0] + item.dx, it[1] + item.dy) }

/** Euclidean distance between two axis-aligned boxes (0 when they touch or overlap). */
private fun gap(a: List<List<Double>>, b: List<List<Double>>): Double {
    val gx = max(0.0, max(a.minOf { it[0] } - b.maxOf { it[0] }, b.minOf { it[0] } - a.maxOf { it[0] }))
    val gy = max(0.0, max(a.minOf { it[1] } - b.maxOf { it[1] }, b.minOf { it[1] } - a.maxOf { it[1] }))
    return hypot(gx, gy)
}

private suspend fun arrangeScenarios(arranger: PlateArranger): List<String> {
    val report = mutableListOf<String>()
    val bed = square(0.0, 0.0, 256.0)
    val spacing = 6.0
    fun movable(count: Int, size: Double = 20.0) = (0 until count).map { ArrangeItem("m$it", square(0.0, 0.0, size), fixed = false) }
    fun ArrangeRequest.placed(result: List<ArrangedItem>) = items.filter { !it.fixed }.map { it to result.first { r -> r.id == it.id } }

    // six movable squares: all placed, spaced, inside the bed
    val six = arranger.arrange(ArrangeRequest(bed = bed, spacing = spacing, items = movable(6)))
    check(six.size == 6 && six.all { it.placed }) { "arrange six: $six" }
    val hulls = movable(6).zip(six).map { (item, r) -> translated(item.hull, r) }
    for (i in hulls.indices) {
        check(hulls[i].all { p -> p[0] in -0.01..256.01 && p[1] in -0.01..256.01 }) { "arrange six: item $i outside the bed: ${hulls[i]}" }
        for (j in i + 1 until hulls.size) check(gap(hulls[i], hulls[j]) >= spacing - 0.1) { "arrange six: gap $i/$j is ${gap(hulls[i], hulls[j])}" }
    }

    // fixed item + excluded region
    val fixedHull = square(118.0, 118.0, 20.0)
    val excluded = square(0.0, 0.0, 40.0)
    val request = ArrangeRequest(
        bed = bed, excluded = listOf(excluded), spacing = spacing,
        items = listOf(ArrangeItem("fixed", fixedHull, fixed = true)) + movable(6),
    )
    val result = arranger.arrange(request)
    check(result.none { it.id == "fixed" }) { "fixed item was returned: $result" }
    check(result.size == 6 && result.all { it.placed }) { "arrange fixed: $result" }
    for ((item, r) in request.placed(result)) {
        val h = translated(item.hull, r)
        check(gap(h, fixedHull) >= spacing - 0.1) { "arrange fixed: ${item.id} too close to the fixed item (${gap(h, fixedHull)})" }
        check(gap(h, excluded) >= spacing - 0.1) { "arrange fixed: ${item.id} too close to the excluded region (${gap(h, excluded)})" }
        check(h.all { p -> p[0] in -0.01..256.01 && p[1] in -0.01..256.01 }) { "arrange fixed: ${item.id} outside the bed" }
    }

    // does not fit
    val big = arranger.arrange(ArrangeRequest(bed = bed, spacing = spacing, items = listOf(ArrangeItem("big", square(0.0, 0.0, 300.0), false), ArrangeItem("ok", square(0.0, 0.0, 20.0), false))))
    check(!big.first { it.id == "big" }.placed && big.first { it.id == "ok" }.placed) { "arrange big: $big" }

    // circular bed (64-gon, r 100)
    val centre = 128.0
    val circle = (0 until 64).map { listOf(centre + 100 * cos(it * 2 * PI / 64), centre + 100 * sin(it * 2 * PI / 64)) }
    // The app sends polygon beds pulled in (PlateArrangement.insetPolygon); every placed item must lie inside the polygon's EDGES, not just its vertex circle.
    val circlePolygon = circle.map { it[0] to it[1] }
    val sent = PlateArrangement.insetPolygon(circlePolygon).map { listOf(it.first, it.second) }
    val roundRequest = ArrangeRequest(bed = sent, spacing = spacing, items = movable(6, 30.0))
    val round = arranger.arrange(roundRequest)
    check(round.size == 6 && round.all { it.placed }) { "arrange circle: $round" }
    for ((item, r) in roundRequest.placed(round)) {
        val h = translated(item.hull, r)
        check(h.all { p -> Polygons.contains(circlePolygon, p[0], p[1], 0.01) }) { "arrange circle: ${item.id} outside the polygon edges: $h" }
    }

    // Orca 2.5.3 compacted prime tower: every object keeps the toolhead radius from the zone (one is taller than nozzle_height), and the one
    // taller than the rod clearance stays out of the zone's Y span (± rod distance)
    val zone = square(100.0, 200.0, 30.0)
    val keepOut = ArrangeTower(hull = zone, bodyRadius = 20.0, nozzleHeight = 4.0, rodHeight = 30.0, rodDistance = 10.0)
    val towerItems = listOf(ArrangeItem("tall", square(0.0, 0.0, 20.0), height = 60.0), ArrangeItem("short", square(0.0, 0.0, 20.0), height = 10.0)) + movable(4).map { it.copy(height = 2.0) }
    val towerRequest = ArrangeRequest(bed = bed, spacing = spacing, items = towerItems, tower = keepOut)
    val towerResult = arranger.arrange(towerRequest)
    check(towerResult.size == towerItems.size && towerResult.all { it.placed }) { "arrange compacted tower: $towerResult" }
    for ((item, r) in towerRequest.placed(towerResult)) {
        val h = translated(item.hull, r)
        check(gap(h, zone) >= keepOut.bodyRadius - 0.5) { "arrange compacted tower: ${item.id} ${gap(h, zone)} mm from the tower" }
        if (item.id == "tall") {
            val yGap = max(h.minOf { it[1] } - zone.maxOf { it[1] }, zone.minOf { it[1] } - h.maxOf { it[1] })
            check(yGap >= keepOut.rodDistance - 0.1) { "arrange compacted tower: tall item in the tower's Y span (gap $yGap): $h" }
        }
    }

    // timing
    val mark = TimeSource.Monotonic.markNow()
    val twenty = arranger.arrange(ArrangeRequest(bed = bed, spacing = spacing, items = movable(20)))
    val millis = mark.elapsedNow().inWholeMilliseconds
    check(twenty.size == 20 && twenty.all { it.placed }) { "arrange 20: ${twenty.count { !it.placed }} not placed" }
    check(millis < 1000) { "arrange of 20 items took $millis ms" }
    report += "arrange ok: six placed, fixed + excluded respected, 300 mm item not placed, circular bed ok, compacted tower kept clear, 20 items in $millis ms (PK_ARRANGE_20_MS=$millis)"
    return report
}

private fun threeMfRoundTrip(bridge: NativeBridge, workDir: String, mesh: String, dir: String): List<String> {
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    val a = PlateInstance(listOf(50.0, 60.0, 10.0), listOf(0.0, 0.0, 45.0), listOf(1.0, 1.0, 1.0))
    val b = PlateInstance(listOf(120.0, 90.0, 15.0), listOf(0.0, 0.0, 0.0), listOf(1.5, 1.5, 1.5))
    val c = PlateInstance(listOf(80.0, 140.0, 10.0), listOf(0.0, 0.0, 90.0), listOf(1.0, 1.0, 1.0))
    val plate = Plate(
        listOf(
            PlateObject("Alpha", mesh, mapOf("wall_loops" to "5", "sparse_infill_density" to "40%"), listOf(a, b)),
            PlateObject("Beta", mesh, emptyMap(), listOf(c)),
        ),
    )
    val platePath = "$dir/plate.json"
    Files.writeText(platePath, PlateJson.encode(plate))
    val out = "$dir/out.3mf"
    bridge.export3mfPlate(workDir = workDir, platePath = platePath, configPath = null, overrides = null, outPath = out)?.let { error("3MF plate export: $it") }
    bridge.load3mf(workDir = workDir, path = out, outDir = "$dir/in", manifestPath = "$dir/manifest.tsv")?.let { error("3MF load: $it") }
    val lines = Files.readText("$dir/manifest.tsv").orEmpty().lines().filter { it.isNotBlank() }
    check(lines.size == 3) { "3MF round trip: expected 3 manifest lines (two instances + one), got ${lines.size}: $lines" }
    val loaded = lines.map { line -> line.split('\t').let { it[0] to it.subList(2, 11).map(String::toDouble) } }
    for ((name, expected) in listOf("Alpha" to a, "Alpha" to b, "Beta" to c)) {
        val want = expected.position + expected.rotation + expected.scale
        val match = loaded.firstOrNull { (n, v) -> n == name && v.indices.all { abs(v[it] - want[it]) < 1e-4 } }
        check(match != null) { "3MF round trip: no $name line equal to $want in $loaded" }
    }
    Files.delete("$dir/manifest.tsv")
    return listOf("3mf ok: ${lines.size} manifest lines, transforms equal within 1e-4")
}

/** Vendor `model_id` of "Bambu Lab P2S" (BBL.json machine model `N7`); what slice_info.config carries as `printer_model_id`. */
private const val P2S_MODEL_ID = "N7"

/** A 1x1 PNG; the engine copies the thumbnail as is. */
private val TINY_PNG = "89504E470D0A1A0A0000000D49484452000000010000000108060000001F15C4890000000D49444154789C6360000002000001E221BC330000000049454E44AE426082"
    .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/**
 * Slices [plate] on the P2S, exports the sliced plate file (`.gcode.3mf`) and checks its layout from the zip's central
 * directory (names, CRC-32 and size of `Metadata/plate_1.gcode` equal the slice's G-code). The content checks (md5 text,
 * slice_info.config, PNG) need an inflate: `RealEngineTest.gcode3mfHasOrcaLayout` (java.util.zip) and, on iOS, `unzip` on the file named in the report.
 */
private suspend fun gcode3mfScenario(
    engine: SlicingEngine,
    bridge: NativeBridge,
    workDir: String,
    configPath: String,
    overrides: Map<String, String>,
    plate: Plate,
    dir: String,
): List<String> {
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    val gcode = "$dir/slice.gcode"
    val events = engine.slice(SliceRequest(configPath = configPath, overrides = overrides, outputPath = gcode, plate = plate)).toList()
    val done = events.last() as? SliceEvent.Completed ?: error("gcode3mf: no Completed event")
    val png = "$dir/thumb.png"
    Files.writeBytes(png, TINY_PNG)
    val exporter = NativeGcodeThreeMf(bridge = bridge, workDir = workDir)
    val out = "$dir/plate.gcode.3mf"
    exporter.export(
        request = GcodeThreeMfRequest(
            plate = plate,
            configPath = configPath,
            overrides = overrides,
            gcodePath = gcode,
            thumbnailPath = png,
            printerModelId = P2S_MODEL_ID,
            predictionSeconds = done.printTime.inWholeSeconds.toInt(),
            weightGrams = done.filamentGrams,
            filamentMillimetres = done.filamentMillimetres,
        ),
        outPath = out,
    )
    val entries = ZipDirectory.read(out)
    val names = entries.map { it.name }
    for (required in listOf("Metadata/plate_1.gcode", "Metadata/plate_1.gcode.md5", "Metadata/slice_info.config", "Metadata/plate_1.png", "3D/3dmodel.model")) {
        check(required in names) { "gcode3mf: $required missing, entries: $names" }
    }
    val gcodeEntry = entries.first { it.name == "Metadata/plate_1.gcode" }
    val gcodeBytes = Files.readBytes(gcode)
    check(gcodeEntry.size == gcodeBytes.size.toLong() && gcodeEntry.crc32 == ZipDirectory.crc32(gcodeBytes)) {
        "gcode3mf: plate_1.gcode in the zip (size ${gcodeEntry.size}, crc ${gcodeEntry.crc32}) differs from the slice (size ${gcodeBytes.size}, crc ${ZipDirectory.crc32(gcodeBytes)})"
    }
    check(entries.first { it.name == "Metadata/plate_1.gcode.md5" }.size == 32L) { "gcode3mf: md5 entry is not 32 chars" }
    check(entries.first { it.name == "Metadata/plate_1.png" }.size == TINY_PNG.size.toLong()) { "gcode3mf: thumbnail differs" }
    return listOf("gcode3mf ok: $out (${Files.size(out)} bytes); entries=$names; plate_1.gcode ${gcodeBytes.size} bytes crc ${gcodeEntry.crc32} equal to the slice; " +
        "prediction=${done.printTime.inWholeSeconds}s weight=${done.filamentGrams}g (PK_GCODE_3MF=$out)")
}

/** A [width] x [height] RGBA PNG in one colour (stored zlib blocks, no compression library in common code). */
internal fun solidPng(width: Int, height: Int): ByteArray {
    val raw = ByteArray(height * (1 + width * 4))
    for (y in 0 until height) {
        val row = y * (1 + width * 4)
        raw[row] = 0 // filter: none
        for (x in 0 until width) {
            val p = row + 1 + x * 4
            raw[p] = 0x3B; raw[p + 1] = 0x82.toByte(); raw[p + 2] = 0xF6.toByte(); raw[p + 3] = 0xFF.toByte()
        }
    }
    val zlib = ArrayList<Byte>()
    zlib += 0x78; zlib += 0x01
    var offset = 0
    while (offset < raw.size || offset == 0) {
        val len = minOf(65_535, raw.size - offset)
        val last = offset + len >= raw.size
        zlib += (if (last) 1 else 0).toByte()
        zlib += (len and 0xFF).toByte(); zlib += (len shr 8).toByte()
        zlib += (len.inv() and 0xFF).toByte(); zlib += ((len.inv() shr 8) and 0xFF).toByte()
        for (i in offset until offset + len) zlib += raw[i]
        offset += len
        if (last) break
    }
    var a = 1L
    var b = 0L
    for (byte in raw) { a = (a + (byte.toLong() and 0xFF)) % 65_521; b = (b + a) % 65_521 }
    val adler = (b shl 16) or a
    for (shift in listOf(24, 16, 8, 0)) zlib += ((adler shr shift) and 0xFF).toByte()

    val out = ArrayList<Byte>()
    fun int(v: Long) { for (shift in listOf(24, 16, 8, 0)) out += ((v shr shift) and 0xFF).toByte() }
    fun chunk(type: String, data: ByteArray) {
        int(data.size.toLong())
        val body = type.encodeToByteArray() + data
        body.forEach { out += it }
        int(ZipDirectory.crc32(body))
    }
    byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10).forEach { out += it }
    val header = ArrayList<Byte>()
    for (v in listOf(width, height)) for (shift in listOf(24, 16, 8, 0)) header += ((v shr shift) and 0xFF).toByte()
    header += 8; header += 6; header += 0; header += 0; header += 0 // 8 bit RGBA
    chunk("IHDR", header.toByteArray())
    chunk("IDAT", zlib.toByteArray())
    chunk("IEND", ByteArray(0))
    return out.toByteArray()
}

/** Minimal zip central-directory reader for engine checks (names, CRC-32, uncompressed size); no inflate in common code. */
internal object ZipDirectory {
    class Entry(val name: String, val crc32: Long, val size: Long)

    fun read(path: String): List<Entry> {
        val b = Files.readBytes(path)
        fun u16(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
        fun u64(o: Int) = u32(o) or (u32(o + 4) shl 32)
        var eocd = b.size - 22
        while (eocd >= 0 && u32(eocd) != 0x06054b50L) eocd--
        check(eocd >= 0) { "zip: no end of central directory in $path" }
        var count = u16(eocd + 10).toLong()
        var offset = u32(eocd + 16)
        if (count == 0xFFFFL || offset == 0xFFFFFFFFL) {
            // Zip64: locator right before the EOCD points at the zip64 EOCD record.
            val record = u64(eocd - 20 + 8).toInt()
            count = u64(record + 32)
            offset = u64(record + 48)
        }
        val entries = mutableListOf<Entry>()
        var o = offset.toInt()
        repeat(count.toInt()) {
            check(u32(o) == 0x02014b50L) { "zip: bad central directory entry at $o" }
            val crc = u32(o + 16)
            var size = u32(o + 24)
            val nameLength = u16(o + 28)
            val extraLength = u16(o + 30)
            val commentLength = u16(o + 32)
            val name = b.decodeToString(o + 46, o + 46 + nameLength)
            if (size == 0xFFFFFFFFL) {
                var e = o + 46 + nameLength
                val end = e + extraLength
                while (e + 4 <= end) {
                    val id = u16(e)
                    val length = u16(e + 2)
                    if (id == 1) size = u64(e + 4)
                    e += 4 + length
                }
            }
            entries += Entry(name, crc, size)
            o += 46 + nameLength + extraLength + commentLength
        }
        return entries
    }

    fun crc32(bytes: ByteArray): Long {
        var crc = 0xFFFFFFFFL
        for (byte in bytes) {
            crc = crc xor (byte.toLong() and 0xFF)
            repeat(8) { crc = if (crc and 1L != 0L) (crc ushr 1) xor 0xEDB88320L else crc ushr 1 }
        }
        return crc xor 0xFFFFFFFFL
    }
}

/** What the plate scenarios read from a G-code file: per labelled object (`; printing object <name> id:<n> copy <k>`) the extrusion extent. */
internal object PlateGcode {
    class Extent {
        var minX = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        /** Total XY length of extruding moves in the Outer wall / Inner wall features. */
        var wallLength = 0.0

        /** Total XY length of extruding moves in the Sparse infill feature. */
        var infillLength = 0.0
        val centreX get() = (minX + maxX) / 2
        val centreY get() = (minY + maxY) / 2
    }

    fun parse(gcode: String): Map<String, Extent> {
        val extents = linkedMapOf<String, Extent>()
        var current: Extent? = null
        var feature = ""
        var wiping = false
        var relativeE = false
        var lastE = 0.0
        var x = 0.0
        var y = 0.0
        for (raw in gcode.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith(";")) {
                val comment = line.removePrefix(";").trim()
                when {
                    comment.startsWith("printing object ") -> {
                        // "<name> id:<n> copy <k>"; the name may contain spaces
                        val name = comment.removePrefix("printing object ").substringBefore(" id:")
                        val copy = comment.substringAfterLast(" copy ")
                        current = extents.getOrPut("$name copy $copy") { Extent() }
                    }
                    comment.startsWith("FEATURE:") || comment.startsWith("TYPE:") -> feature = comment.substringAfter(':').trim()
                    comment.startsWith("WIPE_START") -> wiping = true
                    comment.startsWith("WIPE_END") -> wiping = false
                }
                continue
            }
            val words = line.substringBefore(';').trim().split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            when (words[0]) {
                "M83" -> relativeE = true
                "M82" -> relativeE = false
                "G92" -> words.firstOrNull { it.startsWith("E") }?.drop(1)?.toDoubleOrNull()?.let { lastE = it }
                "G0", "G1", "G2", "G3" -> {
                    val nx = words.firstOrNull { it.startsWith("X") }?.drop(1)?.toDoubleOrNull()
                    val ny = words.firstOrNull { it.startsWith("Y") }?.drop(1)?.toDoubleOrNull()
                    val e = words.firstOrNull { it.startsWith("E") }?.drop(1)?.toDoubleOrNull()
                    val extrudes = e != null && (if (relativeE) e > 0 else e > lastE) && (nx != null || ny != null) && !wiping
                    if (e != null && !relativeE) lastE = e
                    val toX = nx ?: x
                    val toY = ny ?: y
                    val target = current
                    if (extrudes && target != null) {
                        target.minX = minOf(target.minX, x, toX)
                        target.maxX = maxOf(target.maxX, x, toX)
                        target.minY = minOf(target.minY, y, toY)
                        target.maxY = maxOf(target.maxY, y, toY)
                        if (feature == "Outer wall" || feature == "Inner wall") target.wallLength += hypot(toX - x, toY - y)
                        if (feature == "Sparse infill") target.infillLength += hypot(toX - x, toY - y)
                    }
                    x = toX
                    y = toY
                }
            }
        }
        return extents.filterValues { it.minX != Double.MAX_VALUE }
    }
}

/** ASCII STL of a box with its corner at the origin (x, y, z from 0), like the STLs users import. */
internal fun boxStl(x: Double, y: Double, z: Double): String {
    val v = listOf(
        doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(x, 0.0, 0.0), doubleArrayOf(x, y, 0.0), doubleArrayOf(0.0, y, 0.0),
        doubleArrayOf(0.0, 0.0, z), doubleArrayOf(x, 0.0, z), doubleArrayOf(x, y, z), doubleArrayOf(0.0, y, z),
    )
    val faces = listOf(
        intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
        intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
        intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7),
    )
    return buildString {
        append("solid box\n")
        for (f in faces) {
            append("facet normal 0 0 0\nouter loop\n")
            for (i in f) append("vertex ${v[i][0]} ${v[i][1]} ${v[i][2]}\n")
            append("endloop\nendfacet\n")
        }
        append("endsolid box\n")
    }
}

/** Binary-free ASCII STL of a cube centred at the origin (z from -size/2 to size/2). */
internal fun centredCubeStl(size: Double): String {
    val h = size / 2
    val v = listOf(
        doubleArrayOf(-h, -h, -h), doubleArrayOf(h, -h, -h), doubleArrayOf(h, h, -h), doubleArrayOf(-h, h, -h),
        doubleArrayOf(-h, -h, h), doubleArrayOf(h, -h, h), doubleArrayOf(h, h, h), doubleArrayOf(-h, h, h),
    )
    val faces = listOf(
        intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
        intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
        intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7),
    )
    return buildString {
        append("solid cube\n")
        for (f in faces) {
            append("facet normal 0 0 0\nouter loop\n")
            for (i in f) append("vertex ${v[i][0]} ${v[i][1]} ${v[i][2]}\n")
            append("endloop\nendfacet\n")
        }
        append("endsolid cube\n")
    }
}
