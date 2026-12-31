package de.crysxd.pocketknife.feature.pro

internal actual fun platformStoreKind(): StoreKind = StoreKind.GooglePlay

internal actual fun platformTrialFromStore(): Boolean = false

actual fun platformRestoreOnPaywall(): Boolean = false
internal actual fun platformAllowsBetaUnlock(): Boolean = true

internal actual fun platformStoreIsTest(): Boolean = false
