package de.crysxd.pocketknife.core

import java.io.RandomAccessFile

internal actual fun fsyncFile(path: String) {
    // "rw" opens an existing file without truncating it
    RandomAccessFile(path, "rw").use { it.fd.sync() }
}
