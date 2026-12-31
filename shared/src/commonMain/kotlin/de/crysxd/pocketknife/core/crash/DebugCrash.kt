package de.crysxd.pocketknife.core.crash

import de.crysxd.pocketknife.core.Platform

/**
 * Crash reporting test triggers. Reachable only from gated debug entries: Android `pk_crash` intent extra
 * (`R.bool.pk_debug_entry`), iOS `PK_CRASH` environment variable in builds with the `PK_CRASH_TEST` compilation condition.
 * Kinds: `kotlin` (an unhandled Kotlin exception), `native` (null dereference in libpocketknife).
 */
object DebugCrash {
    fun trigger(kind: String, platform: Platform) {
        when (kind) {
            "kotlin" -> throw IllegalStateException("PK crash test: unhandled Kotlin exception")
            "native" -> platform.nativeBridge.debugCrash()
            else -> Unit
        }
    }
}
