package de.crysxd.pocketknife.core

import okio.Buffer

/** Writes a zip. Entries are deflated (method 8, platform zlib via [deflateRaw]) unless that does not make them smaller, then stored. Names are UTF-8; a name ending in `/` is a folder. */
internal object ZipWriter {
    fun write(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = Buffer()
        val central = Buffer()
        for ((name, data) in entries) {
            val offset = out.size.toInt()
            val nameBytes = name.encodeToByteArray()
            val crc = crc32(data)
            val deflated = if (data.isEmpty()) null else deflateRaw(data)?.takeIf { it.size < data.size }
            val payload = deflated ?: data
            val method = if (deflated != null) 8 else 0
            out.writeIntLe(0x04034b50)
            out.writeShortLe(20)
            out.writeShortLe(0x0800)
            out.writeShortLe(method)
            out.writeShortLe(0)
            out.writeShortLe(0x21)
            out.writeIntLe(crc)
            out.writeIntLe(payload.size)
            out.writeIntLe(data.size)
            out.writeShortLe(nameBytes.size)
            out.writeShortLe(0)
            out.write(nameBytes)
            out.write(payload)
            central.writeIntLe(0x02014b50)
            central.writeShortLe(20)
            central.writeShortLe(20)
            central.writeShortLe(0x0800)
            central.writeShortLe(method)
            central.writeShortLe(0)
            central.writeShortLe(0x21)
            central.writeIntLe(crc)
            central.writeIntLe(payload.size)
            central.writeIntLe(data.size)
            central.writeShortLe(nameBytes.size)
            central.writeShortLe(0)
            central.writeShortLe(0)
            central.writeShortLe(0)
            central.writeShortLe(0)
            central.writeIntLe(if (name.endsWith("/")) 0x10 else 0)
            central.writeIntLe(offset)
            central.write(nameBytes)
        }
        val centralOffset = out.size.toInt()
        val centralSize = central.size.toInt()
        out.write(central, central.size)
        out.writeIntLe(0x06054b50)
        out.writeShortLe(0)
        out.writeShortLe(0)
        out.writeShortLe(entries.size)
        out.writeShortLe(entries.size)
        out.writeIntLe(centralSize)
        out.writeIntLe(centralOffset)
        out.writeShortLe(0)
        return out.readByteArray()
    }

    private fun crc32(data: ByteArray): Int {
        var crc = -1
        for (b in data) {
            crc = crc xor (b.toInt() and 0xff)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1 }
        }
        return crc.inv()
    }
}

/** Raw DEFLATE (RFC 1951, no zlib header) of [data], or null when compression failed (the caller then stores the entry). */
internal expect fun deflateRaw(data: ByteArray): ByteArray?
