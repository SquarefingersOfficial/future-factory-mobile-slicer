package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PrinterIndex
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import de.crysxd.pocketknife.profiles.store.PrinterSnapshot
import de.crysxd.pocketknife.profiles.store.ProfileChange
import de.crysxd.pocketknife.settings.schema.formatNumber
import de.crysxd.pocketknife.settings.schema.parseNumber
import io.github.aakira.napier.Napier
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/** What [NozzleSwitch.rebase] changed, enough to roll it back with [NozzleSwitch.undo] when the project cannot follow (nozzle-and-plate spec AC7). */
class NozzleSwitchResult internal constructor(
    val printerId: String,
    val printerName: String,
    /** Nozzle size of the new variant as the library names it ("0.6"). */
    val size: String,
    /** The printer profile as it was before. */
    val before: PrinterSnapshot,
    /** Print profiles the switch added to the user's list (AC4). */
    val addedPrintIds: List<String>,
)

/** One nozzle size of a model: [id] ("0.4") and the library variant it re-bases onto (the first one when several share the size). */
class NozzleSizeOption internal constructor(val id: String, val variant: PrinterIndex.VariantEntry)

/** The nozzle sizes of the model of a library printer, ascending, and the size the printer is on ([currentVariant] = the printer's own variant). */
class NozzleChoices internal constructor(val options: List<NozzleSizeOption>, val currentId: String, val currentVariant: PrinterIndex.VariantEntry) {
    val ids: List<String> get() = options.map { it.id }
}

/**
 * Nozzle switch, the one path the Process sheet and the printer editor's Done share:
 * the printer profile is re-based onto the sibling library variant (name, default plate and overrides stay, overrides equal to the new base
 * are dropped, `ProfileChange.base`) and the library print profiles compatible with the variant are added to the user's list
 * (`addLibraryPresetsFor`, AC4). The project's print profile and filaments follow through the project editor's printer-change path
 * (`ProjectProfiles.resolveWithPrinter`, AC3). Blocking calls run in the repositories' IO context.
 */
class NozzleSwitch internal constructor(
    private val printers: PrinterRepository,
    /** Null = no AC4 step (a host without print profiles). */
    private val prints: PrintProfileRepository?,
) {
    /** The library variant of the model of [printerId] with nozzle size [sizeId] (first one when several share it); null = no such size. */
    suspend fun variantFor(printerId: String, sizeId: String): LibraryRef? {
        val base = printers.profiles.value.firstOrNull { it.id == printerId }?.base ?: return null
        val index = printers.library().getOrNull() ?: return null
        val model = index.modelOfVariant(vendor = base.vendor, name = base.name) ?: return null
        val variant = model.variants.firstOrNull { sizeOf(it) == sizeId } ?: return null
        return LibraryRef(kind = LibraryKind.Machine, vendor = base.vendor, name = variant.name)
    }

    /** The sizes of the model of the library printer [printerId]; null for a custom printer, one that is gone, or while the library is unavailable. */
    suspend fun choicesOf(printerId: String): NozzleChoices? {
        val base = printers.profiles.value.firstOrNull { it.id == printerId }?.base ?: return null
        val index = printers.library().getOrNull() ?: return null
        val model = index.modelOfVariant(vendor = base.vendor, name = base.name) ?: return null
        val options = model.variants.mapNotNull { v -> sizeOf(v)?.let { NozzleSizeOption(id = it, variant = v) } }
            .distinctBy { it.id }
            .sortedBy { it.id.toDouble() }
        val current = index.findVariant(vendor = base.vendor, name = base.name) ?: return null
        val currentId = sizeOf(current) ?: return null
        return NozzleChoices(options = options, currentId = currentId, currentVariant = current)
    }

    /**
     * AC2 + AC3 for both entry points (Process sheet pills, Printer tab card): switches [printerId] onto size [sizeId], then lets the project
     * follow through [follow] (true = taken). When the project does not take it nothing stays changed (AC7): the switch is rolled back and the
     * result is a failure.
     */
    suspend fun switchFollowing(printerId: String, sizeId: String, follow: suspend () -> Boolean): Result<NozzleSwitchResult> {
        val started = TimeSource.Monotonic.markNow()
        // Off the main thread: library reads, flattening and the store writes of the re-base must not block a frame (switching felt laggy).
        val result = withContext(printers.io) { switch(printerId = printerId, sizeId = sizeId) }.getOrElse { return Result.failure(it) }
        Napier.d(tag = TAG, message = "Nozzle switched, ${result.addedPrintIds.size} print profiles added (${started.elapsedNow().inWholeMilliseconds} ms)")
        val followed = try {
            follow().also { Napier.d(tag = TAG, message = "Project followed (${started.elapsedNow().inWholeMilliseconds} ms since start)") }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            Napier.w(tag = TAG, message = "The project did not take the nozzle switch", throwable = e)
            false
        }
        if (followed) return Result.success(result)
        undo(result).onFailure { Napier.w(tag = TAG, message = "Rolling back the nozzle switch failed", throwable = it) }
        return Result.failure(IllegalStateException("the project did not take the nozzle switch"))
    }

    /** AC2: the printer onto the variant of size [sizeId]. */
    suspend fun switch(printerId: String, sizeId: String): Result<NozzleSwitchResult> {
        val target = variantFor(printerId = printerId, sizeId = sizeId)
            ?: return Result.failure(IllegalArgumentException("no nozzle size $sizeId for printer"))
        return rebase(printerId = printerId, target = target)
    }

    /** Re-bases [printerId] onto [target] and adds the print profiles that fit it. Failure: nothing changed (a half done switch is rolled back). */
    suspend fun rebase(printerId: String, target: LibraryRef): Result<NozzleSwitchResult> {
        val name = printers.profiles.value.firstOrNull { it.id == printerId }?.name.orEmpty()
        val before = printers.snapshot(printerId).getOrElse { return Result.failure(it) }
        printers.update(id = printerId, change = ProfileChange.rebase(target)).onFailure { return Result.failure(it) }
        val added = mutableListOf<String>()
        val failure = addPrintProfiles(printerId = printerId, added = added)
        if (failure != null) {
            Napier.w(tag = TAG, message = "Nozzle switch failed after the re-base, rolling back", throwable = failure)
            rollback(before = before, added = added)
            return Result.failure(failure)
        }
        val size = printers.library().getOrNull()?.findVariant(vendor = target.vendor, name = target.name)?.let { sizeOf(it) }.orEmpty()
        return Result.success(NozzleSwitchResult(printerId = printerId, printerName = name, size = size, before = before, addedPrintIds = added))
    }

    /** Rollback when the project cannot follow (AC7): the printer exactly as it was, the added print profiles removed. */
    suspend fun undo(result: NozzleSwitchResult): Result<Unit> {
        restorePrinter(result).onFailure { return Result.failure(it) }
        return removeAdded(result)
    }

    private suspend fun restorePrinter(result: NozzleSwitchResult): Result<Unit> = printers.restoreSnapshot(result.before).map { }

    private suspend fun removeAdded(result: NozzleSwitchResult): Result<Unit> {
        var failure: Throwable? = null
        for (id in result.addedPrintIds) {
            prints?.delete(id)?.onFailure { failure = it }
        }
        return failure?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    private suspend fun addPrintProfiles(printerId: String, added: MutableList<String>): Throwable? {
        val prints = prints ?: return null
        return try {
            val have = prints.profiles.value.mapNotNull { it.base }.toSet()
            for (ref in prints.compatibleLibraryRefs(printerId).getOrThrow().filter { it !in have }) {
                added += prints.createFromLibrary(ref).getOrThrow().id
            }
            null
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
    }

    private suspend fun rollback(before: PrinterSnapshot, added: List<String>) {
        printers.restoreSnapshot(before).onFailure { Napier.w(tag = TAG, message = "Restoring the printer failed", throwable = it) }
        for (id in added) prints?.delete(id)?.onFailure { Napier.w(tag = TAG, message = "Removing an added print profile failed", throwable = it) }
    }

    companion object {
        private const val TAG = "NozzleSwitch"

        /** Normalized nozzle size id of a library variant ("0.40" -> "0.4"); null when the library has no number. */
        internal fun sizeOf(variant: PrinterIndex.VariantEntry): String? = parseNumber(variant.nozzle)?.let { formatNumber(it) }
    }
}
