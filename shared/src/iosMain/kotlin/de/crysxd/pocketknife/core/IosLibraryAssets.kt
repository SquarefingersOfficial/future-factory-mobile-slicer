package de.crysxd.pocketknife.core

import de.crysxd.pocketknife.profiles.library.LibraryAssets
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSFileHandle
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.fileHandleForReadingAtPath
import platform.Foundation.NSLock
import platform.posix.memcpy

/** [LibraryAssets] over the bundle folder `library`: whole-file reads via NSData, offset reads via a kept NSFileHandle (seek + read). */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosLibraryAssets(
    private val directory: String = NSBundle.mainBundle.resourcePath + "/library",
) : LibraryAssets {
    private val handles = HashMap<String, NSFileHandle>()
    private val lock = NSLock()

    override fun readText(name: String): String =
        (NSData.dataWithContentsOfFile("$directory/$name") ?: error("Can't read $name")).toByteArray().decodeToString()

    override fun readBytes(name: String, offset: Long, length: Int): ByteArray {
        lock.lock()
        try {
            return read(name, offset, length)
        } finally {
            lock.unlock()
        }
    }

    private fun read(name: String, offset: Long, length: Int): ByteArray {
        val handle = handles.getOrPut(name) {
            NSFileHandle.fileHandleForReadingAtPath("$directory/$name") ?: error("Can't open $name")
        }
        check(handle.seekToOffset(offset.toULong(), error = null)) { "seek failed in $name" }
        // readDataUpToLength may return fewer bytes than asked (it advances the position), so loop until `length` or true EOF (empty data).
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val data = handle.readDataUpToLength((length - done).toULong(), error = null) ?: error("read failed in $name")
            val got = data.length.toInt()
            check(got > 0) { "$name too short: $length bytes at $offset" }
            data.toByteArray().copyInto(out, destinationOffset = done)
            done += got
        }
        return out
    }

    private fun NSData.toByteArray(): ByteArray {
        val bytes = ByteArray(length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        return bytes
    }
}
