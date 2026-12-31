package de.crysxd.pocketknife.feature.models

import de.crysxd.pocketknife.core.Files
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.gzip
import okio.use

/** Writes a [HandyModel] as an STL file (built-in models spec AC2, AC6). Blocking; throws on failure. */
internal class HandyModelWriter(
    /** Copies the bundled file `models/<name>` of the app to `destination`. */
    private val copyBundledModel: (name: String, destination: String) -> Unit,
) {
    fun write(model: HandyModel, path: String) {
        val bundled = HandyModelCatalog.bundledFile(model)
        if (bundled == null) {
            ShapeMesh.write(model = model, path = path)
            return
        }
        val compressed = "$path.stlgz"
        try {
            copyBundledModel(bundled, compressed)
            FileSystem.SYSTEM.source(compressed.toPath()).gzip().buffer().use { source ->
                FileSystem.SYSTEM.sink(path.toPath()).buffer().use { sink -> sink.writeAll(source) }
            }
        } finally {
            Files.delete(compressed)
        }
    }
}
