package de.crysxd.pocketknife.profiles

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.AppGraph
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.engine.SliceEvent
import de.crysxd.pocketknife.engine.SliceFailure
import de.crysxd.pocketknife.engine.SliceRequest
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

private const val TAG = "PK_ENGINE_CHECK"

/**
 * Debug-only on-device check of the real slice path: library printer + Generic PLA + the printer's default print profile ->
 * `ProjectProfiles.assemble` -> `SlicingEngine.slice` of the built-in cube, for the dev seed printer (Voron) and a Bambu printer
 * (relative E shim). Logs `PK_ENGINE_CHECK ok <seconds>` or `PK_ENGINE_CHECK FAILED ...`. Triggers like `LibraryDeviceCheck`:
 * iOS env `PK_DEBUG=engineCheck` (debug binary), Android marker file `files/pk_engine_check` in a debuggable app.
 */
fun runEngineDeviceCheck(graph: AppGraph) {
    CoroutineScope(Dispatchers.IO).launch {
        try {
            check(graph)
        } catch (e: Throwable) {
            Napier.w(tag = "EngineDeviceCheck", message = "$TAG FAILED $e")
        }
    }
}

private suspend fun check(graph: AppGraph) {
    val dir = graph.platform.cacheDir + "/engine-check"
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    try {
        val total = TimeSource.Monotonic.markNow()
        val samples = listOf(LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 350 0.4 nozzle"), LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle"))
        for ((i, ref) in samples.withIndex()) {
            val mark = TimeSource.Monotonic.markNow()
            val preferences = FilePreferences(dir = "$dir/$i/preferences")
            val clock = { kotlin.time.Clock.System.now().toEpochMilliseconds() }
            val printers = PrinterRepository(filesDir = "$dir/$i", library = graph.library, preferences = preferences, clock = clock)
            val profiles = ProjectProfiles(
                printers = printers,
                filaments = FilamentRepository(filesDir = "$dir/$i", library = graph.library, preferences = preferences, clock = clock, printers = printers),
                prints = PrintProfileRepository(filesDir = "$dir/$i", library = graph.library, preferences = preferences, clock = clock, printers = printers),
                library = graph.library,
                configDir = "$dir/$i/engine",
            )
            printers.createFromLibrary(ref).getOrThrow()
            val resolved = profiles.resolve(profiles.newProjectProfiles().getOrThrow()).getOrThrow()
            val assembled = profiles.assemble(resolved).getOrThrow()
            val events = graph.slicingEngine.slice(
                de.crysxd.pocketknife.engine.SliceRequest(configPath = assembled.path, overrides = assembled.overrides, outputPath = "$dir/$i.gcode"),
            ).toList()
            val done = events.last() as SliceEvent.Completed
            Napier.i(tag = "EngineDeviceCheck", message = "$TAG sample ${ref.name} print=${resolved.names.print} grams=${done.filamentGrams} time=${done.printTime} ${mark.elapsedNow().inWholeMilliseconds} ms")
        }
        // Orca logs errors for an output folder that does not exist (one level: created anyway; two levels: the slice fails).
        // Both must leave `Engine` lines in app.log (the folder is under the app cache, so it shows as `~`).
        Files.mkdirs("$dir/engine-log")
        Files.mkdirs("$dir/engine-log-fail")
        graph.slicingEngine.slice(SliceRequest(configPath = null, overrides = emptyMap(), outputPath = "$dir/engine-log/missing/out.gcode")).toList()
        val failure = try {
            graph.slicingEngine.slice(SliceRequest(configPath = null, overrides = emptyMap(), outputPath = "$dir/engine-log-fail/a/b/out.gcode")).toList()
            "no failure"
        } catch (e: SliceFailure) {
            "failed as expected (${e.kind})"
        }
        Napier.i(tag = "EngineDeviceCheck", message = "$TAG engine-log $failure")
        for (line in runFilamentEngineScenarios(engine = graph.slicingEngine, library = graph.library, dir = "$dir/filaments")) Napier.i(tag = "EngineDeviceCheck", message = "$TAG filament $line")
        for (line in runPrintEngineScenarios(engine = graph.slicingEngine, library = graph.library, dir = "$dir/prints")) Napier.i(tag = "EngineDeviceCheck", message = "$TAG print $line")
        val plateLines = runPlateEngineScenarios(
            engine = graph.slicingEngine,
            arranger = graph.plateArranger,
            bridge = graph.platform.nativeBridge,
            workDir = graph.platform.filesDir + "/orca",
            library = graph.library,
            dir = "$dir/plates",
        )
        for (line in plateLines) Napier.i(tag = "EngineDeviceCheck", message = "$TAG plate $line")
        Napier.i(tag = "EngineDeviceCheck", message = "$TAG ok ${total.elapsedNow().inWholeMilliseconds / 1000.0}")
    } finally {
        Files.deleteRecursively(dir)
    }
}
