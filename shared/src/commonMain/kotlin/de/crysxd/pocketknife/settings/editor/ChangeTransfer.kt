package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.feature.project.ProjectChanges
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import de.crysxd.pocketknife.settings.print.PrintSchema
import de.crysxd.pocketknife.settings.printer.PrinterSchema
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.VectorItem

/**
 * Project changes moved onto another profile (project-changes AC9, AC10). A change is never copied as raw text: every field of the key
 * takes the decoded value and encodes it into the new profile's raw value (`VectorItem(fill)` writes the value into each element of a
 * vector of another length, Bambu variants). Keys no field knows are copied raw. Keys that end up equal to the new profile drop out.
 */
internal object ChangeTransfer {
    fun transfer(schema: CompiledSchema, changes: Map<String, String>, oldSaved: Map<String, String>, newSaved: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((key, raw) in changes) {
            val fields = schema.fieldsByKey[key].orEmpty().filter { it.codec != null }
            var next = newSaved[key]
            var applied = false
            for (field in fields) {
                val codec = field.codec ?: continue
                val value = codec.decode(raw)
                if (value == codec.decode(oldSaved[key])) continue
                // A transferred value is an edit even when item 0 of the target equals it: every item of a variant vector takes it.
                next = if (codec is VectorItem && codec.fill) codec.encodeAll(value = value, previousRaw = next) else codec.encode(value = value, previousRaw = next)
                applied = true
            }
            val result = if (applied || fields.isNotEmpty()) next else raw
            if (result != null && result != newSaved[key]) out[key] = result
        }
        return out
    }

    fun schemaOf(kind: ChangeKind): CompiledSchema = when (kind) {
        ChangeKind.Printer -> printer
        ChangeKind.Filament -> filament
        ChangeKind.Print -> PrintSchema.compiled
    }

    fun transferOf(kind: ChangeKind, changes: Map<String, String>, oldSaved: Map<String, String>, newSaved: Map<String, String>) =
        transfer(schemaOf(kind), changes, oldSaved, newSaved)

    private val printer by lazy { PrinterSchema.compiled() }
    private val filament by lazy { FilamentSchema.compiled(activePlate = null) }

    fun printer(changes: Map<String, String>, oldSaved: Map<String, String>, newSaved: Map<String, String>) =
        transfer(printer, changes, oldSaved, newSaved)

    fun filament(changes: Map<String, String>, oldSaved: Map<String, String>, newSaved: Map<String, String>) =
        transfer(filament, changes, oldSaved, newSaved)

    fun print(changes: Map<String, String>, oldSaved: Map<String, String>, newSaved: Map<String, String>) =
        transfer(PrintSchema.compiled, changes, oldSaved, newSaved)
}

internal fun ProjectChanges.transferredTo(
    kind: ChangeKind,
    oldSaved: Map<String, String>,
    newSaved: Map<String, String>,
): ProjectChanges = when (kind) {
    ChangeKind.Printer -> withPrinter(ChangeTransfer.printer(printer, oldSaved, newSaved))
    ChangeKind.Print -> withPrint(ChangeTransfer.print(print, oldSaved, newSaved))
    ChangeKind.Filament -> withFilament(ChangeTransfer.filament(filament, oldSaved, newSaved))
}

internal enum class ChangeKind { Printer, Filament, Print }

internal fun ProjectChanges.of(kind: ChangeKind): Map<String, String> = when (kind) {
    ChangeKind.Printer -> printer
    ChangeKind.Print -> print
    ChangeKind.Filament -> filament
}

internal fun ProjectChanges.with(kind: ChangeKind, values: Map<String, String>): ProjectChanges = when (kind) {
    ChangeKind.Printer -> withPrinter(values)
    ChangeKind.Print -> withPrint(values)
    ChangeKind.Filament -> withFilament(values)
}

internal fun de.crysxd.pocketknife.profiles.ResolvedProfiles.savedOf(kind: ChangeKind): Map<String, String> = when (kind) {
    ChangeKind.Printer -> savedPrinter
    ChangeKind.Print -> savedPrint
    ChangeKind.Filament -> savedFilaments.firstOrNull().orEmpty()
}

internal fun de.crysxd.pocketknife.profiles.ResolvedProfiles.nameOf(kind: ChangeKind): String = when (kind) {
    ChangeKind.Printer -> names.printer
    ChangeKind.Print -> names.print.substringBefore(" @")
    ChangeKind.Filament -> names.filaments.firstOrNull()?.name.orEmpty().substringBefore(" @")
}

/** A slice result is stale "because of the filament" (filament banner) only while the filament is the sole kind a transfer changed. */
internal fun filamentOnly(changed: Collection<ChangeKind>): Boolean = changed.size == 1 && changed.single() == ChangeKind.Filament

/** The slot of [kind] when it runs on its snapshot (the saved profile is gone), else null (project-changes AC17). */
internal fun de.crysxd.pocketknife.profiles.ResolvedProfiles.projectOnlyOf(kind: ChangeKind): de.crysxd.pocketknife.feature.project.ProjectOnly? {
    val only = when (kind) {
        ChangeKind.Printer -> snapshotOnly.printer
        ChangeKind.Print -> snapshotOnly.print
        ChangeKind.Filament -> snapshotOnly.filament
    }
    if (!only) return null
    val id = when (kind) {
        ChangeKind.Printer -> printerId
        ChangeKind.Print -> printProfileId
        ChangeKind.Filament -> filamentIds.firstOrNull().orEmpty()
    }
    val name = when (kind) {
        ChangeKind.Printer -> names.printer
        ChangeKind.Print -> names.print
        ChangeKind.Filament -> names.filaments.firstOrNull()?.name.orEmpty()
    }
    return de.crysxd.pocketknife.feature.project.ProjectOnly(id = id, name = name, values = savedOf(kind))
}
