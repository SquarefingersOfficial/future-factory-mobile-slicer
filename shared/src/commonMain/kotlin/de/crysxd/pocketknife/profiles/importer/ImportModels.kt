package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef

/** Why a file cannot be imported (AC7); the UI maps it to "Can't read this file" / "Not a profile bundle" / "File is too big". */
enum class ImportError { CantRead, NotABundle, TooBig }

/** Failure of [ProfileImporter.read]; [error] is the reason the error screen names. */
class ImportFailure(val error: ImportError, message: String, cause: Throwable? = null) : Exception(message, cause)

/** Size limits of a read (AC7). The defaults are the product limits; tests pass small ones. */
class ImportLimits(
    /** The file itself (20 MB). */
    val maxFileBytes: Long = 20L * 1024 * 1024,
    /** Zip entries (files and folders). */
    val maxEntries: Int = 2000,
    /** One uncompressed entry; a preset is some tens of KB, an entry above this is skipped (zip bomb guard). */
    val maxEntryBytes: Long = 4L * 1024 * 1024,
    /** All entries together, uncompressed. */
    val maxTotalBytes: Long = 128L * 1024 * 1024,
    /** AC13: all files of one import together (the files themselves, as they are on disk). */
    val maxBatchBytes: Long = 64L * 1024 * 1024,
)

/** What happens to a row on import. */
sealed interface ImportStatus {
    /** Stored as a new profile. */
    data object Importable : ImportStatus

    /** AC3: [parent] is the `inherits` name that the library does not have; skipped, never stored. */
    data class MissingParent(val parent: String) : ImportStatus

    /** AC12: same name and same values as the user profile [existingId]; disabled. */
    data class AlreadyImported(val existingId: String) : ImportStatus

    /** AC11: the user has a printer based on this library printer already ([existingId]); disabled. */
    data class AlreadyAdded(val existingId: String) : ImportStatus

    /** AC5: the name is taken by the user profile [existingId], values differ. Default [ConflictChoice.KeepBoth]. */
    data class Conflict(val existingId: String) : ImportStatus
}

/** AC5. */
enum class ConflictChoice { KeepBoth, Replace }

/**
 * One preset of the file as the import list shows it. [values] is what gets stored: the overrides on top of [parent] (library based), or the complete
 * config of a custom root; [resolved] is the effective complete config (for the row detail line "0.4 mm nozzle · 350 x 350 mm").
 */
class ImportRow internal constructor(
    val id: String,
    val kind: LibraryKind,
    val name: String,
    /** Library preset it inherits from; null = custom root (or skipped). */
    val parent: LibraryRef?,
    /** The `inherits` text of the file ("" = custom root). */
    val inherits: String,
    val status: ImportStatus,
    /** Name stored with Keep both / a plain import: [name], or "name (2)" when it is taken (AC5). */
    val storedName: String,
    val values: Map<String, String>,
    val resolved: Map<String, String>,
    /** AC11: a library (system) printer of the bundle; stored like Add printer does (library based, no overrides). */
    val libraryPrinter: Boolean = false,
) {
    /** Rows that can be ticked; the others are warnings (AC3) or "Already imported" (AC12). */
    val selectable: Boolean get() = status is ImportStatus.Importable || status is ImportStatus.Conflict

    /** Ticked when the list opens. */
    val selectedByDefault: Boolean get() = selectable
}

class ImportGroup(val kind: LibraryKind, val rows: List<ImportRow>)

/**
 * Read-only result of reading a file (nothing is stored yet).
 *
 * @property skippedKeys AC4: Orca keys of the file that were dropped (unknown to PocketKnife or ignored by Orca), sorted, de-duplicated, one list per file.
 * @property ignoredDuplicates names that appeared twice in the file; the first one is used (by path order), the rest ignored.
 * @property unreadableEntries zip entries that were not usable JSON or presets (broken, non-UTF-8, no type, bad version, too big).
 */
class ImportPlan internal constructor(
    val fileName: String,
    val printers: ImportGroup,
    val filaments: ImportGroup,
    val prints: ImportGroup,
    val skippedKeys: List<String>,
    val ignoredDuplicates: List<String>,
    val unreadableEntries: Int,
    /** AC13: files (or bundles inside a zip) that could not be read while others could. */
    val unreadableFiles: Int = 0,
) {
    val groups: List<ImportGroup> get() = listOf(printers, filaments, prints)
    val rows: List<ImportRow> get() = groups.flatMap { it.rows }
    fun row(id: String): ImportRow? = rows.firstOrNull { it.id == id }
}

/** The user's choices on the import list: ticked rows ([ids]) and the rows set to Replace ([replace], only meaningful for conflicts). */
class ImportSelection(
    val ids: Set<String>,
    val replace: Set<String> = emptySet(),
) {
    companion object {
        /** Every selectable row ticked, conflicts on Keep both (the list's initial state). */
        fun defaultFor(plan: ImportPlan) = ImportSelection(ids = plan.rows.filter { it.selectedByDefault }.map { it.id }.toSet())
    }
}

/** One stored profile. */
class ImportedProfile(val kind: LibraryKind, val id: String, val name: String, val replaced: Boolean)

class ImportResult(val profiles: List<ImportedProfile>)
