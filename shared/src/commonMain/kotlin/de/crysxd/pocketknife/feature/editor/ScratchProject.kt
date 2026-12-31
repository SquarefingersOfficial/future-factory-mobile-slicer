package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.Files

/** The one model on the scratch project's plate (it holds exactly one). */
data class StoredModel(
    val path: String,
    /** File name without extension, used as project name ("benchy"). */
    val name: String,
)

/** Persists the scratch project across launches (plate restore, AC12). Blocking; call from IO. */
interface ScratchProjectStore {
    fun loadModel(): StoredModel?

    /** Moves [tempPath] into the project and returns the stored model; replaces the previous model. */
    fun saveModel(tempPath: String, name: String): StoredModel

    /** Set while a slice runs with the app in the background; survives process death. */
    var slicingInterrupted: Boolean
}

class FileScratchProjectStore(
    private val dir: String,
) : ScratchProjectStore {
    private val metaPath = "$dir/model.txt"
    private val flagPath = "$dir/slicing-in-background"
    private var counter = 0

    override fun loadModel(): StoredModel? {
        val lines = Files.readText(metaPath)?.lines() ?: return null
        // Stored relative: the iOS app container path changes between installs/updates.
        val fileName = lines.getOrNull(0)?.takeIf { it.isNotBlank() }?.substringAfterLast('/') ?: return null
        val path = "$dir/$fileName"
        val name = lines.getOrNull(1).orEmpty()
        return StoredModel(path = path, name = name).takeIf { Files.exists(path) }
    }

    override fun saveModel(tempPath: String, name: String): StoredModel {
        Files.mkdirs(dir)
        val previous = loadModel()
        // Unique file name per import so the canvas (keyed by URL) reloads.
        val fileName = "model-${uniqueSuffix()}.stl"
        val path = "$dir/$fileName"
        Files.move(from = tempPath, to = path)
        Files.writeText(path = metaPath, text = "$fileName\n$name")
        previous?.let { Files.delete(it.path) }
        return StoredModel(path = path, name = name)
    }

    override var slicingInterrupted: Boolean
        get() = Files.exists(flagPath)
        set(value) {
            if (value) {
                Files.mkdirs(dir)
                Files.writeText(flagPath, "1")
            } else {
                Files.delete(flagPath)
            }
        }

    private fun uniqueSuffix(): String = "${kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36)}${counter++}"
}
