package de.crysxd.pocketknife.profiles

import io.github.aakira.napier.Napier
import de.crysxd.pocketknife.AppGraph
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.FilePreferences
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

private const val TAG = "PK_LIBRARY_CHECK"

/**
 * Debug-only on-device check of the profile library: times every loader step on the real platform assets and logs
 * the results with tag [TAG]. Triggers: iOS env `PK_DEBUG=libraryCheck` (debug binary), Android marker file
 * `files/pk_library_check` in a debuggable app (see PocketKnifeApplication). Runs on IO, uses a throwaway profiles directory.
 */
fun runLibraryDeviceCheck(graph: AppGraph) {
    CoroutineScope(Dispatchers.IO).launch {
        try {
            check(graph)
        } catch (e: Throwable) {
            Napier.w(tag = "LibraryDeviceCheck", message = "$TAG FAILED $e")
        }
    }
}

private suspend fun check(graph: AppGraph) {
    val library = graph.library
    suspend fun <T> timed(label: String, block: suspend () -> Result<T>): T {
        val mark = TimeSource.Monotonic.markNow()
        val result = block()
        Napier.i(tag = "LibraryDeviceCheck", message = "$TAG $label: ${mark.elapsedNow().inWholeMilliseconds} ms ${if (result.isSuccess) "ok" else "FAILED ${result.exceptionOrNull()}"}")
        return result.getOrThrow()
    }
    val total = TimeSource.Monotonic.markNow()
    val manifest = timed("manifest") { library.manifest() }
    Napier.i(tag = "LibraryDeviceCheck", message = "$TAG manifest: format=${manifest.format}")
    val printers = timed("printers.json parse") { library.printers() }
    Napier.i(tag = "LibraryDeviceCheck", message = "$TAG printers: vendors=${printers.vendors.size}")
    val presets = timed("presets.json parse") { library.presets() }
    Napier.i(tag = "LibraryDeviceCheck", message = "$TAG presets: records=${presets.size}")
    timed("compat.json parse") { library.compat() }
    timed("defaults.json parse") { library.defaults() }
    val machine = LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")
    val filament = LibraryRef(LibraryKind.Filament, "BBL", "Bambu PLA Basic @BBL P2S")
    val process = LibraryRef(LibraryKind.Process, "BBL", "0.20mm Standard @BBL P2S")
    for (ref in listOf(machine, filament, process)) {
        val values = timed("resolve ${ref.kind} ${ref.name}") { library.resolveLock.withLock { library.resolve(ref) } }
        Napier.i(tag = "LibraryDeviceCheck", message = "$TAG resolve ${ref.kind}: keys=${values.size}")
        if (ref.kind == LibraryKind.Machine) Napier.i(tag = "LibraryDeviceCheck", message = "$TAG printable_area=${values["printable_area"]}")
    }
    timed("compatible filaments for P2S") { library.compatible(machine, LibraryKind.Filament) }.let { Napier.i(tag = "LibraryDeviceCheck", message = "$TAG compatible filaments=${it.size}") }

    val dir = graph.platform.cacheDir + "/library-check"
    Files.deleteRecursively(dir)
    try {
        val repository = PrinterRepository(
            filesDir = dir,
            library = library,
            preferences = FilePreferences(dir = "$dir/preferences"),
            clock = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
        )
        val mark = TimeSource.Monotonic.markNow()
        val created = repository.createFromLibrary(machine).getOrThrow()
        Napier.i(tag = "LibraryDeviceCheck", message = "$TAG createFromLibrary: ${mark.elapsedNow().inWholeMilliseconds} ms overrides=${created.overrideCount} plate=${created.defaultPlate}")
        val resolveMark = TimeSource.Monotonic.markNow()
        val resolved = repository.resolve(created.id).getOrThrow()
        Napier.i(tag = "LibraryDeviceCheck", message = "$TAG resolve stored printer: ${resolveMark.elapsedNow().inWholeMilliseconds} ms keys=${resolved.values.size} printable_area=${resolved.values["printable_area"]}")
    } finally {
        Files.deleteRecursively(dir)
    }
    Napier.i(tag = "LibraryDeviceCheck", message = "$TAG TOTAL ${total.elapsedNow().inWholeMilliseconds} ms done")
}
