package de.crysxd.pocketknife.profiles.store

import de.crysxd.pocketknife.profiles.ProfileRef
import de.crysxd.pocketknife.profiles.importer.ImportPlanner
import de.crysxd.pocketknife.profiles.library.Library
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.random.Random

internal inline fun <T> resultOf(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

/**
 * Logic shared by the three repositories (profiles.md state contract §3). Every operation runs under one mutex on
 * the IO dispatcher; the first one loads the store and applies the AC8 library refresh. Writes return `Result`, a failed write leaves
 * the in-memory state as it was. Library values for AC7 / AC8 come from `baseSnapshot`, so editing works while the library is unavailable.
 *
 * @param autoActivate printers: the first profile becomes active and deleting the active one picks the next. Filament / print: the
 * active id is the one last used ([markUsed]) and deleting it clears it.
 */
internal class ProfileRepositoryCore(
    val kind: LibraryKind,
    private val store: ProfileStore,
    val library: Library,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long,
    private val autoActivate: Boolean,
    private val readActive: () -> String?,
    private val writeActive: (String?) -> Unit,
    /** Seed of a custom profile of this kind; process seeds depend on the active printer. */
    private val seedRef: suspend () -> LibraryRef,
    private val customName: String,
) {
    private val acceptsPresetRef: Boolean get() = kind != LibraryKind.Machine
    private val mutex = Mutex()
    private val missing = HashSet<String>()
    private val mutableProfiles = MutableStateFlow<List<ProfileSummary>>(emptyList())
    private val mutableActiveId = MutableStateFlow<String?>(null)
    val profiles: StateFlow<List<ProfileSummary>> = mutableProfiles
    val activeId: StateFlow<String?> = mutableActiveId

    /** Loads the store (idempotent). Other operations do it themselves. */
    suspend fun load(): Result<Unit> = op("load") { }

    suspend fun createFromLibrary(ref: LibraryRef, defaultPlate: String?): Result<ProfileSummary> = op("createFromLibrary") {
        require(ref.kind == kind) { "expected a $kind preset, got ${ref.kind}" }
        val file = ProfileFile(
            id = newId(),
            name = if (kind == LibraryKind.Machine) NameRules.forLibraryPrinter(ref.name, takenNames()) else NameRules.unique(ref.name, takenNames()),
            base = ref,
            defaultPlate = defaultPlate,
            baseSnapshot = flatten(ref),
            libraryVersion = library.manifest().getOrThrow().version,
            createdAt = clock(),
        )
        add(file)
    }

    /** [seed] / [name] / [patch]: a custom profile from another preset, with its own default name and values laid over the seed (filament types). */
    suspend fun createCustom(
        defaultPlate: String?,
        nozzle: String?,
        seed: LibraryRef? = null,
        name: String? = null,
        patch: Map<String, String> = emptyMap(),
    ): Result<ProfileSummary> = op {
        val file = ProfileFile(
            id = newId(),
            name = NameRules.unique(name ?: customName, takenNames()),
            defaultPlate = defaultPlate,
            nozzle = nozzle,
            values = flatten(seed ?: seedRef()) + patch,
            createdAt = clock(),
        )
        add(file)
    }

    /**
     * A custom profile with the full config [values] (the snapshot of a project's profile that was deleted, "Project only" Save): [name] is made
     * unique. Never becomes the active one by itself.
     */
    suspend fun createFromValues(name: String, values: Map<String, String>, defaultPlate: String?, nozzle: String?): Result<ProfileSummary> = op("createFromValues") {
        val file = ProfileFile(
            id = newId(),
            name = NameRules.unique(name.trim().ifEmpty { customName }, takenNames()),
            defaultPlate = defaultPlate,
            nozzle = nozzle,
            values = values,
            createdAt = clock(),
        )
        add(withPlate(file), activate = false)
    }

    suspend fun update(id: String, change: ProfileChange): Result<ProfileSummary> = op("update") {
        val file = profile(id)
        val name = change.name?.trim()
        require(name == null || name.isNotEmpty()) { "profile name must not be empty" }
        var next = file.copy(
            name = name ?: file.name,
            defaultPlate = if (kind == LibraryKind.Machine) change.defaultPlate ?: file.defaultPlate else file.defaultPlate,
            nozzle = if (file.isCustom && kind == LibraryKind.Machine) change.nozzle ?: file.nozzle else file.nozzle,
        )
        next = if (file.isCustom) {
            // A custom printer's nozzle is also its `nozzle_diameter` value (the engine reads the value, the list the field).
            val nozzleValue = if (kind == LibraryKind.Machine && change.nozzle != null) mapOf(NOZZLE_KEY to change.nozzle) else emptyMap()
            next.copy(values = file.values.orEmpty() + nozzleValue + change.setValues)
        } else {
            val rebased = change.base?.takeIf { it != file.base }
            if (rebased != null) {
                require(rebased.kind == kind) { "expected a $kind preset, got ${rebased.kind}" }
                next = next.copy(
                    base = rebased,
                    baseSnapshot = flatten(rebased),
                    libraryVersion = library.manifest().getOrThrow().version,
                )
                missing -= id
            }
            val merged = (file.overrides + change.setValues) - change.resetKeys
            next.copy(overrides = dropEqualToLibrary(merged, next.baseSnapshot.orEmpty()))
        }
        replace(next)
    }

    suspend fun duplicate(id: String, beforePublish: (copyId: String) -> Unit = {}): Result<ProfileSummary> = op("duplicate") {
        val file = profile(id)
        val copy = file.copy(id = newId(), name = NameRules.copyOf(file.name, takenNames()), createdAt = clock())
        if (id in missing) missing += copy.id
        beforePublish(copy.id)
        add(copy, activate = false)
    }

    /** Library based: clears the overrides. Custom: restores the seed values. Name, plate and nozzle stay. */
    suspend fun resetToLibrary(id: String): Result<ProfileSummary> = op("resetToLibrary") {
        val file = profile(id)
        replace(if (file.isCustom) file.copy(values = flatten(seedRef())) else file.copy(overrides = emptyMap()))
    }

    suspend fun delete(id: String): Result<Unit> = op("delete") { remove(id) }

    /** App settings AC9: removes every profile (one by one, no rollback: a failure leaves the rest), then clears the active / last used id. Returns how many were removed. */
    suspend fun deleteAll(): Result<Int> = op("deleteAll") {
        val ids = store.files.value.map { it.id }
        for (id in ids) remove(id)
        applyActive(null)
        ids.size
    }

    /** App settings AC7: every stored profile (library based and custom) as it is on disk, for the profile exporter. */
    internal suspend fun files(): Result<List<ProfileFile>> = op("files") { store.files.value }

    /** [delete] that hands back the removed file for [restore] (undo of a delete, filaments AC5). */
    suspend fun deleteKeeping(id: String): Result<ProfileFile> = op("deleteKeeping") { remove(id) }

    /** The stored file of [id] as it is now, for [overwrite] (undo of a nozzle switch). */
    suspend fun snapshotOf(id: String): Result<ProfileFile> = op("snapshotOf") { profile(id) }

    /** Writes [file] back over the profile with the same id, exactly as it was (base, snapshot, overrides, plate, nozzle). */
    suspend fun overwrite(file: ProfileFile): Result<ProfileSummary> = op("overwrite") {
        profile(file.id)
        missing -= file.id
        replace(file)
    }

    /** Puts a deleted file back with its id and `createdAt`, so it returns to its old position. Does not touch the active id. */
    suspend fun restore(file: ProfileFile): Result<ProfileSummary> = op("restore") {
        require(store.get(file.id) == null) { "profile ${file.id} exists" }
        // A custom profile created while the undo toast was up may hold the name now; library based names are fixed by the preset.
        add(if (file.base == null) file.copy(name = NameRules.unique(file.name, takenNames())) else file, activate = false)
    }

    /** Custom copy of [id] (library based or custom): the resolved values become the full set, the name is "<name> copy". */
    suspend fun duplicateAsCustom(id: String): Result<ProfileSummary> = op("duplicateAsCustom") {
        val file = profile(id)
        add(customCopy(file.currentConfig(), NameRules.copyOf(file.name, takenNames()), file.defaultPlate, file.nozzle), activate = false)
    }

    /** Custom copy of a library preset that has no user file. */
    suspend fun duplicatePresetAsCustom(ref: LibraryRef): Result<ProfileSummary> = op("duplicatePresetAsCustom") {
        require(ref.kind == kind) { "expected a $kind preset, got ${ref.kind}" }
        add(customCopy(flatten(ref), NameRules.copyOf(ref.name, takenNames()), null, null), activate = false)
    }

    /**
     * Profile import (AC8): writes all [writes] or none. A failure removes what was written (a replaced profile gets its old file back) and returns the
     * failure; the published state is then unchanged. Adds do not become the active profile, except the first printer when there is none (autoActivate).
     * Cross repository atomicity is the importer's job ([rollbackImport] of the receipts already made).
     */
    internal suspend fun applyImport(writes: List<ImportWrite>): Result<ImportReceipt> = op("applyImport") {
        val added = ArrayList<String>()
        val replaced = ArrayList<ProfileFile>()
        val summaries = ArrayList<ProfileSummary>()
        val version = library.manifest().getOrNull()?.version
        try {
            for (write in writes) {
                val snapshot = write.base?.let { flatten(it) }
                val existing = write.replaceId?.let { profile(it) }
                val taken = takenNames()
                val imported = if (existing != null) {
                    existing.copy(
                        base = write.base,
                        defaultPlate = write.defaultPlate,
                        nozzle = write.nozzle,
                        overrides = if (write.base != null) write.overrides else emptyMap(),
                        values = if (write.base == null) write.values else null,
                        baseSnapshot = snapshot,
                        libraryVersion = if (write.base != null) version else null,
                    )
                } else {
                    ProfileFile(
                        id = newId(),
                        name = if (write.name in taken) importUnique(write.name, taken) else write.name,
                        base = write.base,
                        defaultPlate = write.defaultPlate,
                        nozzle = write.nozzle,
                        overrides = if (write.base != null) write.overrides else emptyMap(),
                        values = if (write.base == null) write.values else null,
                        baseSnapshot = snapshot,
                        libraryVersion = if (write.base != null) version else null,
                        createdAt = clock(),
                    )
                }
                val file = withPlate(imported)
                if (existing != null) replaced += existing else added += file.id
                store.put(file)
                if (existing != null) missing -= file.id
                summaries += summary(file)
            }
        } catch (e: Throwable) {
            Napier.w(tag = TAG, message = "$kind profile import failed, rolling back ${added.size} added / ${replaced.size} replaced", throwable = e)
            undoImport(added = added, replaced = replaced)
            throw e
        }
        Napier.i(tag = TAG, message = "$kind profiles imported: ${added.size} added, ${replaced.size} replaced")
        if (autoActivate && mutableActiveId.value == null) added.firstOrNull()?.let { applyActive(it) }
        publish()
        ImportReceipt(added = added, replaced = replaced, summaries = summaries.map { summary(profile(it.id)) })
    }

    /** Takes back an [applyImport] that succeeded (a later repository of the same import failed). */
    internal suspend fun rollbackImport(receipt: ImportReceipt): Result<Unit> = op("rollbackImport") {
        Napier.w(tag = TAG, message = "$kind profile import rolled back (${receipt.added.size} added, ${receipt.replaced.size} replaced)")
        undoImport(added = receipt.added, replaced = receipt.replaced)
        publish()
        if (mutableActiveId.value != null && store.get(mutableActiveId.value!!) == null) {
            val next = if (autoActivate) store.files.value.firstOrNull()?.id else null
            applyActive(next)
        }
    }

    /** Best effort: every step is tried even if an earlier one fails (a failing disk may fail again; the in-memory state is still restored). */
    private fun undoImport(added: List<String>, replaced: List<ProfileFile>) {
        for (id in added.asReversed()) runCatching { store.remove(id) }.onFailure { store.removeInMemory(id) }
        for (file in replaced.asReversed()) runCatching { store.put(file) }.onFailure { store.putInMemory(file) }
        missing.retainAll(store.files.value.map { it.id }.toSet())
    }

    /** "name (2)", "name (3)", ... (AC5 Keep both). */
    private fun importUnique(name: String, taken: Set<String>): String {
        var n = 2
        while ("$name ($n)" in taken) n++
        return "$name ($n)"
    }

    private fun customCopy(values: Map<String, String>, name: String, plate: String?, nozzle: String?) =
        ProfileFile(id = newId(), name = name, defaultPlate = plate, nozzle = nozzle, values = values, createdAt = clock())

    private fun remove(id: String): ProfileFile {
        val file = profile(id)
        store.remove(id)
        Napier.i(tag = TAG, message = "$kind profile deleted: $id (${store.files.value.size} left)")
        missing -= id
        // The file is gone: publish the state first and move the active id in memory before saving it, so a failing preferences write
        // cannot leave `profiles` / `activeId` pointing at the deleted profile (a stale saved id is replaced on the next load).
        publish()
        if (mutableActiveId.value == id) {
            val next = if (autoActivate) store.files.value.firstOrNull()?.id else null
            mutableActiveId.value = next
            writeActive(next)
        }
        return file
    }

    /** Printer: sets the active printer. Filament / print: sets the last used profile. */
    suspend fun setActive(id: String): Result<Unit> = op("setActive") {
        // Filament / print: a library preset without a user file is remembered by its `lib:` ref.
        if (!(acceptsPresetRef && ProfileRef.parsePreset(id)?.kind == kind)) profile(id)
        applyActive(id)
    }

    suspend fun resolve(id: String): Result<ResolvedConfig> = op("resolve") {
        val file = profile(id)
        ResolvedConfig(id = id, values = file.currentConfig(), missingFromLibrary = id in missing)
    }

    /** Flattened library base, null for custom profiles or an unknown id. */
    suspend fun editBase(id: String): Map<String, String>? = op { store.get(id)?.baseConfig() }.getOrNull()

    /** Current values (base + overrides, or the custom set), empty for an unknown id. */
    suspend fun editCurrent(id: String): Map<String, String> = op { store.get(id)?.currentConfig().orEmpty() }.getOrDefault(emptyMap())

    /** Library preset of a profile (null for custom); failure for an unknown id. */
    suspend fun baseOf(id: String): Result<LibraryRef?> = op("baseOf") { profile(id).base }

    private suspend fun <T> op(name: String = "read", block: suspend () -> T): Result<T> =
        mutex.withLock {
            resultOf {
                withContext(io) {
                    ensureLoaded()
                    block()
                }
            }.onFailure { Napier.w(tag = TAG, message = "$kind profiles: $name failed", throwable = it) }
        }

    private suspend fun ensureLoaded() {
        if (store.loaded) return
        store.load()
        Napier.i(tag = TAG, message = "$kind profiles loaded: ${store.files.value.size}")
        refreshFromLibrary()
        addMissingPlates()
        val ids = store.files.value.map { it.id }
        val saved = readActive()
        mutableActiveId.value = when {
            saved != null && saved in ids -> saved
            saved != null && acceptsPresetRef && ProfileRef.parsePreset(saved)?.kind == kind -> saved
            autoActivate -> ids.firstOrNull()
            else -> null
        }
        if (mutableActiveId.value != saved) writeActive(mutableActiveId.value)
        publish()
    }

    /** AC8: profiles taken from an older library get a new snapshot (overrides untouched); a base that is gone is flagged. */
    private suspend fun refreshFromLibrary() {
        val version = library.manifest().getOrNull()?.version
        if (version == null) {
            Napier.w(tag = TAG, message = "$kind profiles: library manifest unavailable, skipping the refresh")
            return
        }
        for (file in store.files.value) {
            val base = file.base ?: continue
            if (file.libraryVersion == version) continue
            val table = library.presets().getOrNull() ?: return
            if (table.indexOf(base) == null) {
                Napier.w(tag = TAG, message = "$kind profile ${file.id}: library base no longer exists")
                missing += file.id
                continue
            }
            val refreshed = resultOf { flatten(base) }.getOrNull() ?: continue
            // AC7: an override that equals the new library value is no override any more.
            val next = file.copy(
                baseSnapshot = refreshed,
                libraryVersion = version,
                overrides = dropEqualToLibrary(file.overrides, refreshed),
            )
            // A write failure keeps the refresh in memory only; the next start tries again.
            if (resultOf { store.put(next) }.isFailure) {
                Napier.w(tag = TAG, message = "$kind profile ${file.id}: writing the library refresh failed, kept in memory")
                store.putInMemory(next)
            }
        }
    }

    /** Printers imported by app versions that did not read every `default_bed_type` have no default plate: they would slice for the engine's own default. */
    private suspend fun addMissingPlates() {
        if (kind != LibraryKind.Machine) return
        for (file in store.files.value) {
            if (file.defaultPlate != null) continue
            val next = withPlate(file)
            if (next.defaultPlate == null) continue
            Napier.i(tag = TAG, message = "$kind profile ${file.id}: default plate was missing, now ${next.defaultPlate}")
            // A write failure keeps the plate in memory only; the next start tries again.
            if (resultOf { store.put(next) }.isFailure) {
                Napier.w(tag = TAG, message = "$kind profile ${file.id}: writing the default plate failed, kept in memory")
                store.putInMemory(next)
            }
        }
    }

    /** [file] with a default plate if it is a printer without one: the plate its config names, else the library variant's, else Orca's fallback. */
    private suspend fun withPlate(file: ProfileFile): ProfileFile {
        if (kind != LibraryKind.Machine || file.defaultPlate != null) return file
        ImportPlanner.plateOf(file.currentConfig())?.let { return file.copy(defaultPlate = it) }
        val libraryPlate = file.base?.let { base ->
            // Library unavailable: leave it open, the next load tries again.
            val index = library.printers().getOrNull() ?: return file
            index.findVariant(vendor = base.vendor, name = base.name)?.defaultPlate?.ifEmpty { null }
        }
        return file.copy(defaultPlate = libraryPlate ?: FilamentSchema.FALLBACK_DEFAULT_PLATE)
    }

    private fun add(file: ProfileFile, activate: Boolean = true): ProfileSummary {
        store.put(file)
        Napier.i(tag = TAG, message = "$kind profile added: ${file.id} (${if (file.isCustom) "custom" else "library"}, ${store.files.value.size} total)")
        if (activate && autoActivate && mutableActiveId.value == null) applyActive(file.id)
        publish()
        return summary(file)
    }

    private fun replace(file: ProfileFile): ProfileSummary {
        store.put(file)
        Napier.i(tag = TAG, message = "$kind profile saved: ${file.id} (${file.overrides.size} overrides, ${file.values?.size ?: 0} values)")
        publish()
        return summary(file)
    }

    private fun applyActive(id: String?) {
        Napier.i(tag = TAG, message = "$kind active profile: $id")
        writeActive(id)
        mutableActiveId.value = id
    }

    private fun profile(id: String): ProfileFile = store.get(id) ?: throw NoSuchElementException("no profile $id")

    private fun publish() {
        mutableProfiles.value = store.files.value.map { summary(it) }
    }

    private fun summary(file: ProfileFile) = ProfileSummary(
        id = file.id,
        name = file.name,
        kind = kind,
        base = file.base,
        isCustom = file.isCustom,
        overrideCount = file.overrides.size,
        missingFromLibrary = file.id in missing,
        defaultPlate = file.defaultPlate,
        nozzle = file.nozzle,
    )

    suspend fun flattenRef(ref: LibraryRef): Map<String, String> = flatten(ref)

    private suspend fun flatten(ref: LibraryRef): Map<String, String> =
        library.resolveLock.withLock { library.resolve(ref).getOrThrow() }

    private fun takenNames(): Set<String> = store.files.value.map { it.name }.toSet()

    private fun newId(): String {
        while (true) {
            val id = Random.nextLong(0, Long.MAX_VALUE).toString(36) + Random.nextInt(0, 1296).toString(36)
            if (store.get(id) == null) return id
        }
    }

    companion object {
        private const val NOZZLE_KEY = "nozzle_diameter"
        private const val TAG = "ProfileRepository"

        /**
         * AC7: overrides equal to the library value are no overrides. **Exact string compare**; comparing after codec normalization
         * (`0.4` vs `0.40`) comes with the settings codecs.
         */
        fun dropEqualToLibrary(overrides: Map<String, String>, base: Map<String, String>): Map<String, String> =
            overrides.filter { (key, value) -> base[key] != value }
    }
}

/** One profile to store by [ProfileRepositoryCore.applyImport]. [overrides] for a library based profile ([base] set), [values] (complete config) for a custom one. */
internal class ImportWrite(
    val name: String,
    val base: LibraryRef?,
    val overrides: Map<String, String>,
    val values: Map<String, String>?,
    val defaultPlate: String?,
    val nozzle: String?,
    /** Overwrite this existing profile (keeps its id and position) instead of adding one. */
    val replaceId: String?,
)

/** What an import changed, to take it back: ids that were added and the files that were replaced (as they were). */
internal class ImportReceipt(
    val added: List<String>,
    val replaced: List<ProfileFile>,
    val summaries: List<ProfileSummary>,
)
