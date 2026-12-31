package de.crysxd.pocketknife.core.logging

import android.util.Log
import io.github.aakira.napier.Antilog
import io.github.aakira.napier.LogLevel
import io.github.aakira.napier.LogLevel.ASSERT
import io.github.aakira.napier.LogLevel.DEBUG
import io.github.aakira.napier.LogLevel.ERROR
import io.github.aakira.napier.LogLevel.INFO
import io.github.aakira.napier.LogLevel.VERBOSE
import io.github.aakira.napier.LogLevel.WARNING

/** Console output on Android (debug builds). */
object LogcatAntiLog : Antilog() {

    override fun performLog(priority: LogLevel, tag: String?, throwable: Throwable?, message: String?) {
        val masked = message?.let { SensitiveDataMask.mask(it) }
        when (priority) {
            VERBOSE -> Log.v(tag, masked, throwable)
            DEBUG -> Log.d(tag, masked, throwable)
            INFO -> Log.i(tag, masked, throwable)
            WARNING -> Log.w(tag, masked, throwable)
            ERROR -> Log.e(tag, masked, throwable)
            ASSERT -> Log.wtf(tag, masked, throwable)
        }
    }
}
