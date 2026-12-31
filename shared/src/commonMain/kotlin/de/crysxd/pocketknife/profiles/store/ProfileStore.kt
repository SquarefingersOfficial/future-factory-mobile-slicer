package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.fsyncFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/** Writes one profile file; replaceable in tests (disk full). */
internal fun interface ProfileFileWriter {
    fun write(path: String, text: String)
}

/**
 * Temp file next to the target, `fsync`, then atomic rename over it ([Files.replace]); a failure leaves the old file untouched.
 * The directory entry itself is not synced (a lost rename after a power cut leaves the old, intact file).
 */
internal object AtomicProfileFileWriter : ProfileFileWriter {
    override fun write(path: String, text: String) {
        val temp = "$path.tmp"
        try {
            Files.writeText(temp, text)
            fsyncFile(temp)
            Files.replace(from = temp, to = path)
        } catch (e: Exception) {
            runCatching { Files.delete(temp) }
            throw e
        }
    }
}

/**
 * The profiles of one kind: `<dir>/<id>.json`. Loads everything on [load], keeps it in memory and writes through.
 * A corrupt or too new file is skipped and logged, never deleted. **Not thread safe, blocking**: the repository core serializes
 * calls and runs them on the IO dispatcher.
 */
internal class ProfileStore(
    private val dir: String,
    private val writer: ProfileFileWriter,
    private val log: (String) -> Unit,
) {
    private val mutableFiles = MutableStateFlow<List<ProfileFile>>(emptyList())
    val files: StateFlow<List<ProfileFile>> = mutableFiles
    var loaded: Boolean = false
        private set

    fun get(id: String): ProfileFile? = mutableFiles.value.firstOrNull { it.id == id }

    fun load() {
        if (loaded) return
        val read = ArrayList<ProfileFile>()
        for (path in Files.list(dir)) {
            when {
                path.endsWith(TEMP_SUFFIX) -> runCatching { Files.delete(path) } // crash leftover, never the real file
                !path.endsWith(".json") -> Unit
                else -> {
                    val file = readFile(path)
                    if (file != null) read += file
                }
            }
        }
        mutableFiles.value = sorted(read)
        loaded = true
    }

    /** Writes the file, then publishes it. On failure nothing changes. */
    fun put(file: ProfileFile) {
        Files.mkdirs(dir)
        writer.write(pathOf(file.id), json.encodeToString(ProfileFile.serializer(), file))
        putInMemory(file)
    }

    /** Publishes without writing (a refresh whose write failed; the next load retries it). */
    fun putInMemory(file: ProfileFile) {
        mutableFiles.value = sorted(mutableFiles.value.filter { it.id != file.id } + file)
    }

    fun remove(id: String) {
        Files.delete(pathOf(id))
        mutableFiles.value = mutableFiles.value.filter { it.id != id }
    }

    /** Publishes the removal without touching the disk (rollback after a failing disk; a file that could not be deleted comes back with the next [load]). */
    fun removeInMemory(id: String) {
        mutableFiles.value = mutableFiles.value.filter { it.id != id }
    }

    private fun readFile(path: String): ProfileFile? =
        try {
            val file = json.decodeFromString(ProfileFile.serializer(), Files.readText(path).orEmpty())
            when {
                file.formatVersion > ProfileFile.FORMAT_VERSION -> {
                    log("Skipping profile $path: format ${file.formatVersion} is newer than this app understands")
                    null
                }
                file.id.isBlank() || pathOf(file.id) != path -> {
                    log("Skipping profile $path: id does not match the file name")
                    null
                }
                else -> file
            }
        } catch (e: Exception) {
            log("Skipping corrupt profile $path: ${e.message}")
            null
        }

    private fun pathOf(id: String) = "$dir/$id.json"

    private fun sorted(list: List<ProfileFile>) = list.sortedWith(compareBy({ it.createdAt }, { it.id }))

    companion object {
        private const val TEMP_SUFFIX = ".json.tmp"
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
