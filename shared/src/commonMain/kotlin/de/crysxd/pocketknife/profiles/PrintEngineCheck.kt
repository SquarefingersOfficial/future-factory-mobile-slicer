package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.engine.SlicingEngine
import de.crysxd.pocketknife.feature.project.ProjectChanges
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.print.PrintEditSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds

/**
 * Real-engine check of the print profile path, shared by the Android instrumented test (`RealEngineTest`) and
 * the debug device check (`PK_DEBUG=engineCheck`). For a BBL printer (Bambu Lab P2S, variant vectors) and a non-BBL printer (Voron):
 * slices the built-in cube with the library print profile, then with layer height, wall loops and the outer wall speed edited in the
 * print editor (typed into the rows, Done = project changes) and reads the effect back from the G-code: layer Z steps (`;Z:` /
 * `;HEIGHT:`), loops in a middle layer (extrusion runs in the wall features) and the F value of the outer wall moves. This proves
 * `VectorItem(fill)` (the speed reaches the variant the engine reads).
 *
 * @return one report line per scenario; throws [IllegalStateException] on the first violated expectation.
 */
suspend fun runPrintEngineScenarios(engine: SlicingEngine, library: Library, dir: String): List<String> {
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    val report = mutableListOf<String>()
    val samples = listOf(
        "Voron" to LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 350 0.4 nozzle"),
        "BBL" to LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle"),
    )
    for ((label, printer) in samples) {
        val sub = "$dir/$label"
        val preferences = FilePreferences(dir = "$sub/preferences")
        var now = 1L
        val clock = { now++ }
        val printers = PrinterRepository(filesDir = sub, library = library, preferences = preferences, clock = clock)
        val prints = PrintProfileRepository(filesDir = sub, library = library, preferences = preferences, clock = clock, printers = printers)
        val profiles = ProjectProfiles(
            printers = printers,
            filaments = FilamentRepository(filesDir = sub, library = library, preferences = preferences, clock = clock, printers = printers),
            prints = prints,
            library = library,
            configDir = "$sub/engine",
        )
        printers.createFromLibrary(printer).getOrThrow()
        val set = profiles.newProjectProfiles().getOrThrow()

        suspend fun slice(name: String, changes: ProjectChanges): GcodeFacts {
            val resolved = profiles.resolve(set.copy(changes = changes)).getOrThrow()
            val assembled = profiles.assemble(resolved).getOrThrow()
            val out = "$sub/$name.gcode"
            val events = engine.slice(SliceRequest(configPath = assembled.path, overrides = assembled.overrides, outputPath = out)).toList()
            check(events.last() is SliceEvent.Completed) { "$label $name: no Completed event" }
            return GcodeFacts.of(Files.readText(out).orEmpty())
        }

        val baseline = slice("baseline", ProjectChanges())

        // Edit through the real print editor: type into the rows, Done hands the changes (against the saved profile) to the project.
        val ref = ProfileRef.parsePreset(set.printProfileId) ?: error("$label: project print is not a library preset: ${set.printProfileId}")
        val captured = CompletableDeferred<Map<String, String>>()
        coroutineScope {
            val session = PrintEditSession.openLibrary(
                repository = prints,
                ref = ref,
                nozzleDiameter = 0.4,
                projectChanges = emptyMap(),
                apply = { captured.complete(it) },
            )
            val editor = SettingsEditor(scope = this, schema = session.schema, session = session)
            for ((key, text) in mapOf("layer_height" to "0.16", "wall_loops" to "5", "outer_wall_speed" to "77")) {
                editor.onTextChanged(rowId = key, text = text)
                editor.onTextCommitted(rowId = key)
            }
            editor.onSave()
            withTimeout(30.seconds) { editor.state.first { it.closed } }
        }
        val changes = captured.await()
        for (key in listOf("layer_height", "wall_loops", "outer_wall_speed")) check(key in changes) { "$label: editor did not report a change of $key (got ${changes.keys})" }
        val edited = slice("edited", ProjectChanges(print = changes))

        check(edited.layerHeights == setOf(0.16)) { "$label: layer heights ${edited.layerHeights}, expected 0.16 (baseline ${baseline.layerHeights})" }
        check(edited.loops == 5) { "$label: wall loops in a middle layer ${edited.loops}, expected 5 (baseline ${baseline.loops})" }
        val outerF = edited.outerWallSpeeds
        check(outerF == setOf(77 * 60.0)) { "$label: outer wall F values $outerF, expected {4620} (baseline ${baseline.outerWallSpeeds}; raw outer_wall_speed ${changes["outer_wall_speed"]})" }
        check(baseline.outerWallSpeeds != outerF) { "$label: edited outer wall speed equals the baseline ${baseline.outerWallSpeeds}" }
        report += "$label ok: baseline layer=${baseline.layerHeights} loops=${baseline.loops} outerF=${baseline.outerWallSpeeds.brief()}; " +
            "edited layer=${edited.layerHeights} loops=${edited.loops} outerF=${edited.outerWallSpeeds.brief()} (raw outer_wall_speed=${changes["outer_wall_speed"]}) layers=${baseline.layerCount} -> ${edited.layerCount}"
    }
    return report
}

/** What the print scenarios read back from a G-code file. */
internal class GcodeFacts(
    /** Differences between consecutive layer Z values, (rounded to 3 decimals). */
    val layerHeights: Set<Double>,
    val layerCount: Int,
    /** Closed extrusion runs of the wall features in a middle layer (one run per loop). */
    val loops: Int,
    /** F values of the extruding moves of the outer wall feature, layers from the third on (the first layers use the initial layer speed). */
    val outerWallSpeeds: Set<Double>,
) {
    companion object {
        fun of(gcode: String): GcodeFacts {
            val zs = mutableListOf<Double>()
            // Per layer: list of lines.
            val layers = mutableListOf<MutableList<String>>()
            for (line in gcode.lineSequence()) {
                // Orca: ";LAYER_CHANGE" + ";Z:<z>"; Bambu printers (own layer_change_gcode): "; CHANGE_LAYER" + "; Z_HEIGHT: <z>".
                val comment = line.removePrefix(";").trim()
                if (comment == "LAYER_CHANGE" || comment == "CHANGE_LAYER") layers.add(mutableListOf())
                else if (layers.isNotEmpty()) layers.last().add(line)
                (comment.removePrefixOrNull("Z:") ?: comment.removePrefixOrNull("Z_HEIGHT:"))?.trim()?.toDoubleOrNull()?.let { zs += it }
            }
            // Only layers up to the first one with a different Z are real; Orca repeats ";Z:" once per layer.
            val steps = zs.zipWithNext { a, b -> Math3.round3(b - a) }.toSet()
            var f = 0.0
            val outerF = mutableSetOf<Double>()
            var middleLoops = 0
            for ((index, lines) in layers.withIndex()) {
                var feature = ""
                var runs = 0
                var extruding = false
                for (raw in lines) {
                    val line = raw.trim()
                    val comment = line.removePrefix(";").trim()
                    if (line.startsWith(";") && (comment.startsWith("TYPE:") || comment.startsWith("FEATURE:"))) {
                        feature = comment.substringAfter(':').trim()
                        extruding = false
                        continue
                    }
                    if (!(line.startsWith("G1 ") || line.startsWith("G0 ") || line.startsWith("G2 ") || line.startsWith("G3 "))) continue
                    val words = line.split(' ')
                    words.firstOrNull { it.startsWith("F") }?.drop(1)?.toDoubleOrNull()?.let { f = it }
                    val e = words.firstOrNull { it.startsWith("E") }?.drop(1)?.toDoubleOrNull()
                    val hasXY = words.any { it.startsWith("X") || it.startsWith("Y") }
                    val extrudes = e != null && e > 0 && hasXY
                    val wall = feature == "Outer wall" || feature == "Inner wall"
                    if (extrudes && !extruding && wall) runs++
                    if (hasXY) extruding = extrudes
                    if (extrudes && feature == "Outer wall" && index >= 2) outerF += f
                }
                if (index == layers.size / 2) middleLoops = runs
            }
            return GcodeFacts(layerHeights = steps, layerCount = zs.size, loops = middleLoops, outerWallSpeeds = outerF)
        }
    }
}

private fun Set<Double>.brief(): String = if (size <= 3) toString() else "$size values ${min()}..${max()}"

private fun String.removePrefixOrNull(prefix: String): String? = if (startsWith(prefix)) removePrefix(prefix) else null

private object Math3 {
    fun round3(value: Double): Double = kotlin.math.round(value * 1000.0) / 1000.0
}
