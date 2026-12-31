package de.crysxd.pocketknife.core.logging

import de.crysxd.pocketknife.core.Platform
import io.github.aakira.napier.Antilog
import io.github.aakira.napier.Napier

/**
 * Wires Napier up. Two steps, because the platform entry points run before the [AppGraph] exists:
 * 1. [install] (Application.onCreate / Swift app init): console antilog (debug builds only) + [cached], lines buffer in memory.
 * 2. [attach] (AppGraph init): registers the container path mask and starts the log file in the platform cache dir.
 */
object Logging {
    val cached = CachedAntiLog()

    /** True when the platform entry point installed a console antilog, i.e. in debug builds only (canvas memory log). */
    var debugBuild = false
        private set

    private var installed = false
    private var attached = false

    /** [console] null in release builds. Safe to call twice. */
    fun install(console: Antilog?) {
        if (installed) return
        installed = true
        debugBuild = console != null
        console?.let { Napier.base(it) }
        Napier.base(cached)
    }

    /** Safe to call twice. File I/O runs on the logging thread, never on the caller. */
    fun attach(platform: Platform) {
        if (attached) return
        attached = true
        SensitiveDataMask.registerContainer(platform.filesDir, platform.cacheDir)
        cached.setUpDiskCache(cacheDir = platform.cacheDir)
    }
}
