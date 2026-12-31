package de.crysxd.pocketknife.core

import android.content.res.AssetFileDescriptor
import android.content.res.AssetManager
import de.crysxd.pocketknife.profiles.library.LibraryAssets
import java.io.FileInputStream
import java.lang.ref.Reference
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * [LibraryAssets] over the APK asset folder `library`. Offset reads use the file descriptor of the uncompressed asset
 * (`noCompress` in composeApp/build.gradle.kts) and positional channel reads; descriptors (the [AssetFileDescriptor] itself, not just its fd) are kept open per file for the process lifetime.
 */
class AndroidLibraryAssets(private val assets: AssetManager) : LibraryAssets {
    /**
     * Keeps the [AssetFileDescriptor] (and so its ParcelFileDescriptor, which closes the fd when garbage collected) as long as the channel is used.
     * Nothing reads [descriptor] except the reachability fence in [readBytes]: without it R8 drops the field as unused, the descriptor is
     * collected and later reads fail with "Bad file descriptor" (release builds only).
     */
    private class Handle(val descriptor: AssetFileDescriptor, val channel: FileChannel, val start: Long)

    private val handles = HashMap<String, Handle>()

    override fun readText(name: String): String =
        assets.open("library/$name").use { it.readBytes().decodeToString() }

    override fun readBytes(name: String, offset: Long, length: Int): ByteArray {
        val handle = synchronized(handles) {
            handles.getOrPut(name) {
                val fd = assets.openFd("library/$name")
                Handle(descriptor = fd, channel = FileInputStream(fd.fileDescriptor).channel, start = fd.startOffset)
            }
        }
        val buffer = ByteBuffer.allocate(length)
        var position = handle.start + offset
        while (buffer.hasRemaining()) {
            val read = handle.channel.read(buffer, position)
            if (read < 0) error("$name too short: $length bytes at $offset")
            position += read
        }
        Reference.reachabilityFence(handle.descriptor)
        return buffer.array()
    }
}
