package de.crysxd.pocketknife.profiles.library

import de.crysxd.pocketknife.TestPaths
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

/** The committed library (`tools/profiles/dist/library`) as test input. */
internal val realLibraryDir = "${TestPaths.REPO_ROOT}/tools/profiles/dist/library"
internal val fixtureDir = "${TestPaths.REPO_ROOT}/shared/src/commonTest/resources/orca-flattened"

internal fun readTestFile(path: String): String = SystemFileSystem.source(Path(path)).buffered().use { it.readString() }

internal fun realLibrary(): Library = Library(FileLibraryAssets(realLibraryDir))

/** Counts calls per file and can hide / corrupt files. */
internal class FakeAssets(
    private val delegate: LibraryAssets,
    private val missing: Set<String> = emptySet(),
    private val replaced: Map<String, String> = emptyMap(),
) : LibraryAssets {
    val reads = mutableListOf<String>()

    override fun readText(name: String): String {
        reads += name
        if (name in missing) throw IllegalStateException("no such file: $name")
        return replaced[name] ?: delegate.readText(name)
    }

    override fun readBytes(name: String, offset: Long, length: Int): ByteArray {
        reads += name
        if (name in missing) throw IllegalStateException("no such file: $name")
        return delegate.readBytes(name, offset, length)
    }
}
