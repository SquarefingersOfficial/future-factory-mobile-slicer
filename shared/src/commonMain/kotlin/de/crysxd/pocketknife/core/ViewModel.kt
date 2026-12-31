package de.crysxd.pocketknife.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Base for all view models. Owns a main-thread [scope] that lives until [close].
 *
 * Contract: a view model exposes exactly one `state: StateFlow<XyzState>` holding render-ready values
 * (strings, flags, numbers — no formatting left to the UI) and plain functions as intents.
 * Android holds it in an androidx ViewModel (survives config changes), iOS in a SwiftUI @StateObject.
 */
abstract class ViewModel {
    protected val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    open fun close() {
        scope.cancel()
    }
}
