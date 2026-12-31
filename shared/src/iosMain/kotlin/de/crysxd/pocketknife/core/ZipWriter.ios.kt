package de.crysxd.pocketknife.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_STREAM_END
import platform.zlib.ZLIB_VERSION
import platform.zlib.deflate
import platform.zlib.deflateBound
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.z_stream

@OptIn(ExperimentalForeignApi::class)
internal actual fun deflateRaw(data: ByteArray): ByteArray? = memScoped {
    val stream = alloc<z_stream>()
    // windowBits -15 = raw deflate (no zlib header / trailer), memLevel 8 is zlib's default
    val init = deflateInit2_(stream.ptr, Z_DEFAULT_COMPRESSION, Z_DEFLATED, -15, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION, sizeOf<z_stream>().toInt())
    if (init != 0) return@memScoped null
    try {
        val capacity = deflateBound(stream.ptr, data.size.convert()).toLong().toInt()
        val output = allocArray<UByteVar>(capacity)
        data.usePinned { pinned ->
            stream.next_in = pinned.addressOf(0).reinterpret()
            stream.avail_in = data.size.convert()
            stream.next_out = output
            stream.avail_out = capacity.convert()
            if (deflate(stream.ptr, Z_FINISH) != Z_STREAM_END) return@memScoped null
        }
        output.readBytes(stream.total_out.toLong().toInt())
    } finally {
        deflateEnd(stream.ptr)
    }
}
