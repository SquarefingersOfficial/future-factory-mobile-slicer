package de.crysxd.pocketknife.core.logging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ClosedReceiveChannelException

/** Decides which throwables are worth a stack trace in the log. */
class ExceptionFilter {

    private var last: Throwable? = null

    fun filter(t: Throwable?): Result = when {
        t == null -> Result.Drop
        // The same exception is often logged at several layers
        t === last -> Result.Drop
        t.isDropped() -> Result.Drop
        else -> Result.Log
    }.also {
        last = t
    }

    /** Cancellation is control flow, not a failure. */
    private fun Throwable.isDropped(): Boolean =
        this is CancellationException || this is ClosedReceiveChannelException || cause?.isDropped() == true

    enum class Result { Log, Drop }
}
