package de.crysxd.pocketknife.feature.incoming

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ToastState

enum class IncomingKind { Model, Profile, Unsupported }

/** Classification by file extension, case-insensitive. */
object IncomingClassifier {
    private val models = setOf("stl", "3mf")
    private val profiles = setOf("orca_printer", "orca_filament", "orca_bundle", "bbscfg", "bbsflmt", "json", "zip")

    fun classify(displayName: String): IncomingKind {
        val extension = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (extension) {
            in models -> IncomingKind.Model
            in profiles -> IncomingKind.Profile
            else -> IncomingKind.Unsupported
        }
    }

    /**
     * A display name the OS gave without a usable extension (Android content URIs can be bare ids) gets the extension of the MIME type,
     * when the type is a model type. Otherwise the name is returned unchanged.
     */
    fun withMimeExtension(displayName: String, mimeType: String?): String {
        if (classify(displayName) != IncomingKind.Unsupported) return displayName
        return when (mimeType?.lowercase()) {
            "model/stl", "application/sla", "application/vnd.ms-pki.stl", "application/x-navistyle" -> "$displayName.stl"
            "model/3mf", "application/vnd.ms-package.3dmanufacturing-3dmodel+xml" -> "$displayName.3mf"
            else -> displayName
        }
    }
}

/** "Add to this project / New project / Cancel" for a model opened while a project is open. */
data class IncomingDialogState(
    val title: String,
    val message: String,
    val addLabel: String,
    val newProjectLabel: String,
    val cancelLabel: String,
)

/**
 * App-level state of the OS hand-off. UIs render [dialog] and [toast] and answer with the router's intents.
 */
data class IncomingState(
    val dialog: IncomingDialogState? = null,
    val toast: ToastState? = null,
    /**
     * Paths (relative to the app files dir) of the received profile files waiting for the import UI (AC13: files that arrive together are one
     * request); empty for none. The import UI reads them and calls `onProfileImportConsumed`.
     */
    val profileImportRequests: List<String> = emptyList(),
    /** Display names of [profileImportRequests], same order. */
    val profileImportNames: List<String> = emptyList(),
) {
    val profileImportRequest: String? get() = profileImportRequests.firstOrNull()
    val profileImportName: String? get() = profileImportNames.firstOrNull()

    companion object {
        fun dialog(names: List<String>) = IncomingDialogState(
            title = names.singleOrNull()?.let { Strings.Incoming.dialogTitle(it) } ?: Strings.Incoming.dialogTitle(names.size),
            message = if (names.size == 1) Strings.Incoming.DIALOG_MESSAGE else Strings.Incoming.DIALOG_MESSAGE_MANY,
            addLabel = Strings.Incoming.ADD,
            newProjectLabel = Strings.Incoming.NEW_PROJECT,
            cancelLabel = Strings.CANCEL,
        )
    }
}
