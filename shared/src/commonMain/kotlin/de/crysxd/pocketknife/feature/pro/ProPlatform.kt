package de.crysxd.pocketknife.feature.pro

/** The store of this platform. Android: Google Play. iOS: App Store. */
internal expect fun platformStoreKind(): StoreKind

/**
 * AC2: where the trial start lives. iOS: the zero-price "3-day Trial" item of the store (per Apple Account, survives reinstall).
 * Android: a local start date (per install).
 */
internal expect fun platformTrialFromStore(): Boolean

/** AC10: the paywall shows Restore (iOS only; Play restores on its own). */
expect fun platformRestoreOnPaywall(): Boolean

/**
 * AC21: the beta unlock compiled into a build (`BuildFlags.proUnlocked`) only works where the build can not be a store release. iOS: not when
 * running from the App Store (a beta build submitted by mistake stays Free); Android: always (Firebase APKs never go to Play).
 */
internal expect fun platformAllowsBetaUnlock(): Boolean

/**
 * AC25: purchases go to the store's test environment, where no money is charged (iOS: TestFlight, App Review, Xcode runs, the simulator; the paywall says so).
 * Android: false (Play's own purchase sheet tells license testers about the test card).
 */
internal expect fun platformStoreIsTest(): Boolean
