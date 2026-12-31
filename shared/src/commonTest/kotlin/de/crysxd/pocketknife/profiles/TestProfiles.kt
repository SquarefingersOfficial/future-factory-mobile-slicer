package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.realLibrary
import de.crysxd.pocketknife.profiles.store.Repos
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.runTest

/** One parsed library for all view model tests (parsing `presets.json` per test would dominate the run time). */
internal val sharedTestLibrary: Library by lazy { realLibrary() }

/** The printer the editor tests start with (formerly the dev seed): Voron 2.4 350, 350 x 350 x 325 mm. */
internal val VORON_350 = LibraryRef(LibraryKind.Machine, "Voron", "Voron 2.4 350 0.4 nozzle")

/**
 * [ProjectProfiles] over fresh stores in [root] and the shared library. Everything runs on [io] (pass the test's unconfined
 * dispatcher so nothing hops threads). Adds [VORON_350] unless [seedPrinter] is false.
 */
internal fun testProjectProfiles(root: String, io: CoroutineDispatcher, seedPrinter: Boolean = true): ProjectProfiles {
    val repos = Repos(root = root, library = sharedTestLibrary, io = io)
    if (seedPrinter) runTest { repos.printers.createFromLibrary(VORON_350).getOrThrow() }
    return ProjectProfiles(
        printers = repos.printers,
        filaments = repos.filaments,
        prints = repos.prints,
        library = repos.library,
        configDir = "$root/engine",
        io = io,
    )
}
