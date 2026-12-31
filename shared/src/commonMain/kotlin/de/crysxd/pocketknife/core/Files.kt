package de.crysxd.pocketknife.core

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/** Small blocking file helpers over kotlinx-io. Call from an IO dispatcher. */
object Files {
    fun exists(path: String): Boolean = SystemFileSystem.exists(Path(path))

    fun mkdirs(path: String) = SystemFileSystem.createDirectories(Path(path), mustCreate = false)

    fun delete(path: String) = SystemFileSystem.delete(Path(path), mustExist = false)

    fun move(from: String, to: String) {
        delete(to)
        SystemFileSystem.atomicMove(Path(from), Path(to))
    }

    /**
     * Atomic rename of [from] over [to]: an existing target is replaced in one step (no delete first), so a crash leaves either the
     * old or the new file. Both paths must be on the same file system.
     */
    fun replace(from: String, to: String) {
        SystemFileSystem.atomicMove(Path(from), Path(to))
    }

    fun copy(from: String, to: String) {
        delete(to)
        SystemFileSystem.source(Path(from)).buffered().use { source ->
            SystemFileSystem.sink(Path(to)).use { sink -> source.transferTo(sink) }
        }
    }

    fun list(path: String): List<String> =
        if (exists(path)) SystemFileSystem.list(Path(path)).map { it.toString() } else emptyList()

    fun size(path: String): Long = SystemFileSystem.metadataOrNull(Path(path))?.size ?: -1

    fun readText(path: String): String? =
        if (exists(path)) SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray().decodeToString() } else null

    fun readBytes(path: String): ByteArray =
        SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray() }

    /** The first [count] bytes of the file (fewer when it is shorter); null when it does not exist. */
    fun readHead(path: String, count: Int): ByteArray? =
        if (exists(path)) SystemFileSystem.source(Path(path)).buffered().use { if (it.request(count.toLong())) it.readByteArray(count) else it.readByteArray() } else null

    fun writeText(path: String, text: String) {
        SystemFileSystem.sink(Path(path)).buffered().use { it.write(text.encodeToByteArray()) }
    }

    fun writeBytes(path: String, bytes: ByteArray) {
        SystemFileSystem.sink(Path(path)).buffered().use { it.write(bytes) }
    }

    fun isDirectory(path: String): Boolean = SystemFileSystem.metadataOrNull(Path(path))?.isDirectory == true

    fun deleteRecursively(path: String) {
        if (isDirectory(path)) list(path).forEach { deleteRecursively(it) }
        delete(path)
    }

    fun copyRecursively(from: String, to: String) {
        if (isDirectory(from)) {
            mkdirs(to)
            list(from).forEach { copyRecursively(from = it, to = "$to/${it.substringAfterLast('/')}") }
        } else {
            copy(from = from, to = to)
        }
    }
}
