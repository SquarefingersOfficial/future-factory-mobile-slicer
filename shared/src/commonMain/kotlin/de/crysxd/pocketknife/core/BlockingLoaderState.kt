package de.crysxd.pocketknife.core

/**
 * Message card of the full-screen blocking loader (null state = hidden). [subtitle] is optional; both UIs render the same card
 * (spinner + title + subtitle) over a light dim and block taps behind it.
 */
data class BlockingLoaderState(
    val title: String,
    val subtitle: String?,
) {
    companion object {
        /** "Opening gecko-a.3mf" + what is read, by file type. */
        fun opening(fileName: String): BlockingLoaderState = BlockingLoaderState(
            title = Strings.Loader.opening(fileName),
            subtitle = if (fileName.substringAfterLast('.', "").equals("3mf", ignoreCase = true)) Strings.Loader.READING_3MF else Strings.Loader.READING_MODEL,
        )

        fun addingModels(fileName: String): BlockingLoaderState = BlockingLoaderState(title = Strings.Loader.opening(fileName), subtitle = Strings.Loader.ADDING_MODELS)

        val filePicker = BlockingLoaderState(title = Strings.Loader.OPENING_FILE, subtitle = null)
        val export3mf = BlockingLoaderState(title = Strings.Loader.PREPARING_3MF, subtitle = Strings.Loader.PACKING_3MF)
        val arrangingPlate = BlockingLoaderState(title = Strings.Loader.ARRANGING, subtitle = Strings.Loader.ARRANGING_PLATE)
        val arrangingPlates = BlockingLoaderState(title = Strings.Loader.ARRANGING, subtitle = Strings.Loader.ARRANGING_PLATES)
        val duplicating = BlockingLoaderState(title = Strings.Loader.DUPLICATING, subtitle = null)
    }
}
