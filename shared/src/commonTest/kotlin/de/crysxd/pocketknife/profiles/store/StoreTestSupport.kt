package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.profiles.library.FakeAssets
import de.crysxd.pocketknife.profiles.library.FileLibraryAssets
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.readTestFile
import de.crysxd.pocketknife.profiles.library.realLibraryDir
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

internal val P2S = LibraryRef(LibraryKind.Machine, "BBL", "Bambu Lab P2S 0.4 nozzle")
internal val BAMBU_PLA = LibraryRef(LibraryKind.Filament, "BBL", "Bambu PLA Basic @BBL P2S")

internal fun hashOf(manifest: String): String = Regex("\"sourceTreeSha256\":\"([0-9a-f]+)\"").find(manifest)!!.groupValues[1]

/** Library whose manifest reports another build (AC8). */
internal fun libraryWithVersion(version: String): Library {
    val manifest = readTestFile("$realLibraryDir/manifest.json")
    return Library(FakeAssets(FileLibraryAssets(realLibraryDir), replaced = mapOf("manifest.json" to manifest.replace(hashOf(manifest), version))))
}

internal fun unavailableLibrary(): Library =
    Library(FakeAssets(FileLibraryAssets(realLibraryDir), missing = setOf("manifest.json")))

/** The three repositories over one files dir, one preferences and one library, like the app graph will build them. */
internal class Repos(
    val root: String = TestFiles.newDir(),
    val library: Library = Library(FileLibraryAssets(realLibraryDir)),
    val preferences: Preferences = InMemoryPreferences(),
    val writer: ProfileFileWriter = AtomicProfileFileWriter,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private var now = 1_000L
    val logs = mutableListOf<String>()

    private fun store(sub: String) = ProfileStore(dir = "$root/profiles/$sub", writer = writer, log = { logs += it })

    val printers = PrinterRepository(
        core = PrinterRepository.printerCore(store("printers"), library, preferences, { now++ }, io),
        io = io,
    )
    val filaments = FilamentRepository(
        core = FilamentRepository.filamentCore(store("filaments"), library, preferences, { now++ }, io),
        printers = printers,
        io = io,
    )
    val prints = PrintProfileRepository(
        core = PrintProfileRepository.printCore(store("prints"), library, preferences, { now++ }, io, printers),
        printers = printers,
        io = io,
    )

    fun printerDir() = "$root/profiles/printers"
}
