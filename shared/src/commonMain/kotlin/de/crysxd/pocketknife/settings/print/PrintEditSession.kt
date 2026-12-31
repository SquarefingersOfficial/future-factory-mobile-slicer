package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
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
 * [EditSession] of one print profile, shaped like `FilamentEditSession`. base = flattened library preset (null for custom
 * profiles), current = base + saved overrides (or the custom full set). [save] is one [ProfileChange]: values equal to the base go to
 * `resetKeys`. The name of a library profile is read only and never part of the change. `facts.nozzleDiameter` is the nozzle of the
 * project's printer (else the active printer): the base of the mm / % switch and of the layer height warning.
 */
internal class PrintEditSession(
    val id: String,
    override val title: String,
    override val caption: String,
    override val name: String,
    override val base: Map<String, String>?,
    override val current: Map<String, String>,
    override val facts: ProfileFacts,
    private val repository: PrintProfileRepository,
    /** A just created profile ("Create"): the header action is enabled without a change and stores the profile. */
    private val creating: Boolean = false,
    /** The saved profile; [current] adds the project's changes (project-changes.md). */
    override val savedValues: Map<String, String> = current,
    /** Project mode: Done hands the changes (against [savedValues]) to the project instead of writing the profile. */
    private val apply: ApplyChanges? = null,
) : EditSession {
    override val saveWithoutChanges: Boolean get() = creating || apply != null

    override val primaryLabel: String get() = if (creating) Strings.Prints.CREATE else Strings.EDIT_DONE

    private var savedFlag = false

    /** True once a save went through (the host shows "Print profile saved" only then). */
    val saved: Boolean get() = savedFlag

    private val library: Boolean get() = base != null

    val schema: CompiledSchema get() = PrintSchema.compiled

    override suspend fun save(changes: Map<String, String>, name: String): Result<Unit> {
        if (apply != null) {
            if (!library && id.isNotEmpty() && name != this.name) repository.update(id = id, change = ProfileChange.rename(name)).onFailure { return Result.failure(it) }
            return apply.applyChecked(changes).map { savedFlag = true }
        }
        val values = changes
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
        /**
         * Session on the library preset [ref] that has no user profile (the project uses it directly): the changes can only go to the
         * project. [projectChanges] = the project's changes of this kind.
         */
        suspend fun openLibrary(
            repository: PrintProfileRepository,
            ref: LibraryRef,
            nozzleDiameter: Double?,
            projectChanges: Map<String, String>,
            apply: ApplyChanges,
            printerFacts: Map<String, String> = emptyMap(),
        ): PrintEditSession {
            val values = repository.libraryValues(ref).getOrThrow()
            return PrintEditSession(
                id = "",
                title = ref.name,
                caption = Strings.PrintEditor.captionLibrary(ref.name),
                name = ref.name,
                base = values,
                current = values + projectChanges,
                facts = ProfileFacts(source = ProfileSource.Library, nozzleDiameter = nozzleDiameter, activePlate = null, extra = printerFacts),
                repository = repository,
                savedValues = values,
                apply = apply,
            )
        }

        /** Session on the snapshot of a print profile that no longer exists ("Project only"): custom like, the changes can only go to the project. */
        fun openSnapshot(
            repository: PrintProfileRepository,
            name: String,
            values: Map<String, String>,
            nozzleDiameter: Double?,
            projectChanges: Map<String, String>,
            apply: ApplyChanges,
            printerFacts: Map<String, String> = emptyMap(),
        ): PrintEditSession = PrintEditSession(
            id = "",
            title = name,
            caption = Strings.PrintEditor.CAPTION_CUSTOM,
            name = name,
            base = null,
            current = values + projectChanges,
            facts = ProfileFacts(source = ProfileSource.Custom, nozzleDiameter = nozzleDiameter, activePlate = null, extra = printerFacts),
            repository = repository,
            savedValues = values,
            apply = apply,
        )

        /**
         * Loads base and current values of print profile [summary]; [nozzleDiameter] = nozzle of the printer it is edited for (null = unknown).
         * [printerFacts] = printer keys some rules read (gcode_flavor, machine_max_junction_deviation). With [apply] the editor works on the project: it starts at the saved profile + [projectChanges].
         */
        suspend fun open(
            repository: PrintProfileRepository,
            summary: ProfileSummary,
            nozzleDiameter: Double?,
            creating: Boolean = false,
            projectChanges: Map<String, String> = emptyMap(),
            apply: ApplyChanges? = null,
            printerFacts: Map<String, String> = emptyMap(),
        ): PrintEditSession {
            val custom = summary.isCustom
            val saved = repository.editCurrent(summary.id)
            return PrintEditSession(
                id = summary.id,
                title = summary.name,
                caption = if (custom) Strings.PrintEditor.CAPTION_CUSTOM else Strings.PrintEditor.captionLibrary(summary.base?.name),
                name = summary.name,
                base = repository.editBase(summary.id),
                current = saved + projectChanges,
                savedValues = saved,
                apply = apply,
                facts = ProfileFacts(
                    source = if (custom) ProfileSource.Custom else ProfileSource.Library,
                    nozzleDiameter = nozzleDiameter,
                    activePlate = null,
                    extra = printerFacts,
                ),
                repository = repository,
                creating = creating,
            )
        }
    }
}
