package de.crysxd.pocketknife.core.logging

import io.github.aakira.napier.Napier

/**
 * Swift entry points (Swift can't use Napier's default arguments or inline generics):
 * `IosLogging.shared.install(isDebug:logger:)` once at app start, then `NapierProxy.shared.i(tag:message:)`.
 */
object IosLogging {
    /** [logger] receives (level letter, tag, message) for the console (os.Logger); only used when [isDebug]. */
    fun install(isDebug: Boolean, logger: (String, String, String) -> Unit) {
        Logging.install(console = if (isDebug) DarwinAntilog(logger) else null)
    }
}

object NapierProxy {
    fun v(tag: String, message: String) = Napier.v(tag = tag, message = message)
    fun d(tag: String, message: String) = Napier.d(tag = tag, message = message)
    fun i(tag: String, message: String) = Napier.i(tag = tag, message = message)
    fun w(tag: String, message: String) = Napier.w(tag = tag, message = message)
    fun e(tag: String, message: String) = Napier.e(tag = tag, message = message)
}
