package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.HttpUpload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal const val HOUR = 60L * 60 * 1000
internal const val DAY = 24 * HOUR

internal class FakePrinterSource(initial: List<PrinterRef>? = emptyList()) : PrinterSource {
    private val mutablePrinters = MutableStateFlow(initial)
    private val mutableActive = MutableStateFlow<String?>(null)
    override val printers: StateFlow<List<PrinterRef>?> = mutablePrinters
    override val activeId: StateFlow<String?> = mutableActive

    fun set(list: List<PrinterRef>?) {
        mutablePrinters.value = list
    }

    fun setActive(id: String?) {
        mutableActive.value = id
    }
}

internal class FakeHttp : HttpUpload {
    var body: String? = null
    var failure: Throwable? = null
    val gets = mutableListOf<String>()

    override fun post(url: String, file: String): Result<Unit> = error("unused")

    override fun get(url: String): Result<String> {
        gets += url
        failure?.let { return Result.failure(it) }
        return Result.success(body ?: "")
    }
}

internal fun printer(id: String, model: String, name: String = "Printer $id") = PrinterRef(id = id, name = name, modelKey = "lib:V/$model")

/** Wires [Entitlements] with fakes; the scope is Unconfined so every launch runs at once. */
internal class ProHarness(
    val storeKind: StoreKind = StoreKind.GooglePlay,
    val trial: TrialSource = LocalTrialSource(),
    val unlocked: Boolean = false,
    val prefs: ProPrefs = InMemoryProPrefs(),
    val printers: FakePrinterSource = FakePrinterSource(),
    val store: FakePurchaseStore = FakePurchaseStore(),
    val http: FakeHttp = FakeHttp(),
    val cacheDir: String = TestFiles.newDir(),
    start: Long = 1_800_000_000_000L,
) {
    var now = start
    val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    val appConfig = AppConfigRepository(http = http, cacheDir = cacheDir, clock = { now }, ioDispatcher = Dispatchers.Unconfined)
    val entitlements: Entitlements

    init {
        store.clock = { now }
        entitlements = Entitlements(
            store = store,
            appConfig = appConfig,
            prefs = prefs,
            trial = trial,
            printers = printers,
            clock = { now },
            scope = scope,
            storeKind = storeKind,
            unlocked = unlocked,
        )
    }

    val state: ProState get() = entitlements.state.value

    fun advance(ms: Long) {
        now += ms
    }

    /** Time passes and the app comes back (AC3). */
    fun foreground(after: Long = 0) {
        advance(after)
        entitlements.onAppForegrounded()
    }

    fun close() = scope.cancel()
}

internal fun sub(id: String, now: Long, lengthDays: Long = 30) = StoreEntitlement(productId = id, purchasedAt = now, expiresAt = now + lengthDays * DAY)

internal fun lifetime(now: Long) = StoreEntitlement(productId = "pro_lifetime", purchasedAt = now, expiresAt = null)
