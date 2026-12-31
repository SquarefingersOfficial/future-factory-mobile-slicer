package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.profiles.library.LibraryRef
import de.crysxd.pocketknife.profiles.library.PrinterIndex
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One printer profile as the Pro limit sees it. */
data class PrinterRef(
    val id: String,
    val name: String,
    /** Printer model key, see [PrinterModels.keyOf]. */
    val modelKey: String,
)

/** A printer model (AC10a): all profiles of it. [name] and [lastUsedAt] are those of the most recently used profile (AC17 rows). */
data class PrinterModel(
    val key: String,
    val name: String,
    val lastUsedAt: Long?,
    val printerIds: List<String>,
)

/** Where the Pro limit gets the printer list. Null = not known yet (library index loading): no limit applies meanwhile. */
interface PrinterSource {
    val printers: StateFlow<List<PrinterRef>?>

    /** The global active printer profile (`Preferences.activePrinterId`), counted as the most recently used. */
    val activeId: StateFlow<String?>
}

object PrinterModels {
    /**
     * Model key of a printer profile: library printers = `lib:<vendor>/<model>` (all nozzle variants and duplicates of a model share it),
     * custom printers = `custom:<profile id>` (each is its own model, except duplicates: [aliases] maps a copy to the root printer it was duplicated from,
     * so Duplicate stays free and keeps one model, also after the source is deleted). When the variant is not in [index] (bundled library changed,
     * index unavailable) the variant name stands in for the model name.
     */
    fun keyOf(id: String, base: LibraryRef?, index: PrinterIndex?, aliases: Map<String, String> = emptyMap()): String {
        if (base == null) return "custom:${aliases[id] ?: id}"
        val model = index?.modelOfVariant(vendor = base.vendor, name = base.name)?.name ?: base.name
        return "lib:${base.vendor}/$model"
    }

    /**
     * Groups [printers] into models, most recently used first. Recency: the active printer first, then [usedAt] (profile id -> epoch ms),
     * then never used in list order. Models are named after their most recently used profile.
     */
    fun group(printers: List<PrinterRef>, usedAt: Map<String, Long>, activeId: String?): List<PrinterModel> {
        fun rank(p: PrinterRef): Long = if (p.id == activeId) Long.MAX_VALUE else usedAt[p.id] ?: Long.MIN_VALUE
        val models = LinkedHashMap<String, MutableList<PrinterRef>>()
        printers.forEach { models.getOrPut(it.modelKey) { mutableListOf() } += it }
        return models.map { (key, list) ->
            val newest = list.maxBy { rank(it) } // first on ties
            PrinterModel(key = key, name = newest.name, lastUsedAt = usedAt[newest.id], printerIds = list.map { it.id })
        }.sortedByDescending { model ->
            printers.filter { it.modelKey == model.key }.maxOf { rank(it) }
        }
    }
}

/** Remembers which custom printers are duplicates of each other (same model for the Free limit). Written before the copy is published. */
class PrinterModelAliases(private val prefs: ProPrefs) {
    fun get(): Map<String, String> = prefs.printerModelAliases

    /** [copyId] was duplicated from [sourceId]: both are one model. */
    fun recordDuplicate(sourceId: String, copyId: String) {
        val aliases = prefs.printerModelAliases
        prefs.printerModelAliases = aliases + (copyId to (aliases[sourceId] ?: sourceId))
    }
}

/** The pieces of AC10a / AC17 / AC18 that depend only on facts, no persistence. */
internal data class LimitResult(
    val kept: String?,
    val canSwitch: Boolean,
    val needsKeepChoice: Boolean,
    val canAdd: Boolean,
    val lockedIds: Set<String>,
)

internal object PrinterLimit {
    /**
     * [models] null = unknown (no limit). Limit active = not entitled and more than one model (AC10a, AC17).
     * AC20: this only reports locks; nothing here stops a project from slicing with a locked printer.
     */
    fun evaluate(
        entitled: Boolean,
        everEntitled: Boolean,
        models: List<PrinterModel>?,
        kept: String?,
        keepHandled: Boolean,
        switchUsed: Boolean,
    ): LimitResult {
        if (models == null) return LimitResult(kept = null, canSwitch = false, needsKeepChoice = false, canAdd = true, lockedIds = emptySet())
        val canAdd = entitled || models.isEmpty()
        if (entitled || models.size < 2) return LimitResult(kept = null, canSwitch = false, needsKeepChoice = false, canAdd = canAdd, lockedIds = emptySet())
        val effective = kept?.takeIf { key -> models.any { it.key == key } } ?: models.first().key
        val needsKeep = everEntitled && !keepHandled
        return LimitResult(
            kept = effective,
            canSwitch = !switchUsed && !needsKeep,
            needsKeepChoice = needsKeep,
            canAdd = false,
            lockedIds = models.filter { it.key != effective }.flatMap { it.printerIds }.toSet(),
        )
    }
}

/**
 * [PrinterSource] over the printer repository. The model key needs the library index (variant -> model), loaded once on [ioDispatcher];
 * until it is there (and only when a library based printer exists) the list stays null so nobody is locked by mistake.
 * Create it after `printers.load()`, an empty profile list before that reads as "no printer".
 */
class RepositoryPrinterSource(
    private val repository: PrinterRepository,
    scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val aliases: () -> Map<String, String> = { emptyMap() },
) : PrinterSource {
    private val mutablePrinters = MutableStateFlow<List<PrinterRef>?>(null)
    override val printers: StateFlow<List<PrinterRef>?> = mutablePrinters
    override val activeId: StateFlow<String?> get() = repository.activeId

    init {
        scope.launch {
            // An empty list before the first load reads as "no printer" (Free may add): wait for the load.
            repository.load()
            var index: PrinterIndex? = null
            var indexLoaded = false
            repository.profiles.collect { profiles ->
                if (!indexLoaded && profiles.any { it.base != null }) {
                    index = withContext(ioDispatcher) { repository.library().getOrNull() }
                    indexLoaded = true
                }
                mutablePrinters.value = profiles.map {
                    PrinterRef(id = it.id, name = it.name, modelKey = PrinterModels.keyOf(id = it.id, base = it.base, index = index, aliases = aliases()))
                }
            }
        }
    }
}
