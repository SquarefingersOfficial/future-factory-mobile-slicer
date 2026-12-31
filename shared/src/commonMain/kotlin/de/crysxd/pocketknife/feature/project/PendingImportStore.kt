package de.crysxd.pocketknife.feature.project

/** A local copy of a picked file that waits for the editor to import it (multi-filament 3MF: the "Match filaments" sheet lives in the editor). */
data class PendingImport(val path: String, val fileName: String)

/** Hand-over between the Projects screen and the editor it opens (AppGraph owns the one instance). */
class PendingImportStore {
    private var pending: PendingImport? = null

    fun put(import: PendingImport) {
        pending = import
    }

    /** The waiting file, once. */
    fun take(): PendingImport? = pending.also { pending = null }
}
