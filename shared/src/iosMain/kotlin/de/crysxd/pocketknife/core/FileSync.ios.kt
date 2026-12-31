package de.crysxd.pocketknife.core

import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.fsync
import platform.posix.open

@OptIn(ExperimentalForeignApi::class)
internal actual fun fsyncFile(path: String) {
    val fd = open(path, O_RDONLY)
    check(fd >= 0) { "Can't open $path to sync it" }
    try {
        check(fsync(fd) == 0) { "fsync failed for $path" }
    } finally {
        close(fd)
    }
}
