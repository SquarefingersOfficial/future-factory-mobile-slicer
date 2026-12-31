package de.crysxd.pocketknife.profiles.library

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.readString

/**
 * Read access to the bundled profile library (`manifest.json`, `presets.json`, ..., `pack.jsonl`).
 * All calls block; call them from an IO dispatcher. Names are file names inside the library folder.
 * Platform implementations (Android `AssetManager`, iOS `NSFileHandle`) come later.
 */
interface LibraryAssets {
    /** Whole file as UTF-8 text. Throws if the file is missing. */
    fun readText(name: String): String

    /** `length` bytes starting at byte `offset` (used for `pack.jsonl`). Throws if the file is missing or too short. */
    fun readBytes(name: String, offset: Long, length: Int): ByteArray
}

/** [LibraryAssets] over a plain directory (tests, fallback). Reads to the offset by skipping, there is no seek in kotlinx-io. */
class FileLibraryAssets(private val directory: String) : LibraryAssets {
    override fun readText(name: String): String =
        SystemFileSystem.source(Path(directory, name)).buffered().use { it.readString() }

    override fun readBytes(name: String, offset: Long, length: Int): ByteArray =
        SystemFileSystem.source(Path(directory, name)).buffered().use { source ->
            source.skip(offset)
            source.readByteArray(length)
        }
}
