package de.crysxd.pocketknife.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Bridges a [StateFlow] to Swift: calls [onEach] on the main thread with the current and every new value
 * until [cancel]. Used by `StateObserver` in iosApp; Swift never touches coroutines directly.
 */
class StateObservation<T : Any>(
    flow: StateFlow<T>,
    onEach: (T) -> Unit,
) {
    private val job: Job = CoroutineScope(Dispatchers.Main.immediate).launch {
        flow.collect { onEach(it) }
    }

    fun cancel() {
        job.cancel()
    }
}
