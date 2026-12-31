package de.crysxd.pocketknife.feature.incoming

import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.app.AppViewModel
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.project.ModelZip
import de.crysxd.pocketknife.feature.project.ProjectsViewModel
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.core.Strings
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A file dropped on the window, copied into the app ([IncomingContentRouter.importDropped]). */
class DroppedFile internal constructor(internal val relativePath: String, internal val displayName: String, internal val kind: IncomingKind)

/**
 * Files the OS hands to the app. Platform code passes the raw source (Android content URI, iOS file
 * URL) to [onFileOffered]; the router copies it into `<filesDir>/incoming/<ms>-<uuid>/<name>` (never keeps the external URI), then
 * routes it by extension:
 * - model: no project open -> new project named after the file; project open -> [IncomingState.dialog] (Add / New project / Cancel);
 * - profile file: [IncomingState.profileImportRequest];
 * - anything else: a toast.
 *
 * One instance per process, owned by AppGraph; the hosts call [bind] / [bindEditor]. Offers that arrive before the hosts are bound
 * wait for them (cold start).
 */
class IncomingContentRouter(
    private val filesDir: String,
    /** Platform copy of a source to a local path. Blocking. */
    private val importFile: (source: String, destination: String) -> Unit,
    private val ioDispatcher: CoroutineDispatcher,
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val newId: () -> String = { kotlin.random.Random.nextLong(0, Long.MAX_VALUE).toString(36) },
    /** AC13: profile files that arrive within this long of each other (the OS hands several files over one by one) are one import. */
    private val profileBatchWindowMs: Long = 1000,
) : ViewModel() {

    private class Pending(val relativePath: String, val displayName: String)

    private val mutableState = MutableStateFlow(IncomingState())
    val state: StateFlow<IncomingState> = mutableState

    private var targets: IncomingTargets? = null
    private var viewModelTargets: ViewModelIncomingTargets? = null
    /** Models the dialog asks about: one opened file, or everything dropped together. */
    private var pendingModels: List<Pending> = emptyList()
    private val early = mutableListOf<Pending>()
    private val profileBatch = mutableListOf<Pending>()
    private var profileBatchJob: Job? = null
    private var toastCounter = 0
    private val root get() = "$filesDir/$INCOMING"

    init {
        scope.launch { withContext(ioDispatcher) { cleanupStale() } }
    }

    /** Hosts: the navigation and Projects view models of the app. */
    fun bind(app: AppViewModel, projects: ProjectsViewModel) {
        projects.bindNavigation(app.state)
        val bound = ViewModelIncomingTargets(app = app, projects = projects)
        viewModelTargets = bound
        bindTargets(bound)
    }

    /** Hosts: the editor view model while the editor exists, null otherwise. */
    fun bindEditor(editor: EditorViewModel?) {
        viewModelTargets?.editor = editor
    }

    fun bindTargets(targets: IncomingTargets) {
        this.targets = targets
        val waiting = early.toList()
        early.clear()
        waiting.forEach { route(received = it, kind = IncomingKind.Model) }
    }

    /** The Print sheet; receives `pocketknife://print-result` links from OctoApp. Set by AppGraph. */
    var printResultHandler: ((String) -> Unit)? = null

    /** A link the OS opened the app with. True = it was one of ours (`pocketknife://print-result?...`, handoff contract section 5). */
    fun onLinkOpened(url: String): Boolean {
        if (!url.startsWith("pocketknife://print-result")) {
            Napier.i(tag = TAG, message = "onLinkOpened: not ours, ignored")
            return false
        }
        Napier.i(tag = TAG, message = "onLinkOpened: print result link")
        printResultHandler?.invoke(url)
        return true
    }

    /** A file or content URI from the OS. Unsupported types are refused before anything is copied. */
    fun onFileOffered(source: String, displayName: String) {
        Napier.i(tag = TAG, message = "onFileOffered(displayName=$displayName)")
        val name = safeName(displayName)
        if (IncomingClassifier.classify(name) == IncomingKind.Unsupported) {
            Napier.i(tag = TAG, message = "File offered refused: unsupported type ($name)")
            showToast(Strings.Incoming.UNSUPPORTED)
            return
        }
        scope.launch {
            val relative = "$INCOMING/${now()}-${newId()}/$name"
            val copied = withContext(ioDispatcher) {
                runCatching {
                    Files.mkdirs("$filesDir/$relative".substringBeforeLast('/'))
                    importFile(source, "$filesDir/$relative")
                    classify(path = "$filesDir/$relative", displayName = name)
                }.onFailure {
                    Napier.w(tag = TAG, message = "Copying offered file $name failed", throwable = it)
                    Files.deleteRecursively("$filesDir/$relative".substringBeforeLast('/'))
                }.getOrNull()
            }
            if (copied != null) {
                Napier.i(tag = TAG, message = "onFileReceived(displayName=$name)")
                route(received = Pending(relativePath = relative, displayName = name), kind = copied)
            } else {
                onFileReceiveFailed(displayName = name)
            }
        }
    }

    /** The platform (or [onFileOffered]) copied the file to [relativePath] under the files dir. */
    fun onFileReceived(relativePath: String, displayName: String) {
        Napier.i(tag = TAG, message = "onFileReceived(displayName=$displayName)")
        route(received = Pending(relativePath = relativePath, displayName = displayName), kind = classify(path = "$filesDir/$relativePath", displayName = displayName))
    }

    /** Files can be dropped on the window now (mac spec AC15). */
    fun acceptsDrop(): Boolean = mutableState.value.dialog == null && targets?.acceptsDrop == true

    /**
     * Copies a dropped file into the app. Blocking and callable from any thread: the system takes the source away as soon as the drop's own
     * callback returns. Null = not one of our file types, or not readable.
     */
    fun importDropped(source: String, displayName: String): DroppedFile? {
        val name = safeName(displayName)
        if (IncomingClassifier.classify(name) == IncomingKind.Unsupported) return null
        val relative = "$INCOMING/${now()}-${newId()}/$name"
        return runCatching {
            Files.mkdirs("$filesDir/$relative".substringBeforeLast('/'))
            importFile(source, "$filesDir/$relative")
            DroppedFile(relativePath = relative, displayName = name, kind = classify(path = "$filesDir/$relative", displayName = name))
        }.onFailure {
            Napier.w(tag = TAG, message = "Copying dropped file $name failed", throwable = it)
            Files.deleteRecursively("$filesDir/$relative".substringBeforeLast('/'))
        }.getOrNull()
    }

    /**
     * One drop on the window: [files] came out of [importDropped], [offered] is how many were dropped. The models among them are one
     * import; on an open project they are added to it, with the dialog only when a 3MF is among them.
     */
    fun onFilesDropped(files: List<DroppedFile>, offered: Int) {
        Napier.i(tag = TAG, message = "onFilesDropped(files=${files.size}, offered=$offered)")
        if (files.size < offered) showToast(if (offered == 1) Strings.Incoming.UNSUPPORTED else Strings.Incoming.SOME_UNSUPPORTED)
        val (models, others) = files.sortedBy { it.displayName }.partition { it.kind == IncomingKind.Model }
        others.forEach { route(received = Pending(relativePath = it.relativePath, displayName = it.displayName), kind = it.kind) }
        val pending = models.map { Pending(relativePath = it.relativePath, displayName = it.displayName) }
        val current = targets
        when {
            pending.isEmpty() -> Unit
            current == null -> early += pending
            // A 3MF can be a project of its own: only then is there something to ask.
            current.editorOpen -> if (pending.any { it.displayName.endsWith(".3mf", ignoreCase = true) }) ask(pending) else addAll(pending)
            else -> startNew(pending)
        }
    }

    /** By extension; a `.zip` with STL / 3MF files inside is a model download (add-model AC10), any other ZIP a profile bundle. Blocking. */
    private fun classify(path: String, displayName: String): IncomingKind {
        val kind = IncomingClassifier.classify(displayName)
        val zip = displayName.substringAfterLast('.', "").equals("zip", ignoreCase = true)
        return if (kind == IncomingKind.Profile && zip && ModelZip.containsModels(path)) IncomingKind.Model else kind
    }

    private fun route(received: Pending, kind: IncomingKind) {
        val displayName = received.displayName
        val current = targets
        Napier.i(tag = TAG, message = "File received: $displayName classified as $kind (targets bound=${current != null}, editor open=${current?.editorOpen})")
        when (kind) {
            IncomingKind.Unsupported -> {
                discard(received)
                showToast(Strings.Incoming.UNSUPPORTED)
            }
            IncomingKind.Profile -> {
                profileBatch += received
                profileBatchJob?.cancel()
                profileBatchJob = scope.launch {
                    delay(profileBatchWindowMs)
                    flushProfileBatch()
                }
            }
            IncomingKind.Model -> when {
                current == null -> early += received
                current.editorOpen -> ask(listOf(received))
                else -> startNew(listOf(received))
            }
        }
    }

    fun onFileReceiveFailed(displayName: String) {
        Napier.w(tag = TAG, message = "onFileReceiveFailed(displayName=$displayName)")
        showToast(Strings.Incoming.receiveFailed(displayName))
    }

    fun onDialogAddClicked() {
        Napier.i(tag = TAG, message = "onDialogAddClicked")
        addAll(takePending())
    }

    fun onDialogNewProjectClicked() {
        Napier.i(tag = TAG, message = "onDialogNewProjectClicked")
        startNew(takePending())
    }

    /** Cancel (or dismissing the dialog): nothing is stored, the copy goes. */
    fun onDialogCancelled() {
        Napier.i(tag = TAG, message = "onDialogCancelled")
        takePending().forEach { discard(it) }
    }

    /** The import UI took the profile file; the copy goes. */
    fun onProfileImportConsumed() {
        Napier.i(tag = TAG, message = "onProfileImportConsumed")
        val paths = mutableState.value.profileImportRequests
        if (paths.isEmpty()) return
        mutableState.value = mutableState.value.copy(profileImportRequests = emptyList(), profileImportNames = emptyList())
        paths.forEach { discard(Pending(it, "")) }
    }

    /** The batch window closed: the files received so far (by name, so the order does not depend on the copy timing) are one request; an unanswered older one goes. */
    private fun flushProfileBatch() {
        if (profileBatch.isEmpty()) return
        val batch = profileBatch.sortedBy { it.displayName }
        profileBatch.clear()
        mutableState.value.profileImportRequests.forEach { discard(Pending(it, "")) }
        Napier.i(tag = TAG, message = "Profile import request: ${batch.size} files (${batch.joinToString { it.displayName }})")
        mutableState.value = mutableState.value.copy(
            profileImportRequests = batch.map { it.relativePath },
            profileImportNames = batch.map { it.displayName },
        )
    }

    /** A project is open in the editor (the import UI shows its result as a screen then, as a toast otherwise). */
    val editorOpen: Boolean get() = targets?.editorOpen == true

    /** Shows [message] in the app-level toast. */
    fun showMessage(message: String) = showToast(message)

    fun onToastExpired() {
        Napier.i(tag = TAG, message = "onToastExpired")
        mutableState.value = mutableState.value.copy(toast = null)
    }

    /** The router is a process singleton; a screen going away must not stop it. */
    override fun close() = Unit

    // ---- Internals -----------------------------------------------------------------------------

    /** Asks what to do with [models]; they replace the ones asked about before. */
    private fun ask(models: List<Pending>) {
        pendingModels.forEach { discard(it) }
        pendingModels = models
        mutableState.value = mutableState.value.copy(dialog = IncomingState.dialog(models.map { it.displayName }))
    }

    private fun takePending(): List<Pending> {
        val pending = pendingModels
        if (pending.isEmpty()) return pending
        pendingModels = emptyList()
        mutableState.value = mutableState.value.copy(dialog = null)
        return pending
    }

    /** Adds [models] to the open project one after the other: an import can stop at a sheet of its own (ZIP picker, filaments). */
    private fun addAll(models: List<Pending>) {
        val pending = models.firstOrNull() ?: return
        Napier.i(tag = TAG, message = "Incoming model: add to the open project (${pending.displayName}, ${models.size - 1} more)")
        val added = targets?.addToOpenProject(
            path = "$filesDir/${pending.relativePath}",
            displayName = pending.displayName,
            onFinished = {
                discard(pending)
                addAll(models.drop(1))
            },
        ) ?: false
        if (!added) {
            Napier.w(tag = TAG, message = "Adding to the open project not possible, starting a new project")
            startNew(models)
        }
    }

    /** The project of the first file is being opened: the other files follow once its editor is ready. */
    private fun addRest(models: List<Pending>) {
        if (models.isEmpty()) return
        scope.launch {
            val ready = withTimeoutOrNull(EDITOR_TIMEOUT_MS) { while (targets?.editorReady != true) delay(EDITOR_POLL_MS) }
            if (ready != null) addAll(models) else startNew(models) // the first file could not be read: the next one starts the project
        }
    }

    /** A new project from the first of [models]; the others are added to it. */
    private fun startNew(models: List<Pending>) {
        val pending = models.firstOrNull() ?: return
        Napier.i(tag = TAG, message = "Incoming model: new project (${pending.displayName}, ${models.size - 1} more)")
        val current = targets
        scope.launch {
            val started = current?.openNewProject(
                path = "$filesDir/${pending.relativePath}",
                displayName = pending.displayName,
                onFinished = {
                    discard(pending)
                    addRest(models.drop(1))
                },
            ) ?: false
            if (!started) {
                Napier.w(tag = TAG, message = "Could not open a new project for incoming ${pending.displayName}")
                models.forEach { discard(it) }
            }
        }
    }

    /** Deletes the copy (its folder) off the main thread. */
    private fun discard(pending: Pending) {
        val dir = "$filesDir/${pending.relativePath}".substringBeforeLast('/')
        if (!dir.startsWith(root)) return
        scope.launch { withContext(ioDispatcher) { Files.deleteRecursively(dir) } }
    }

    private fun showToast(message: String) {
        mutableState.value = mutableState.value.copy(toast = ToastState(message = message, actionLabel = null, id = ++toastCounter))
    }

    /** Leftovers of earlier runs (a crash, a never answered profile file) older than a day. The folder name starts with its creation time. */
    private fun cleanupStale() {
        val limit = now() - STALE_MS
        Files.list(root).forEach { entry ->
            val created = entry.substringAfterLast('/').substringBefore('-').toLongOrNull()
            if (created == null || created < limit) Files.deleteRecursively(entry)
        }
    }

    private fun safeName(displayName: String): String =
        displayName.substringAfterLast('/').substringAfterLast('\\').trim().ifBlank { "file" }

    private companion object {
        const val TAG = "IncomingContentRouter"
        const val INCOMING = "incoming"
        const val STALE_MS = 24 * 60 * 60 * 1000L
        const val EDITOR_TIMEOUT_MS = 15_000L
        const val EDITOR_POLL_MS = 100L
    }
}
