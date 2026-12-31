package de.crysxd.pocketknife.feature.pro

import platform.Foundation.NSBundle
import platform.Foundation.NSProcessInfo

internal actual fun platformStoreKind(): StoreKind = StoreKind.AppStore

internal actual fun platformTrialFromStore(): Boolean = true

actual fun platformRestoreOnPaywall(): Boolean = true

// Fork Squarefingers : le garde-fou App Store est retire, le deblocage compile dans l'app vaut partout
// (installation privee SideStore, jamais l'App Store de l'auteur d'origine).
internal actual fun platformAllowsBetaUnlock(): Boolean = true

/**
 * The App Store production receipt is called `receipt`; TestFlight, Xcode runs and the StoreKit sandbox use `sandboxReceipt`. Simulator runs
 * count as non production. Unknown / missing name = not production as well, but only the exact production name is the one to block.
 */
internal actual fun platformStoreIsTest(): Boolean = storeIsTest(
    receiptName = NSBundle.mainBundle.appStoreReceiptURL?.lastPathComponent,
    simulator = NSProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"] != null,
)

/**
 * AC25: only the exact sandbox receipt name (TestFlight, App Review, Xcode device runs; iOS names the receipt URL by environment, before any purchase) or the simulator count as the test store. A
 * missing receipt is NOT enough: a production install may have none yet, and telling a paying customer that nothing is charged would be wrong.
 */
internal fun storeIsTest(receiptName: String?, simulator: Boolean): Boolean = simulator || receiptName == "sandboxReceipt"

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
private fun isDebugBinary(): Boolean = kotlin.native.Platform.isDebugBinary

/** On a Mac a development build has the production receipt name too, so a debug binary (never a store release) counts on its own. */
internal fun betaUnlockAllowed(receiptName: String?, simulator: Boolean, debugBinary: Boolean): Boolean =
    simulator || debugBinary || receiptName != "receipt"
