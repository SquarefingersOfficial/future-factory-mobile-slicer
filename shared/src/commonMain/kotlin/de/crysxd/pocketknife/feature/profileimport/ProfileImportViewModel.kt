package de.crysxd.pocketknife.feature.profileimport

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.incoming.IncomingClassifier
import de.crysxd.pocketknife.feature.incoming.IncomingContentRouter
import de.crysxd.pocketknife.feature.incoming.IncomingKind
import de.crysxd.pocketknife.profiles.PrinterGeometry
import de.crysxd.pocketknife.profiles.firstValue
import de.crysxd.pocketknife.profiles.importer.ImportError
import de.crysxd.pocketknife.profiles.importer.ImportFailure
import de.crysxd.pocketknife.profiles.importer.ImportPlan
import de.crysxd.pocketknife.profiles.importer.ImportRow
import de.crysxd.pocketknife.profiles.importer.ImportSelection
import de.crysxd.pocketknife.profiles.importer.ImportStatus
import de.crysxd.pocketknife.profiles.importer.ProfileImporter
import de.crysxd.pocketknife.profiles.library.LibraryKind
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The profile import flow: help screen, file picker, Reading, the list (Choosing / Importing), Done and the error
 * screen. A process singleton owned by AppGraph (like the incoming router): the Printers / Filaments / Print settings lists, the Projects screen and
 * the OS hand-off all open the same flow, and the UIs present [state] above everything else.
 *
 * Files come from the system picker ([onFilePicked]: copied into app storage first, never kept by external path) or from the OS hand-off
 * ([IncomingContentRouter.profileImportRequest], read as soon as it appears, also on a cold start).
 */
class ProfileImportViewModel(
    private val importer: ProfileImporter,
    private val incoming: IncomingContentRouter,
    private val filesDir: String,
    /** Platform copy of a picked source (content URI, file URL) to a local path. Blocking. */
    private val importFile: (source: String, destination: String) -> Unit,
    private val ioDispatcher: CoroutineDispatcher,
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val newId: () -> String = { kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36) },
) : ViewModel(), ProfileImportEntry {

    /** See [ProfileImportState.pages]. */
    private var pages: List<ImportPage> = emptyList()

    private class Internal(
        val phase: ImportPhase = ImportPhase.Closed,
        val filePicker: Boolean = false,
        val fileName: String = "",
        val plan: ImportPlan? = null,
        val ticked: Set<String> = emptySet(),
        val replace: Set<String> = emptySet(),
        val skippedExpanded: Boolean = false,
        val errorTitle: String = "",
        val errorMessage: String = "",
        val doneTitle: String = "",
        val doneMessage: String = "",
    ) {
        fun copy(
            phase: ImportPhase = this.phase,
            filePicker: Boolean = this.filePicker,
            fileName: String = this.fileName,
            plan: ImportPlan? = this.plan,
            ticked: Set<String> = this.ticked,
            replace: Set<String> = this.replace,
            skippedExpanded: Boolean = this.skippedExpanded,
            errorTitle: String = this.errorTitle,
            errorMessage: String = this.errorMessage,
            doneTitle: String = this.doneTitle,
            doneMessage: String = this.doneMessage,
        ) = Internal(phase, filePicker, fileName, plan, ticked, replace, skippedExpanded, errorTitle, errorMessage, doneTitle, doneMessage)
    }

    private var internal = Internal()
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<ProfileImportState> = mutableState

    /** The running read (or the file copy before it); a newer file replaces it. */
    private var loading: Job? = null

    init {
        // OS hand-off (AC1 / AC10): a received profile file opens the flow; the copy goes once it was read.
        scope.launch {
            incoming.state.map { it.profileImportRequests }.distinctUntilChanged().filter { it.isNotEmpty() }.collect { relatives ->
                if (internal.phase == ImportPhase.Importing) {
                    incoming.onProfileImportConsumed()
                } else {
                    val names = incoming.state.value.profileImportNames
                    val openBundle = {
                        open(
                            paths = relatives.map { "$filesDir/$it" },
                            name = if (relatives.size == 1) names.firstOrNull() ?: relatives.first().substringAfterLast('/') else Strings.ProfileImport.filesName(relatives.size),
                            onRead = incoming::onProfileImportConsumed,
                        )
                    }
                    // Profile import is free: a bundle from another app opens right away.
                    openBundle()
                }
            }
        }
    }

    // ---- Intents -------------------------------------------------------------------------------

    /** A local profile file (absolute path) to import. Replaces an open import; ignored while importing. */
    fun onFileOpened(path: String) {
        Napier.i(tag = TAG, message = "onFileOpened")
        if (internal.phase == ImportPhase.Importing) return
        open(paths = listOf(path), name = path.substringAfterLast('/'), onRead = {})
    }

    /** "+" menu "Import from Orca or Bambu Studio" (AC10): the system file picker. */
    override fun onChooseFile() {
        Napier.i(tag = TAG, message = "onChooseFile")
        if (internal.phase == ImportPhase.Importing) return
        // Profile import is free: the picker opens right away.
        update { it.copy(filePicker = true) }
    }

    /** The empty Printers state button and the error screen's "How to export": the help screen. */
    override fun onHowToExport() {
        Napier.i(tag = TAG, message = "onHowToExport")
        if (internal.phase == ImportPhase.Importing) return
        update { it.copy(phase = ImportPhase.Help, filePicker = false, plan = null) }
    }

    /** The picker returned [source] (content URI / file URL) called [fileName]. */
    fun onFilePicked(source: String, fileName: String) = onFilesPicked(sources = listOf(source), names = listOf(fileName))

    /** AC13: the picker returned several files ([sources] and [names] in the same order); they become one import. */
    fun onFilesPicked(sources: List<String>, names: List<String>) {
        Napier.i(tag = TAG, message = "onFilesPicked(sources=${sources.size}, names=${names.size})")
        update { it.copy(filePicker = false) }
        if (internal.phase == ImportPhase.Importing) return
        loading?.cancel()
        val single = sources.size == 1
        update { it.copy(phase = ImportPhase.Reading, fileName = if (single) names.first() else Strings.ProfileImport.filesName(sources.size), plan = null) }
        val picked = sources.indices.filter { IncomingClassifier.classify(names[it]) == IncomingKind.Profile }
        if (picked.isEmpty()) {
            fail(ImportError.NotABundle)
            return
        }
        loading = scope.launch {
            val dir = "$filesDir/incoming/${now()}-${newId()}"
            val paths = withContext(ioDispatcher) {
                picked.mapNotNull { i ->
                    val path = "$dir/$i/${names[i].substringAfterLast('/')}"
                    runCatching {
                        Files.mkdirs("$dir/$i")
                        importFile(sources[i], path)
                    }.onFailure { Napier.w(tag = TAG, message = "Copying picked profile file ${names[i]} failed", throwable = it) }.map { path }.getOrNull()
                }
            }
            if (paths.isEmpty()) {
                withContext(ioDispatcher) { Files.deleteRecursively(dir) }
                fail(ImportError.CantRead)
                return@launch
            }
            try {
                read(paths = paths, unreadable = sources.size - paths.size)
            } finally {
                withContext(ioDispatcher) { Files.deleteRecursively(dir) }
            }
        }
    }

    fun onFilePickCancelled() {
        Napier.i(tag = TAG, message = "onFilePickCancelled")
        update { it.copy(filePicker = false) }
    }

    fun onToggle(id: String) {
        Napier.i(tag = TAG, message = "onToggle(id=$id)")
        val current = internal
        val row = current.plan?.row(id) ?: return
        if (current.phase != ImportPhase.Choosing || !row.selectable) return
        update { it.copy(ticked = if (id in it.ticked) it.ticked - id else it.ticked + id) }
    }

    /** AC5: [replace] true = Replace, false = Keep both. */
    fun onConflictChosen(id: String, replace: Boolean) {
        Napier.i(tag = TAG, message = "onConflictChosen(id=$id, replace=$replace)")
        val row = internal.plan?.row(id) ?: return
        if (internal.phase != ImportPhase.Choosing || row.status !is ImportStatus.Conflict) return
        update { it.copy(replace = if (replace) it.replace + id else it.replace - id) }
    }

    fun onSkippedToggled() {
        Napier.i(tag = TAG, message = "onSkippedToggled")
        update { it.copy(skippedExpanded = !it.skippedExpanded) }
    }

    fun onImportClicked() {
        Napier.i(tag = TAG, message = "onImportClicked")
        val current = internal
        val plan = current.plan ?: return
        if (current.phase != ImportPhase.Choosing || current.ticked.isEmpty()) return
        val selection = ImportSelection(ids = current.ticked, replace = current.replace)
        update { it.copy(phase = ImportPhase.Importing) }
        scope.launch {
            importer.store(plan, selection).fold(
                onSuccess = { result ->
                    val count = result.profiles.size
                    Napier.i(tag = TAG, message = "Import done: $count profiles stored")
                    if (incoming.editorOpen) {
                        val parts = listOf(
                            result.profiles.count { it.kind == LibraryKind.Machine }.let { if (it > 0) Strings.ProfileImport.printers(it) else null },
                            result.profiles.count { it.kind == LibraryKind.Filament }.let { if (it > 0) Strings.ProfileImport.filaments(it) else null },
                            result.profiles.count { it.kind == LibraryKind.Process }.let { if (it > 0) Strings.ProfileImport.prints(it) else null },
                        ).filterNotNull()
                        update {
                            it.copy(
                                phase = ImportPhase.Done,
                                doneTitle = Strings.ProfileImport.imported(count),
                                doneMessage = Strings.ProfileImport.importedMessage(parts.joinToString(", ")),
                            )
                        }
                    } else {
                        // AC9: no project open (opened from the OS on the Projects screen): toast, no Done screen.
                        reset()
                        incoming.showMessage(Strings.ProfileImport.imported(count))
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    // AC8: the importer rolled back; nothing was stored.
                    Napier.w(tag = TAG, message = "Import failed, nothing stored", throwable = e)
                    update {
                        it.copy(
                            phase = ImportPhase.Failed,
                            plan = null,
                            errorTitle = Strings.ProfileImport.ERROR_STORE_FAILED,
                            errorMessage = Strings.ProfileImport.ERROR_STORE_FAILED_DETAIL,
                        )
                    }
                },
            )
        }
    }

    /** Cancel button, iOS swipe down and Android back: stores nothing; ignored while importing. */
    fun onCancel() {
        Napier.i(tag = TAG, message = "onCancel")
        if (internal.phase == ImportPhase.Importing) return
        reset()
    }

    /** Done, OK and Close all just close the flow (AC9, AC7). */
    fun onDone() {
        Napier.i(tag = TAG, message = "onDone")
        onCancel()
    }

    // ---- Internals -----------------------------------------------------------------------------

    private fun reset() {
        loading?.cancel()
        loading = null
        update { Internal() }
    }

    private fun open(paths: List<String>, name: String, onRead: () -> Unit) {
        loading?.cancel()
        update { Internal(phase = ImportPhase.Reading, fileName = name) }
        loading = scope.launch {
            try {
                read(paths = paths)
            } finally {
                onRead()
            }
        }
    }

    private suspend fun read(paths: List<String>, unreadable: Int = 0) {
        importer.read(paths = paths, extraUnreadable = unreadable).fold(
            onSuccess = { plan ->
                val ticked = ImportSelection.defaultFor(plan).ids
                Napier.i(tag = TAG, message = "Import plan: ${plan.rows.size} rows, ${ticked.size} ticked by default")
                update { it.copy(phase = ImportPhase.Choosing, plan = plan, ticked = ticked, replace = emptySet(), skippedExpanded = false) }
            },
            onFailure = { e ->
                if (e is CancellationException) throw e
                fail((e as? ImportFailure)?.error ?: ImportError.CantRead)
            },
        )
    }

    private fun fail(error: ImportError) {
        Napier.w(tag = TAG, message = "Profile import failed: $error")
        val (title, message) = when (error) {
            ImportError.CantRead -> Strings.ProfileImport.ERROR_CANT_READ to Strings.ProfileImport.ERROR_CANT_READ_DETAIL
            ImportError.NotABundle -> Strings.ProfileImport.ERROR_NOT_A_BUNDLE to Strings.ProfileImport.ERROR_NOT_A_BUNDLE_DETAIL
            ImportError.TooBig -> Strings.ProfileImport.ERROR_TOO_BIG to Strings.ProfileImport.ERROR_TOO_BIG_DETAIL
        }
        update { it.copy(phase = ImportPhase.Failed, plan = null, errorTitle = title, errorMessage = message) }
    }

    private fun update(change: (Internal) -> Internal) {
        val before = internal.phase
        internal = change(internal)
        val phase = internal.phase
        if (phase != ImportPhase.Closed) {
            // A new flow starts a new stack; a new page is pushed (Importing stays on the list page).
            val page = if (phase == ImportPhase.Importing) ImportPhase.Choosing else phase
            if (before == ImportPhase.Closed) pages = emptyList()
            if (pages.lastOrNull()?.phase != page) pages = pages + ImportPage(index = pages.size, phase = page, title = titleOf(page))
        }
        mutableState.value = render(internal)
    }

    private fun titleOf(phase: ImportPhase): String = if (phase == ImportPhase.Help) Strings.ProfileImport.HELP_TITLE else Strings.ProfileImport.TITLE

    private fun render(s: Internal): ProfileImportState {
        val plan = s.plan
        val groups = plan?.let { p ->
            p.groups.mapNotNull { group ->
                if (group.rows.isEmpty()) return@mapNotNull null
                ImportGroupState(
                    title = when (group.kind) {
                        LibraryKind.Machine -> Strings.ProfileImport.GROUP_PRINTERS
                        LibraryKind.Filament -> Strings.ProfileImport.GROUP_FILAMENTS
                        else -> Strings.ProfileImport.GROUP_PRINTS
                    },
                    rows = group.rows.map { row(it, s) },
                )
            }
        }.orEmpty()
        val count = plan?.rows?.count { it.id in s.ticked && it.selectable } ?: 0
        val importing = s.phase == ImportPhase.Importing
        val subtitle = when {
            s.phase == ImportPhase.Reading -> Strings.ProfileImport.READING
            plan != null -> Strings.ProfileImport.fileSubtitle(plan.rows.size) + if (plan.unreadableFiles > 0) " · " + Strings.ProfileImport.filesUnreadable(plan.unreadableFiles) else ""
            else -> ""
        }
        return ProfileImportState.initial.copy(
            phase = s.phase,
            pages = pages,
            filePicker = s.filePicker,
            title = titleOf(s.phase),
            fileName = s.fileName,
            fileSubtitle = subtitle,
            groups = groups,
            skipped = plan?.skippedKeys?.takeIf { it.isNotEmpty() }?.let {
                ImportSkippedState(title = Strings.ProfileImport.skippedSettings(it.size), keys = it, expanded = s.skippedExpanded)
            },
            importCount = count,
            importLabel = if (importing) Strings.ProfileImport.IMPORTING else Strings.ProfileImport.importButton(count),
            importEnabled = count > 0 && !importing,
            cancelEnabled = !importing,
            doneTitle = s.doneTitle,
            doneMessage = s.doneMessage,
            errorTitle = s.errorTitle,
            errorMessage = s.errorMessage,
        )
    }

    private fun row(row: ImportRow, s: Internal): ImportRowState {
        val status = row.status
        val selectable = row.selectable
        val conflict = (status as? ImportStatus.Conflict)?.let {
            val replace = row.id in s.replace
            ImportConflictState(
                keepLabel = Strings.ProfileImport.KEEP_BOTH,
                replaceLabel = Strings.ProfileImport.REPLACE,
                replaceSelected = replace,
                note = if (replace) Strings.ProfileImport.overwrites(noun(row.kind)) else Strings.ProfileImport.adds(row.storedName),
            )
        }
        return ImportRowState(
            id = row.id,
            title = row.name,
            detail = detail(row),
            basedOn = row.parent?.takeIf { !row.libraryPrinter }?.let { Strings.ProfileImport.basedOn(it.name) },
            checked = selectable && row.id in s.ticked,
            enabled = selectable && s.phase == ImportPhase.Choosing,
            statusText = when (status) {
                is ImportStatus.AlreadyImported -> Strings.ProfileImport.ALREADY_IMPORTED
                is ImportStatus.AlreadyAdded -> Strings.ProfileImport.ALREADY_ADDED
                is ImportStatus.MissingParent -> Strings.ProfileImport.skippedBased(status.parent)
                else -> null
            },
            warning = status is ImportStatus.MissingParent,
            conflict = conflict,
        )
    }

    private fun noun(kind: LibraryKind) = when (kind) {
        LibraryKind.Machine -> Strings.ProfileImport.NOUN_PRINTER
        LibraryKind.Filament -> Strings.ProfileImport.NOUN_FILAMENT
        else -> Strings.ProfileImport.NOUN_PRINT
    }

    /** From the effective values. */
    private fun detail(row: ImportRow): String {
        if (row.libraryPrinter) return Strings.ProfileImport.FROM_LIBRARY
        val v = row.resolved
        if (v.isEmpty()) return ""
        val parts = when (row.kind) {
            LibraryKind.Machine -> {
                val bed = PrinterGeometry.bed(v)
                listOfNotNull(
                    PrinterGeometry.nozzle(v).takeIf { it.isNotEmpty() }?.let { Strings.ProfileImport.nozzle(it) },
                    if (v["printable_area"] != null) Strings.ProfileImport.bed(number(bed.width), number(bed.depth)) else null,
                )
            }
            LibraryKind.Filament -> listOfNotNull(
                v["filament_type"]?.firstValue()?.takeIf { it.isNotEmpty() },
                v["nozzle_temperature"]?.firstValue()?.takeIf { it.isNotEmpty() }?.let { Strings.ProfileImport.celsius(it) },
                listOf("hot_plate_temp", "textured_plate_temp", "cool_plate_temp", "eng_plate_temp")
                    .firstNotNullOfOrNull { key -> v[key]?.firstValue()?.takeIf { it.isNotEmpty() && it != "0" } }
                    ?.let { Strings.ProfileImport.bedTemp(it) },
            )
            else -> listOfNotNull(
                v["layer_height"]?.firstValue()?.toDoubleOrNull()?.let { Strings.ProfileImport.layers(twoDecimals(it)) },
            )
        }
        return parts.joinToString(" · ")
    }

    private fun number(value: Double): String {
        val rounded = (value * 10).roundToInt()
        return if (rounded % 10 == 0) (rounded / 10).toString() else "${rounded / 10}.${rounded % 10}"
    }

    private fun twoDecimals(value: Double): String {
        val hundredths = (value * 100).roundToInt()
        return "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
    }

    /** The view model is a process singleton; a screen going away must not stop it. */
    override fun close() = Unit

    private companion object {
        const val TAG = "ProfileImportViewModel"
    }
}
