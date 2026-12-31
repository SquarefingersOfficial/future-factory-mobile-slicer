package de.crysxd.pocketknife.settings.printer

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.profiles.store.ProfileSummary
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.applyChecked
import de.crysxd.pocketknife.settings.editor.EditSession
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource

/**
 * [EditSession] of one printer. base = flattened library variant (null for custom printers), current = base + saved
 * overrides. A custom printer's nozzle is edited like a value under the key `nozzle_diameter`. Library printers have no nozzle and no
 * plate here (nozzle-and-plate AC10: both live on the Printer tab's cards). [save] splits the changes into one [ProfileChange].
 */
internal class PrinterEditSession(
    val id: String,
    override val title: String,
    override val caption: String,
    override val name: String,
    override val base: Map<String, String>?,
    override val current: Map<String, String>,
    override val facts: ProfileFacts,
    private val repository: PrinterRepository,
    private val savedFlag: BooleanArray = BooleanArray(1),
    /** The saved profile; [current] adds the project's changes (project-changes.md). */
    override val savedValues: Map<String, String> = current,
    /** Project mode: Done hands the changes (against [savedValues]) to the project; a rename still goes to the profile. */
    private val apply: ApplyChanges? = null,
) : EditSession {
    override val saveWithoutChanges: Boolean get() = apply != null

    /** True once a save went through (the host shows "Printer saved" only then). */
    val saved: Boolean get() = savedFlag[0]

    override suspend fun save(changes: Map<String, String>, name: String): Result<Unit> {
        if (apply != null) {
            val renamed = name.takeIf { it != this.name }
            if (id.isNotEmpty() && renamed != null) repository.update(id = id, change = ProfileChange.rename(renamed)).onFailure { return Result.failure(it) }
            return apply.applyChecked(changes).map { savedFlag[0] = true }
        }
        val custom = base == null
        val nozzle = if (custom) changes[PrinterSchema.NOZZLE_KEY]?.substringBefore(',')?.trim() else null
        val values = if (custom) changes else changes - PrinterSchema.NOZZLE_KEY
        val reset = base?.let { b -> values.filter { (k, v) -> b[k] == v }.keys }.orEmpty()
        val change = ProfileChange(
            name = name.takeIf { it != this.name },
            defaultPlate = null,
            nozzle = nozzle,
            setValues = values - reset,
            resetKeys = reset,
        )
        return repository.update(id = id, change = change).map { savedFlag[0] = true }
    }

    /** The compiled schema of printer editors. */
    val schema: CompiledSchema get() = PrinterSchema.default

    companion object {
        /** Session on the snapshot of a printer that no longer exists ("Project only"): custom like, the changes can only go to the project. */
        fun openSnapshot(
            repository: PrinterRepository,
            name: String,
            values: Map<String, String>,
            projectChanges: Map<String, String>,
            apply: ApplyChanges,
        ): PrinterEditSession {
            val current = values + projectChanges
            return PrinterEditSession(
                id = "",
                title = name,
                caption = Strings.PrinterEditor.CAPTION_CUSTOM,
                name = name,
                base = null,
                current = current,
                facts = ProfileFacts(
                    source = ProfileSource.Custom,
                    nozzleDiameter = current[PrinterSchema.NOZZLE_KEY]?.substringBefore(',')?.trim()?.toDoubleOrNull(),
                    activePlate = null,
                    extra = emptyMap(),
                ),
                repository = repository,
                savedValues = values,
                apply = apply,
            )
        }

        /**
         * Loads base and current values of printer [summary]. [index] (the library browse tree, may be null while it is not loaded or
         * failed) is not needed any more: library printers have no plate or nozzle choice in the editor (nozzle-and-plate AC10).
         */
        suspend fun open(
            repository: PrinterRepository,
            summary: ProfileSummary,
            projectChanges: Map<String, String> = emptyMap(),
            apply: ApplyChanges? = null,
        ): PrinterEditSession {
            val custom = summary.isCustom
            val libraryBase = repository.editBase(summary.id)
            val values = repository.editCurrent(summary.id)
            val nozzle = if (custom) summary.nozzle?.let { mapOf(PrinterSchema.NOZZLE_KEY to it) }.orEmpty() else emptyMap()
            val saved = values + nozzle
            val current = saved + projectChanges
            val diameter = current[PrinterSchema.NOZZLE_KEY]?.substringBefore(',')?.trim()?.toDoubleOrNull()
            return PrinterEditSession(
                id = summary.id,
                title = summary.name,
                caption = if (custom) Strings.PrinterEditor.CAPTION_CUSTOM else Strings.PrinterEditor.captionLibrary(summary.base?.name),
                name = summary.name,
                base = libraryBase,
                current = current,
                facts = ProfileFacts(
                    source = if (custom) ProfileSource.Custom else ProfileSource.Library,
                    nozzleDiameter = diameter,
                    activePlate = null,
                    extra = emptyMap(),
                ),
                repository = repository,
                savedValues = saved,
                apply = apply,
            )
        }
    }
}
