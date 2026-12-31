package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.core.HttpUpload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Test entry point for the hosted iOS tests (`iosApp/iosAppTests`): the real [Entitlements] on a given [PurchaseStore] (the real StoreKit
 * adapter), with the pieces Swift can not build itself (default arguments, internal members): in-memory prefs, a printer list, no network.
 * Not used by the app; production wiring is `AppGraph`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProTestHarness(
    store: PurchaseStore,
    prefs: ProPrefs,
    cacheDir: String,
    /** Model names, one printer profile each; two or more models make the Free limit (and the keep choice after a lapse) active. */
    printerModels: List<String>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val printerSource = object : PrinterSource {
        override val printers: StateFlow<List<PrinterRef>?> = MutableStateFlow(
            printerModels.mapIndexed { i, model -> PrinterRef(id = "p$i", name = model, modelKey = "lib:Test/$model") },
        )
        override val activeId: StateFlow<String?> = MutableStateFlow(null)
    }
    private val noNetwork = object : HttpUpload {
        override fun post(url: String, file: String): Result<Unit> = Result.failure(IllegalStateException("no network in tests"))

        override fun get(url: String): Result<String> = Result.failure(IllegalStateException("no network in tests"))
    }
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() }

    val entitlements = Entitlements(
        store = store,
        appConfig = AppConfigRepository(http = noNetwork, cacheDir = cacheDir, clock = clock, ioDispatcher = Dispatchers.Default),
        prefs = prefs,
        trial = StoreTrialSource(),
        printers = printerSource,
        clock = clock,
        scope = scope,
        storeKind = StoreKind.AppStore,
        unlocked = false,
    )

    val state: ProState get() = entitlements.state.value
    val prices: PriceState get() = entitlements.prices.value
    val purchaseOutcome: PurchaseOutcome? get() = entitlements.purchaseOutcome.value
    val restoreOutcome: RestoreOutcome? get() = entitlements.restoreOutcome.value

    fun close() = scope.cancel()
}

fun newTestProPrefs(): ProPrefs = InMemoryProPrefs()
