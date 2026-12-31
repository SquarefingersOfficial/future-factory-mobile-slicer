package de.crysxd.pocketknife.settings.filament

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.ProfileSummary
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.applyChecked
import de.crysxd.pocketknife.settings.editor.EditSession
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource

/**
 * [EditSession] of one filament. base = flattened library preset (null for custom filaments), current = base + saved
 * overrides (or the custom full set). [save] is one [ProfileChange]: values equal to the base go to `resetKeys`. Name, type and vendor of a
 * library filament are read only and never part of the change.
 */
internal class FilamentEditSession(
    val id: String,
    override val title: String,
    override val caption: String,
    override val name: String,
    override val base: Map<String, String>?,
    override val current: Map<String, String>,
    override val facts: ProfileFacts,
    private val repository: FilamentRepository,
    /** Currency symbol in the price unit label (AC20); empty = none. */
    private val currency: String = "",
    /** A just created filament ("Create"): the header action is enabled without a change and stores the profile. */
    private val creating: Boolean = false,
    /** The saved profile; [current] adds the project's changes (project-changes.md). */
    override val savedValues: Map<String, String> = current,
    /** Project mode: Done hands the changes (against [savedValues]) to the project instead of writing the profile. */
    private val apply: ApplyChanges? = null,
) : EditSession {
    override val saveWithoutChanges: Boolean get() = creating || apply != null

    override val primaryLabel: String get() = if (creating) Strings.Filaments.CREATE else Strings.EDIT_DONE

    private var savedFlag = false

    /** True once a save went through (the host shows "Filament saved" only then). */
    val saved: Boolean get() = savedFlag

    private val library: Boolean get() = base != null

    private fun readOnlyKey(key: String) = key == FilamentSchema.TYPE_KEY || key == FilamentSchema.VENDOR_KEY

    /** The schema matching the plate of this session (the bed temperature pair of that plate is Simple). */
    val schema: CompiledSchema by lazy { FilamentSchema.compiled(facts.activePlate, currency) }

    override suspend fun save(changes: Map<String, String>, name: String): Result<Unit> {
        if (apply != null) {
            if (!library && id.isNotEmpty() && name != this.name) repository.update(id = id, change = ProfileChange.rename(name)).onFailure { return Result.failure(it) }
            // Type and vendor of a library filament are read only: the editor cannot change them, but a project change of them (a transfer
            // from another filament) stays as it was when the editor opened.
            val values = if (library) changes.filterKeys { k -> !readOnlyKey(k) || current[k] != savedValues[k] } else changes
            return apply.applyChecked(values).map { savedFlag = true }
        }
        val values = if (library) changes - FilamentSchema.TYPE_KEY - FilamentSchema.VENDOR_KEY else changes
        val reset = base?.let { b -> values.filter { (k, v) -> b[k] == v }.keys }.orEmpty()
        val change = ProfileChange(
            name = name.takeIf { !library && it != this.name },
            defaultPlate = null,
            nozzle = null,
            setValues = values - reset,
            resetKeys = reset,
        )
        return repository.update(id = id, change = change).map { savedFlag = true }
    }

    companion object {
        /** Session on the library preset [ref] that has no user profile: the changes can only go to the project. */
        suspend fun openLibrary(
            repository: FilamentRepository,
            ref: LibraryRef,
            activePlate: String?,
            currency: String,
            projectChanges: Map<String, String>,
            apply: ApplyChanges,
        ): FilamentEditSession {
            val values = repository.libraryValues(ref).getOrThrow()
            return FilamentEditSession(
                id = "",
                title = ref.name,
                caption = Strings.FilamentEditor.captionLibrary(ref.name),
                name = ref.name,
                base = values,
                current = values + projectChanges,
                facts = ProfileFacts(source = ProfileSource.Library, nozzleDiameter = null, activePlate = activePlate, extra = emptyMap()),
                repository = repository,
                currency = currency,
                savedValues = values,
                apply = apply,
            )
        }

        /** Session on the snapshot of a filament that no longer exists ("Project only"): custom like, the changes can only go to the project. */
        fun openSnapshot(
            repository: FilamentRepository,
            name: String,
            values: Map<String, String>,
            activePlate: String?,
            currency: String,
            projectChanges: Map<String, String>,
            apply: ApplyChanges,
        ): FilamentEditSession = FilamentEditSession(
            id = "",
            title = name,
            caption = Strings.FilamentEditor.CAPTION_CUSTOM,
            name = name,
            base = null,
            current = values + projectChanges,
            facts = ProfileFacts(source = ProfileSource.Custom, nozzleDiameter = null, activePlate = activePlate, extra = emptyMap()),
            repository = repository,
            currency = currency,
            savedValues = values,
            apply = apply,
        )

        /** Loads base and current values of filament [summary]; [activePlate] = default plate of the printer the filament is edited for. */
        suspend fun open(
            repository: FilamentRepository,
            summary: ProfileSummary,
            activePlate: String?,
            currency: String = "",
            creating: Boolean = false,
            projectChanges: Map<String, String> = emptyMap(),
            apply: ApplyChanges? = null,
        ): FilamentEditSession {
            val custom = summary.isCustom
            val saved = repository.editCurrent(summary.id)
            return FilamentEditSession(
                id = summary.id,
                title = summary.name,
                caption = if (custom) Strings.FilamentEditor.CAPTION_CUSTOM else Strings.FilamentEditor.captionLibrary(summary.base?.name),
                name = summary.name,
                base = repository.editBase(summary.id),
                current = saved + projectChanges,
                savedValues = saved,
                apply = apply,
                facts = ProfileFacts(
                    source = if (custom) ProfileSource.Custom else ProfileSource.Library,
                    nozzleDiameter = null,
                    activePlate = activePlate,
                    extra = emptyMap(),
                ),
                repository = repository,
                currency = currency,
                creating = creating,
            )
        }
    }
}
