package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.BlockingLoaderState
import de.crysxd.pocketknife.core.DateFormatter
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.core.fileModifiedAt
import de.crysxd.pocketknife.engine.PlateArranger
import de.crysxd.pocketknife.engine.UnavailablePlateArranger
import de.crysxd.pocketknife.feature.arrange.MeshHull
import de.crysxd.pocketknife.feature.arrange.PlateArrangement
import de.crysxd.pocketknife.feature.arrange.PlateImport
import de.crysxd.pocketknife.settings.print.ObjectOverrides
import de.crysxd.pocketknife.profiles.PrinterGeometry
import de.crysxd.pocketknife.feature.editor.DialogState
import de.crysxd.pocketknife.feature.editor.ScratchProjectStore
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.app.AppState
import de.crysxd.pocketknife.feature.app.Screen
import de.crysxd.pocketknife.feature.pro.ProjectSaleBanner
import de.crysxd.pocketknife.feature.review.ReviewMoment
import de.crysxd.pocketknife.feature.review.ReviewPrompter
import de.crysxd.pocketknife.model.InvalidStlException
import de.crysxd.pocketknife.model.StlReader
import de.crysxd.pocketknife.profiles.ProjectProfiles
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Projects screen logic (projects spec AC1–AC16). UIs render [state] and call the `on…` intents. */
class ProjectsViewModel(
    private val repository: ProjectRepository,
    private val threeMf: ThreeMf,
    /** Resolves a project's profiles for the 3MF export config (AC13). */
    private val profiles: ProjectProfiles,
    private val preferences: Preferences,
    private val dateFormatter: DateFormatter,
    /** Platform copy of a picked file to a local path. Blocking. */
    private val importFile: (source: String, destination: String) -> Unit,
    /** Cache directory for temp imports and exported files. */
    private val workDir: String,
    private val ioDispatcher: CoroutineDispatcher,
    /** Legacy scratch project, migrated once on launch (AC2). */
    private val scratch: ScratchProjectStore,
    private val scratchDir: String,
    /** Places the objects of an imported 3MF (arrange-objects AC3). */
    private val arranger: PlateArranger = UnavailablePlateArranger,
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    /** Multi-filament 3MFs go to the editor, which asks "Match filaments" before importing (multi-color AC38). */
    private val pendingImports: PendingImportStore = PendingImportStore(),
    /** The sale card at the top of the list for Free and Trial users (pro spec AC28); null = never. */
    private val saleBanner: ProjectSaleBanner? = null,
    /** Store review prompt (store-review spec AC6): asked when the list becomes visible; null = never (tests). */
    private val review: ReviewPrompter? = null,
    /** `last-crash.txt`: written after a slice started, the app crashed and was not killed (stopped-while-slicing spec AC2). */
    private val crashFile: String? = null,
    /** False for later instances of the same process: a marker then belongs to a slice that may still run. */
    private val checkStoppedSlices: Boolean = true,
) : ViewModel() {

    private data class Internal(
        val loaded: Boolean = false,
        val summaries: List<ProjectSummary> = emptyList(),
        val query: String = "",
        val sortByName: Boolean = false,
        val importing: Boolean = false,
        /** What the blocking loader says while [importing]. */
        val loader: BlockingLoaderState? = null,
        val filePicker: Boolean = false,
        val zipPicker: ZipPicker? = null,
        val share: ShareState? = null,
        val renameTarget: String? = null,
        val renameText: String = "",
        val toast: ToastState? = null,
        val lastDeleted: String? = null,
        /** Ticked project ids; null = not selecting. */
        val selection: Set<String>? = null,
        val confirmDelete: Boolean = false,
        val dialog: DialogState? = null,
        /** The project whose slice the system stopped, while its dialog shows. */
        val stopped: StoppedProject? = null,
        val openEditor: OpenEditorEvent? = null,
        val openSettings: Int = 0,
        val requestReview: Boolean = false,
    )

    private data class StoppedProject(val id: String, val name: String)

    private var internal = Internal(sortByName = preferences.projectsSortByName)
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<ProjectsState> = mutableState

    private var counter = 0
    private var saleTicker: Job? = null

    /** The app is in the background: no sale timer (pro spec AC28). */
    private var inBackground = false

    /** Another screen (editor, App settings) is on top of the list: no sale timer. */
    private var covered = false
    private var navigationJob: Job? = null

    /** The list became visible and the review prompt has not been asked about yet (store-review spec AC6a). */
    private var listVisibleMoment = false
    private var navigationSeen = false
    private var wasCovered = false

    init {
        saleBanner?.let { banner ->
            scope.launch { banner.changes.collect { update { it } } }
        }
        scope.launch {
            withContext(ioDispatcher) {
                runCatching { repository.purgePending() }.onFailure { Napier.w(tag = TAG, message = "Purging deleted projects failed", throwable = it) }
                // A failure leaves the scratch folder untouched; retried next launch (AC2).
                val set = if (scratch.loadModel() != null) profiles.newProjectProfiles().getOrNull() else null
                runCatching { repository.migrateScratch(scratch = scratch, scratchDir = scratchDir, profiles = set ?: ProjectProfileSet()) }
                    .onFailure { Napier.w(tag = TAG, message = "Migrating the scratch project failed, retrying next launch", throwable = it) }
            }
            var stoppedCheckDue = checkStoppedSlices
            repository.changes.collect {
                val summaries = withContext(ioDispatcher) { repository.list() }
                Napier.d(tag = TAG, message = "Project list refreshed: ${summaries.size} projects")
                internal.selection?.let { ticked ->
                    val ids = summaries.map { it.id }.toSet()
                    internal = internal.copy(selection = if (ids.isEmpty()) null else ticked.intersect(ids))
                }
                val stopped = if (stoppedCheckDue) withContext(ioDispatcher) { findStoppedSlice(summaries) } else null
                stoppedCheckDue = false
                stopped?.let { Napier.i(tag = TAG, message = "Stopped slice dialog shown: ${it.id}") }
                update { it.copy(loaded = true, summaries = summaries, stopped = stopped ?: it.stopped) }
                checkReviewMoment()
            }
        }
    }

    /**
     * Stopped-while-slicing spec AC2 / AC4: takes every slice marker left by the previous run and returns the newest one the system
     * stopped. Call from IO.
     */
    private fun findStoppedSlice(summaries: List<ProjectSummary>): StoppedProject? = runCatching {
        val crashedAt = crashFile?.let { fileModifiedAt(it) }
        repository.sliceRunningMarkers()
            .onEach { (id, _) ->
                Napier.i(tag = TAG, message = "Slice marker found: $id")
                repository.clearSliceRunning(id)
            }
            .filter { (id, startedAt) ->
                val reason = when {
                    repository.isSlicingInterrupted(id) -> "interrupted in the background"
                    crashedAt != null && crashedAt > startedAt -> "the app crashed"
                    else -> null
                }
                reason?.let { Napier.i(tag = TAG, message = "Slice marker ignored, $it: $id") }
                reason == null
            }
            .sortedByDescending { (_, startedAt) -> startedAt }
            .firstNotNullOfOrNull { (id, _) ->
                summaries.find { it.id == id && it.status == ProjectStatus.Ok }?.let { StoppedProject(id = id, name = it.name) }
            }
    }.onFailure { Napier.w(tag = TAG, message = "Checking for stopped slices failed", throwable = it) }.getOrNull()

    // ---- Intents -------------------------------------------------------------------------------

    fun onSearchChanged(query: String) = update { it.copy(query = query) }

    /** Hosts (via the incoming router): follows the navigation so the sale countdown only ticks while the list is the top screen (AC28). */
    fun bindNavigation(navigation: StateFlow<AppState>) {
        navigationJob?.cancel()
        navigationJob = scope.launch {
            navigation.collect { app ->
                val nowCovered = app.top != Screen.Projects
                if (nowCovered != covered) {
                    covered = nowCovered
                    if (nowCovered) endSelection()
                    update { it }
                }
                if (!nowCovered && !listVisibleMoment && (!navigationSeen || wasCovered)) listVisibleMoment = true
                wasCovered = nowCovered
                navigationSeen = true
                checkReviewMoment()
            }
        }
    }

    /** Store review AC6a: the list is visible (app start, back from the editor, settings closed): asks the prompter once the list is loaded. */
    private fun checkReviewMoment() {
        if (review == null || !listVisibleMoment || !internal.loaded) return
        listVisibleMoment = false
        val busy = internal.filePicker || internal.zipPicker != null || internal.share != null || internal.renameTarget != null ||
            internal.toast != null || internal.dialog != null || internal.stopped != null || internal.importing || internal.openEditor != null || internal.requestReview
        if (review.tryFire(moment = ReviewMoment.ProjectList, busy = busy)) update { it.copy(requestReview = true) }
    }

    /** Store review AC7: the UI called the store's review API (or could not): the flag clears. */
    fun onReviewRequestHandled() {
        Napier.i(tag = TAG, message = "onReviewRequestHandled")
        update { it.copy(requestReview = false) }
    }

    /** The app went to the background: the sale countdown stops (AC28). */
    fun onAppBackgrounded() {
        Napier.i(tag = TAG, message = "onAppBackgrounded")
        inBackground = true
        armSaleTicker()
    }

    /** The app is back: the countdown catches up with one render and runs on (AC28). */
    fun onAppForegrounded() {
        Napier.i(tag = TAG, message = "onAppForegrounded")
        inBackground = false
        update { it }
    }

    /** AC28: tap on the sale card: the paywall with the sale plan preselected. */
    fun onSaleBannerClicked() {
        Napier.i(tag = TAG, message = "onSaleBannerClicked")
        saleBanner?.open()
    }

    /** AC28: X on the sale card: hidden for this sale for good. */
    fun onSaleBannerDismissed() {
        Napier.i(tag = TAG, message = "onSaleBannerDismissed")
        saleBanner?.dismiss()
    }

    /** AC6: Recent ↔ Name, persisted. */
    fun onSortClicked() {
        Napier.i(tag = TAG, message = "onSortClicked")
        val byName = !internal.sortByName
        preferences.projectsSortByName = byName
        update { it.copy(sortByName = byName) }
    }

    fun onCardClicked(id: String) {
        Napier.i(tag = TAG, message = "onCardClicked(id=$id)")
        val summary = internal.summaries.find { it.id == id } ?: return
        val selection = internal.selection
        if (selection != null) {
            update { it.copy(selection = if (id in selection) selection - id else selection + id) }
            return
        }
        if (summary.status != ProjectStatus.Ok) return
        openEditor(id)
    }

    /** AC27: "Select" next to the sort toggle. */
    fun onSelectClicked() {
        Napier.i(tag = TAG, message = "onSelectClicked")
        startSelection(emptySet())
    }

    /** AC27: long-press on a card starts with it ticked. While selecting it is ignored (the tap toggles). */
    fun onCardLongPressed(id: String) {
        Napier.i(tag = TAG, message = "onCardLongPressed(id=$id)")
        if (internal.selection == null) startSelection(setOf(id))
    }

    /** AC28: "Cancel" and Android back. */
    fun onSelectionCancelled() {
        Napier.i(tag = TAG, message = "onSelectionCancelled")
        endSelection()
    }

    /** AC28: ticks or unticks the visible cards; hidden ticks stay. */
    fun onSelectAllClicked() {
        Napier.i(tag = TAG, message = "onSelectAllClicked")
        val selection = internal.selection ?: return
        val visible = visibleSummaries(internal).map { it.id }.toSet()
        update { it.copy(selection = if (selection.containsAll(visible)) selection - visible else selection + visible) }
    }

    /** AC29. */
    fun onDeleteSelectedClicked() {
        Napier.i(tag = TAG, message = "onDeleteSelectedClicked")
        if (internal.selection.isNullOrEmpty()) return
        update { it.copy(confirmDelete = true) }
    }

    fun onDeleteSelectedDismissed() {
        Napier.i(tag = TAG, message = "onDeleteSelectedDismissed")
        update { it.copy(confirmDelete = false) }
    }

    /** AC30: removes the ticked projects for good. */
    fun onDeleteSelectedConfirmed() {
        Napier.i(tag = TAG, message = "onDeleteSelectedConfirmed")
        val ids = internal.selection
        if (!internal.confirmDelete || ids.isNullOrEmpty()) return
        update { it.copy(selection = null, confirmDelete = false) }
        scope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    ids.forEach(repository::markDeleted)
                    repository.purgePending()
                }
            }
            result.fold(
                onSuccess = {
                    ids.forEach(::forgetLastOpened)
                    Napier.i(tag = TAG, message = "Deleted ${ids.size} projects")
                    update { it.copy(toast = ToastState(message = Strings.projectsDeleted(ids.size), actionLabel = null, id = ++counter)) }
                },
                onFailure = { e -> Napier.e(tag = TAG, message = "Deleting ${ids.size} projects failed", throwable = e) },
            )
        }
    }

    private fun startSelection(selection: Set<String>) {
        // AC30: a single delete that still waits for Undo becomes final now.
        if (internal.lastDeleted != null) onToastExpired()
        update { it.copy(selection = selection, toast = null) }
    }

    private fun endSelection() {
        if (internal.selection != null) update { it.copy(selection = null, confirmDelete = false) }
    }

    /** Stopped-while-slicing spec AC5: opens the project like a card tap. */
    fun onStoppedDialogOpenClicked() {
        val stopped = internal.stopped ?: return
        Napier.i(tag = TAG, message = "onStoppedDialogOpenClicked(id=${stopped.id})")
        update { it.copy(stopped = null) }
        onCardClicked(stopped.id)
    }

    /** Stopped-while-slicing spec AC5: OK, back and outside tap. */
    fun onStoppedDialogDismissed() {
        Napier.i(tag = TAG, message = "onStoppedDialogDismissed")
        update { it.copy(stopped = null) }
    }

    fun onCardMenuAction(id: String, action: ProjectAction) {
        Napier.i(tag = TAG, message = "onCardMenuAction(id=$id, action=$action)")
        val summary = internal.summaries.find { it.id == id } ?: return
        when (action) {
            ProjectAction.Open -> onCardClicked(id)
            ProjectAction.Rename -> update { it.copy(renameTarget = id, renameText = summary.name) }
            ProjectAction.Duplicate -> duplicate(id)
            ProjectAction.Share, ProjectAction.Export -> share(summary)
            ProjectAction.Delete -> delete(summary)
            ProjectAction.Select -> startSelection(setOf(id))
        }
    }

    fun onRenameTextChanged(text: String) {
        if (internal.renameTarget != null) update { it.copy(renameText = text.take(MAX_PROJECT_NAME)) }
    }

    fun onRenameConfirmed() {
        Napier.i(tag = TAG, message = "onRenameConfirmed")
        val id = internal.renameTarget ?: return
        val name = internal.renameText.trim().take(MAX_PROJECT_NAME)
        if (name.isEmpty()) return
        update { it.copy(renameTarget = null) }
        scope.launch { withContext(ioDispatcher) { repository.rename(id = id, name = name) } }
    }

    fun onRenameDismissed() {
        Napier.i(tag = TAG, message = "onRenameDismissed")
        update { it.copy(renameTarget = null) }
    }

    /** AC13: restores the last deleted project. */
    fun onUndoClicked() {
        Napier.i(tag = TAG, message = "onUndoClicked")
        val id = internal.lastDeleted ?: return
        update { it.copy(toast = null, lastDeleted = null) }
        scope.launch { withContext(ioDispatcher) { repository.restore(id) } }
    }

    /** Toast timed out (≈4 s): files go for real. */
    fun onToastExpired() {
        Napier.i(tag = TAG, message = "onToastExpired")
        forgetLastOpened(internal.lastDeleted)
        update { it.copy(toast = null, lastDeleted = null) }
        scope.launch { withContext(ioDispatcher) { repository.purgePending() } }
    }

    fun onOpenFileClicked() {
        Napier.i(tag = TAG, message = "onOpenFileClicked")
        if (internal.importing) return
        update { it.copy(filePicker = true) }
    }

    fun onFilePickCancelled() {
        Napier.i(tag = TAG, message = "onFilePickCancelled")
        update { it.copy(filePicker = false) }
    }

    /** AC16: STL or 3MF → new project named after the file. [fileName] includes the extension. [onFinished]: the import ended (success or failure), the source is no longer needed. */
    fun onFilePicked(source: String, fileName: String) = onFilePicked(source = source, fileName = fileName, onFinished = {})

    /** Same, [onFinished] runs when the import ended (success, failure or the ZIP picker was cancelled): the source is no longer needed (feature/incoming). */
    fun onFilePicked(source: String, fileName: String, onFinished: () -> Unit) {
        endSelection()
        Napier.i(tag = TAG, message = "Import started: $fileName")
        // A file arriving while the ZIP picker is open replaces it (the copy would overwrite its temp file).
        releasePendingZip()
        update { it.copy(filePicker = false, importing = true, zipPicker = null, loader = BlockingLoaderState.opening(fileName)) }
        val temp = "$workDir/import-projects.${fileName.substringAfterLast('.', "stl").lowercase()}"
        scope.launch {
            val isZip = fileName.substringAfterLast('.', "").lowercase() == "zip"
            val prepared = withContext(ioDispatcher) {
                try {
                    Files.mkdirs(workDir)
                    importFile(source, temp)
                    Result.success(if (isZip) ModelZip.list(temp) else null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Files.delete(temp)
                    Result.failure(e)
                }
            }
            val listing = prepared.getOrElse { e ->
                importFailed(fileName = fileName, e = e)
                onFinished()
                return@launch
            }
            if (listing != null && listing.size >= 2) {
                Napier.i(tag = TAG, message = "ZIP picker opened: ${listing.size} models")
                pendingZip = PendingZip(fileName = fileName, temp = temp, onFinished = onFinished)
                update { it.copy(zipPicker = ZipPicker.open(zipName = fileName, entries = listing)) }
            } else {
                runImport(fileName = fileName, temp = temp, selectedEntries = null, onFinished = onFinished)
            }
        }
    }

    /** Zip-picker AC5. */
    fun onZipEntryToggled(id: String) {
        Napier.i(tag = TAG, message = "onZipEntryToggled")
        update { s -> s.copy(zipPicker = s.zipPicker?.toggled(id)) }
    }

    /** Zip-picker AC6. */
    fun onZipFolderExpandToggled(id: String) {
        Napier.i(tag = TAG, message = "onZipFolderExpandToggled")
        update { s -> s.copy(zipPicker = s.zipPicker?.expandToggled(id)) }
    }

    /** Zip-picker AC7. */
    fun onZipSelectAllToggled() {
        Napier.i(tag = TAG, message = "onZipSelectAllToggled")
        update { s -> s.copy(zipPicker = s.zipPicker?.selectAllToggled()) }
    }

    /** Zip-picker AC9: a new project from the checked models; the sheet closes, the importing indicator stays until the import ended. */
    fun onZipImportClicked() {
        val picker = internal.zipPicker ?: return
        val pending = pendingZip ?: return
        Napier.i(tag = TAG, message = "onZipImportClicked(selected=${picker.selectedCount()})")
        if (!picker.render().importEnabled) return
        pendingZip = null
        update { it.copy(zipPicker = null) }
        scope.launch {
            runImport(fileName = pending.fileName, temp = pending.temp, selectedEntries = picker.selectedPaths(), onFinished = pending.onFinished)
        }
    }

    /** Zip-picker AC10: Cancel, swipe down, back, tap outside. Nothing is imported, the copy is deleted. */
    fun onZipPickerDismissed() {
        Napier.i(tag = TAG, message = "onZipPickerDismissed")
        if (internal.zipPicker == null) return
        releasePendingZip()
        update { it.copy(zipPicker = null, importing = false) }
    }

    private var pendingZip: PendingZip? = null

    /** Deletes the copy of a ZIP that waits in the picker and releases its source (feature/incoming). */
    private fun releasePendingZip() {
        val pending = pendingZip ?: return
        pendingZip = null
        Files.delete(pending.temp)
        pending.onFinished()
    }

    private fun importFailed(fileName: String, e: Throwable) {
        Napier.w(tag = TAG, message = "Import of $fileName failed (${e::class.simpleName}: ${e.message})", throwable = e)
        update { it.copy(importing = false, dialog = dialog(Strings.importFailedTitle(fileName), importFailureMessage(e))) }
    }

    /** Creates a project from [selectedEntries] (ZIP; null = all) of the copied [temp] (deleted at the end). */
    private suspend fun runImport(fileName: String, temp: String, selectedEntries: List<String>?, onFinished: () -> Unit) {
        val result = withContext(ioDispatcher) {
            val outDir = "$workDir/import-projects-models"
            try {
                val name = fileName.substringBeforeLast('.').ifBlank { fileName }
                val loaded = ModelFileLoader(threeMf).load(path = temp, fileName = fileName, scratch = outDir, selectedEntries = selectedEntries)
                if (loaded.usedFilaments.size > 1) {
                    // AC38: the file keeps its own copy; the editor imports it after "Match filaments" (nothing is created before).
                    val handOver = "$workDir/pending-import.3mf"
                    Files.move(from = temp, to = handOver)
                    pendingImports.put(PendingImport(path = handOver, fileName = fileName))
                    return@withContext Result.success<ProjectFile?>(null)
                }
                val objects = loaded.objects
                // The new project gets the active printer + last used profiles (names too), like one created in the editor.
                val set = profiles.newProjectProfilesWithToolSlots().getOrNull() ?: ProjectProfileSet()
                val created = repository.create(name = name, objects = objects, profiles = set, plateNames = loaded.plateNames, plateSettings = loaded.plateSettings)
                // STL / ZIP objects stay unplaced: the editor places them when it opens the project.
                Result.success<ProjectFile?>(if (loaded.keepFileTransforms) placeFileObjects(project = created, objects = objects) else created)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                Files.delete(temp)
                Files.deleteRecursively(outDir)
            }
        }
        result.fold(
            onSuccess = { project ->
                if (project == null) {
                    Napier.i(tag = TAG, message = "Import of $fileName goes to the editor (several filaments)")
                    update { it.copy(importing = false) }
                    openEditor(null)
                    return@fold
                }
                Napier.i(tag = TAG, message = "Import done: $fileName -> project ${project.id} (${project.objects.size} objects)")
                update { it.copy(importing = false) }
                openEditor(project.id)
            },
            onFailure = { e -> importFailed(fileName = fileName, e = e) },
        )
        onFinished()
    }

    /** arrange-objects AC3: a 3MF keeps the file's positions when all objects fit without overlap, otherwise they are arranged. Failures keep the file positions. */
    private suspend fun placeFileObjects(project: ProjectFile, objects: List<NewObject>): ProjectFile = try {
        val resolved = profiles.resolve(project = project, snapshots = repository.loadSnapshots(project.id)).getOrNull()
        if (resolved == null) {
            project
        } else {
            val hulls = project.allObjects.associate { it.meshFile to MeshHull.load(repository.meshPath(id = project.id, obj = it)) }
            val placer = PlateImport(PlateArrangement(arranger))
            val bed = PrinterGeometry.bed(resolved.printer)
            // Every plate of the file is placed on its own (multi-plate AC23); the plates hold their objects in file order.
            val count = project.plates.size
            val plates = project.plates.mapIndexed { i, plate ->
                if (plate.objects.isEmpty()) return@mapIndexed plate
                val transforms = objects.filter { it.plate.coerceIn(0, count - 1) == i }.map { it.transform }
                plate.copy(objects = placer.place(existing = emptyList(), added = plate.objects, fileTransforms = transforms, bed = bed, hulls = hulls).objects)
            }
            repository.save(project.copy(plates = plates))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Napier.w(tag = TAG, message = "Placing imported objects failed, keeping file positions", throwable = e)
        project
    }

    /** Debug builds only (PK_DEBUG `openLast`): opens the project that was open last, so a device run needs no new project. */
    fun debugOpenLastProject() {
        Napier.i(tag = TAG, message = "debugOpenLastProject")
        val id = preferences.lastOpenedProjectId ?: return
        openEditor(id)
    }

    /** AC15: empty, unsaved project; nothing is written until the first import. */
    fun onNewProjectClicked() {
        Napier.i(tag = TAG, message = "onNewProjectClicked")
        openEditor(null)
    }

    fun onShareDismissed() {
        Napier.i(tag = TAG, message = "onShareDismissed")
        update { it.copy(share = null) }
    }

    fun onDialogDismissed() {
        Napier.i(tag = TAG, message = "onDialogDismissed")
        update { it.copy(dialog = null) }
    }

    fun onEditorOpened() {
        Napier.i(tag = TAG, message = "onEditorOpened")
        update { it.copy(openEditor = null) }
    }

    /** The UI forwarded the gear tap to navigation. */
    fun onSettingsOpened() {
        Napier.i(tag = TAG, message = "onSettingsOpened")
        update { it.copy(openSettings = 0) }
    }

    /** Gear button (App settings AC1): the UI opens the settings screen. */
    fun onSettingsClicked() {
        Napier.i(tag = TAG, message = "onSettingsClicked")
        update { it.copy(openSettings = ++counter) }
    }

    override fun close() {
        releasePendingZip()
        // AC13: files go when the screen goes away.
        forgetLastOpened(internal.lastDeleted)
        runCatching { repository.purgePending() }.onFailure { Napier.w(tag = TAG, message = "Purging deleted projects failed", throwable = it) }
        super.close()
    }

    /** Bug reports AC4: a project deleted for good is no longer "the last opened project". */
    private fun forgetLastOpened(deletedId: String?) {
        if (deletedId != null && preferences.lastOpenedProjectId == deletedId) preferences.lastOpenedProjectId = null
    }

    // ---- Internals -----------------------------------------------------------------------------

    private fun openEditor(id: String?) {
        update { it.copy(openEditor = OpenEditorEvent(projectId = id, counter = ++counter)) }
    }

    private fun duplicate(id: String) {
        scope.launch {
            // Loader only when it takes noticeably long (spec edge case, > 200 ms).
            var loader = false
            val loaderJob = launch {
                delay(LOADER_DELAY_MS)
                loader = true
                update { it.copy(importing = true, loader = BlockingLoaderState.duplicating) }
            }
            val copy = withContext(ioDispatcher) { runCatching { repository.duplicate(id) } }
            loaderJob.cancel()
            if (loader) update { it.copy(importing = false) }
            if (copy.isFailure) {
                Napier.w(tag = TAG, message = "Duplicating project $id failed", throwable = copy.exceptionOrNull())
                update { it.copy(dialog = dialog(Strings.DUPLICATE_FAILED_TITLE, copy.exceptionOrNull()?.message.orEmpty())) }
            }
        }
    }

    private fun delete(summary: ProjectSummary) {
        Napier.i(tag = TAG, message = "Deleting project ${summary.id} (status ${summary.status})")
        scope.launch {
            withContext(ioDispatcher) { repository.markDeleted(summary.id) }
            val name = if (summary.status == ProjectStatus.Ok) summary.name else Strings.DAMAGED_PROJECT
            update { it.copy(lastDeleted = summary.id, toast = ToastState(message = Strings.deleted(name), actionLabel = Strings.UNDO, id = ++counter)) }
        }
    }

    /** AC12: blocking loader while exporting, then the share sheet. */
    private fun share(summary: ProjectSummary) {
        if (summary.objectCount == 0) return
        update { it.copy(importing = true, loader = BlockingLoaderState.export3mf) }
        scope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val project = repository.load(summary.id) ?: error("unreadable")
                    export3mf(repository = repository, threeMf = threeMf, profiles = profiles, project = project, dir = "$workDir/share")
                }
            }
            result.fold(
                onSuccess = { share ->
                    Napier.i(tag = TAG, message = "3MF exported for project ${summary.id}")
                    update { it.copy(importing = false, share = share) }
                },
                onFailure = { e ->
                    Napier.w(tag = TAG, message = "3MF export of project ${summary.id} failed", throwable = e)
                    update { it.copy(importing = false, dialog = dialog(Strings.EXPORT_FAILED_TITLE, Strings.EXPORT_FAILED_MESSAGE)) }
                },
            )
        }
    }

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        mutableState.value = render(internal)
        armSaleTicker()
    }

    /** AC28: the card's countdown ticks (and the card leaves at the sale's end) only while the card is up. */
    private fun armSaleTicker() {
        saleTicker?.cancel()
        saleTicker = null
        if (inBackground || covered) return
        val tick = saleBanner?.current()?.tickMs ?: return
        saleTicker = scope.launch {
            delay(tick)
            update { it }
        }
    }

    private fun dialog(title: String, message: String) = DialogState(title = title, message = message, button = Strings.OK)

    // ---- Rendering -----------------------------------------------------------------------------

    private fun visibleSummaries(s: Internal): List<ProjectSummary> {
        val query = s.query.trim().lowercase()
        return s.summaries.filter { summary ->
            query.isEmpty() || summary.status != ProjectStatus.Ok ||
                summary.name.lowercase().contains(query) || summary.printerName.lowercase().contains(query)
        }
    }

    private fun render(s: Internal): ProjectsState {
        val visible = visibleSummaries(s)
        val sorted = if (s.sortByName) {
            visible.sortedWith(compareBy<ProjectSummary> { it.name.lowercase() }.thenByDescending { it.modifiedAt })
        } else {
            visible.sortedByDescending { it.modifiedAt }
        }
        val empty = s.loaded && sorted.isEmpty()
        val none = s.summaries.isEmpty()
        val selection = s.selection
        return ProjectsState(
            title = when {
                selection == null -> Strings.PROJECTS_TITLE
                selection.isEmpty() -> Strings.SELECT_PROJECTS_TITLE
                else -> Strings.selectedCount(selection.size)
            },
            selectLabel = Strings.SELECT.takeIf { !none && selection == null },
            selection = selection?.let {
                ProjectSelectionState(
                    cancelLabel = Strings.CANCEL,
                    selectAllLabel = if (sorted.isNotEmpty() && sorted.all { p -> p.id in it }) Strings.DESELECT_ALL else Strings.SELECT_ALL,
                    deleteLabel = Strings.deleteProjects(it.size),
                    deleteEnabled = it.isNotEmpty(),
                )
            },
            confirmDelete = selection?.takeIf { s.confirmDelete && it.isNotEmpty() }?.let { ids ->
                val names = s.summaries.filter { it.id in ids }.sortedByDescending { it.modifiedAt }
                    .map { if (it.status == ProjectStatus.Damaged) Strings.DAMAGED_PROJECT else it.name }
                ConfirmDeleteState(
                    title = Strings.deleteProjectsQuestion(ids.size),
                    message = Strings.deleteProjectsMessage(names),
                    confirmLabel = Strings.MENU_DELETE,
                    cancelLabel = Strings.CANCEL,
                )
            },
            searchQuery = s.query,
            searchPlaceholder = Strings.SEARCH_PLACEHOLDER,
            searchVisible = !none,
            countLabel = Strings.projectCount(sorted.size),
            sortLabel = if (s.sortByName) Strings.SORT_BY_NAME else Strings.SORT_BY_RECENT,
            sortVisible = !none,
            cards = sorted.map { card(it).copy(selected = selection?.contains(it.id)) },
            emptyTitle = if (empty && none) Strings.PROJECTS_EMPTY_TITLE else if (empty) Strings.PROJECTS_NO_MATCH else null,
            emptyMessage = if (empty && none) Strings.PROJECTS_EMPTY_MESSAGE else null,
            openFileLabel = Strings.OPEN_FILE,
            newProjectLabel = Strings.NEW_PROJECT,
            blockingLoader = if (s.importing && s.zipPicker == null) s.loader else if (s.filePicker) BlockingLoaderState.filePicker else null,
            filePicker = s.filePicker,
            zipPicker = s.zipPicker?.render(),
            share = s.share,
            renameDialog = s.renameTarget?.let {
                RenameDialogState(
                    title = Strings.RENAME_TITLE,
                    text = s.renameText,
                    saveEnabled = s.renameText.isNotBlank(),
                    saveLabel = Strings.SAVE,
                    cancelLabel = Strings.CANCEL,
                )
            },
            toast = s.toast,
            dialog = s.dialog,
            stoppedDialog = s.stopped?.let {
                StoppedWhileSlicingDialog(
                    title = Strings.StoppedWhileSlicing.TITLE,
                    message = Strings.StoppedWhileSlicing.message(it.name),
                    openLabel = Strings.StoppedWhileSlicing.OPEN,
                    okLabel = Strings.StoppedWhileSlicing.OK,
                )
            },
            openEditor = s.openEditor,
            openSettings = s.openSettings,
            requestReview = s.requestReview,
            settingsLabel = Strings.AppSettings.TITLE,
            settingsIconPath = SETTINGS_ICON,
            saleBanner = saleBanner?.current()?.state.takeIf { selection == null },
        )
    }

    private fun card(summary: ProjectSummary): ProjectCardState {
        val deleteOnly = listOf(
            MenuItemState(ProjectAction.Select, Strings.SELECT, enabled = true, destructive = false),
            MenuItemState(ProjectAction.Delete, Strings.MENU_DELETE, enabled = true, destructive = true),
        )
        return when (summary.status) {
            ProjectStatus.Damaged -> ProjectCardState(
                id = summary.id, name = Strings.DAMAGED_PROJECT, date = "", meta = "", filamentColors = emptyList(),
                thumbnailPath = null, thumbnailVersion = 0, openEnabled = false, menuAccessibilityLabel = Strings.cardOptions(Strings.DAMAGED_PROJECT), menu = deleteOnly,
            )
            ProjectStatus.TooNew -> ProjectCardState(
                id = summary.id, name = summary.name, date = formatDate(summary.modifiedAt), meta = Strings.PROJECT_TOO_NEW,
                filamentColors = emptyList(), thumbnailPath = summary.thumbnailPath, thumbnailVersion = summary.thumbnailVersion, openEnabled = false, menuAccessibilityLabel = Strings.cardOptions(summary.name), menu = deleteOnly,
            )
            ProjectStatus.Ok -> ProjectCardState(
                id = summary.id,
                name = summary.name,
                date = formatDate(summary.modifiedAt),
                meta = Strings.projectMeta(printer = summary.printerName, models = summary.objectCount),
                filamentColors = summary.filamentColors,
                thumbnailPath = summary.thumbnailPath,
                thumbnailVersion = summary.thumbnailVersion,
                openEnabled = true,
                menuAccessibilityLabel = Strings.cardOptions(summary.name),
                menu = listOf(
                    MenuItemState(ProjectAction.Open, Strings.MENU_OPEN, enabled = true, destructive = false),
                    MenuItemState(ProjectAction.Rename, Strings.MENU_RENAME, enabled = true, destructive = false),
                    MenuItemState(ProjectAction.Select, Strings.SELECT, enabled = true, destructive = false),
                    MenuItemState(ProjectAction.Duplicate, Strings.MENU_DUPLICATE, enabled = true, destructive = false),
                    MenuItemState(ProjectAction.Share, Strings.MENU_EXPORT_3MF, enabled = summary.objectCount > 0, destructive = false),
                    MenuItemState(ProjectAction.Delete, Strings.MENU_DELETE, enabled = true, destructive = true),
                ),
            )
        }
    }

    /** AC5: "Today, 14:20" / "Yesterday" / "9 Nov" / "9 Nov 2025". */
    private fun formatDate(epochMs: Long): String {
        val nowMs = now()
        val dayDiff = dateFormatter.localDay(nowMs) - dateFormatter.localDay(epochMs)
        return when {
            dayDiff == 0L -> Strings.todayAt(dateFormatter.formatTime(epochMs))
            dayDiff == 1L -> Strings.YESTERDAY
            else -> dateFormatter.formatDate(epochMs, withYear = dateFormatter.localYear(epochMs) != dateFormatter.localYear(nowMs))
        }
    }

    private companion object {
        const val TAG = "ProjectsViewModel"
    }
}

private const val LOADER_DELAY_MS = 200L

/** Writes `<name>.3mf` into [dir] (cleared first) with the project's resolved printer / filament / print config (AC13). Call from IO. */
internal suspend fun export3mf(
    repository: ProjectRepository,
    threeMf: ThreeMf,
    profiles: ProjectProfiles,
    project: ProjectFile,
    dir: String,
): ShareState {
    val resolved = profiles.resolve(project = project, snapshots = repository.loadSnapshots(project.id)).getOrThrow()
    val assembled = profiles.assemble(resolved, slotColors = project.slotColors, flush = project.flush, plateType = project.plateType).getOrThrow()
    Files.deleteRecursively(dir)
    Files.mkdirs(dir)
    val fileName = "${project.name.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().ifBlank { Strings.APP_NAME }}.3mf"
    val path = "$dir/$fileName"
    // Transforms are in bed coordinates; the 3MF carries the printer's own (origin + bed coordinates).
    val bed = PrinterGeometry.bed(resolved.printer)
    val slotCount = resolved.filaments.size.coerceAtLeast(1)
    threeMf.export(
        objects = project.plates.flatMapIndexed { plateIndex, plate ->
            plate.objects.map {
                val p = it.transform.position
                ExportObject(
                    name = it.name,
                    meshPath = repository.meshPath(project.id, it),
                    transform = it.transform.copy(position = listOf(p[0] + bed.originX, p[1] + bed.originY, p[2])),
                    overrides = ObjectOverrides.pruned(it.overrides),
                    cloneGroup = it.cloneGroup,
                    plate = plateIndex,
                    // AC24: painted objects carry their paint files; a painted multi-part object goes out as its parts (paint is per part mesh).
                    supportPaint = it.supportPaint.takeIf { _ -> it.parts.isEmpty() }?.let { f -> repository.filePath(project.id, f) },
                    seamPaint = it.seamPaint.takeIf { _ -> it.parts.isEmpty() }?.let { f -> repository.filePath(project.id, f) },
                    colorPaint = it.colorPaint.takeIf { _ -> it.parts.isEmpty() }?.let { f -> repository.filePath(project.id, f) },
                    parts = if (it.parts.isNotEmpty() && it.hasPaint) {
                        it.parts.map { part ->
                            ExportPart(
                                name = part.name,
                                meshPath = repository.partPath(project.id, part),
                                filament = part.filamentSlot.coerceIn(0, slotCount - 1) + 1,
                                supportPaint = part.supportPaint?.let { f -> repository.filePath(project.id, f) },
                                seamPaint = part.seamPaint?.let { f -> repository.filePath(project.id, f) },
                                colorPaint = part.colorPaint?.let { f -> repository.filePath(project.id, f) },
                            )
                        }
                    } else {
                        emptyList()
                    },
                )
            }
        },
        configPath = assembled.path,
        outPath = path,
        // AC24: all plates with their names (default "Plate N" names go out unnamed, a single plate as before).
        plateNames = if (project.plates.size > 1) project.plates.mapIndexed { i, plate -> plate.name.takeIf { it != Strings.Plates.defaultName(i + 1) }.orEmpty() } else emptyList(),
        // AC38: a single plate with settings is written as one plate too (settings live in the plate metadata).
        plateSettings = project.plates.map { it.settings },
    )
    return ShareState(path = path, fileName = fileName, mimeType = "model/3mf")
}

/** Lucide "settings" (ISC), the gear of the Projects header. */
private const val SETTINGS_ICON = "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z"
