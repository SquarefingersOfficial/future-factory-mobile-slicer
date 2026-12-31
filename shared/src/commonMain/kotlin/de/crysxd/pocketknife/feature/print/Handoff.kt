package de.crysxd.pocketknife.feature.print

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the platform sender hands to OctoApp (OctoApp handoff contract section 4). [filePath] is already in [OctoAppBridge.handoffDir]. */
data class HandoffRequest(
    /** Changes per send; the platform answers `onHandoffStarted` / `onHandoffFailed` with it. */
    val id: Long,
    /** UUID of the send, echoed by OctoApp in the result. */
    val handoffId: String,
    val filePath: String,
    val fileName: String,
    val mimeType: String,
    val printerId: String,
    /** `print` or `upload`. */
    val action: String,
    val timeSeconds: Long,
    val grams: Double,
    /** Picture next to [filePath] (`thumbnail.png`, contract section 4 `thumb`); Android passes it as `…extra.THUMBNAIL`. Null = none. */
    val thumbnailPath: String? = null,
    /** iOS: the `octoapp-print://` link to open (section 4), built in Kotlin. Android ignores it. */
    val url: String,
)

enum class OctoAppResultKind { Printing, Uploaded, Offline, Busy, Failed, Cancelled }

data class OctoAppResult(
    val id: String,
    val kind: OctoAppResultKind,
    val printer: String,
    val message: String?,
)

/** Links and result parsing of the contract (sections 4 and 5), shared by both platforms. */
object HandoffLinks {
    const val RETURN_URL = "pocketknife://print-result"
    const val VERSION = 1

    /** File name of the optional plate picture next to the sent file (contract section 4, `thumb`). */
    const val THUMBNAIL_NAME = "thumbnail.png"

    fun mimeTypeOf(fileName: String): String = if (fileName.endsWith(".3mf")) "model/3mf" else "text/x-gcode"

    /** `octoapp-print://print?v=1&id=...` with every value percent-encoded; `&thumb=thumbnail.png` when [thumbnail] was copied next to the file. */
    fun printUrl(
        handoffId: String,
        printerId: String,
        action: String,
        fileName: String,
        timeSeconds: Long,
        grams: Double,
        thumbnail: Boolean = false,
    ): String =
        "octoapp-print://print?v=$VERSION" +
            "&id=${encode(handoffId)}" +
            "&printer=${encode(printerId)}" +
            "&action=${encode(action)}" +
            "&name=${encode(fileName)}" +
            "&time=$timeSeconds" +
            "&grams=$grams" +
            (if (thumbnail) "&thumb=${encode(THUMBNAIL_NAME)}" else "") +
            "&return=${encode(RETURN_URL)}"

    /** Result of the return URL `pocketknife://print-result?...` or of the stored `pocketknife.result.v1` JSON; null = not a result. */
    fun parseResult(raw: String): OctoAppResult? {
        val text = raw.trim()
        if (text.startsWith("{")) return parseJson(text)
        if (!text.startsWith("pocketknife://print-result")) return null
        val query = text.substringAfter('?', missingDelimiterValue = "")
        val fields = query.split('&').filter { it.isNotEmpty() }.associate { part ->
            val key = part.substringBefore('=')
            key to decode(part.substringAfter('=', missingDelimiterValue = ""))
        }
        return build(id = fields["id"], result = fields["result"], printer = fields["printer"], message = fields["message"])
    }

    /** Android activity result extras. */
    fun resultOf(id: String?, result: String?, printer: String?, message: String?): OctoAppResult? =
        build(id = id, result = result, printer = printer, message = message)

    @Serializable
    private class StoredResult(val id: String = "", val result: String = "", val printer: String = "", val message: String? = null)

    private fun parseJson(text: String): OctoAppResult? {
        val stored = runCatching { Json { ignoreUnknownKeys = true }.decodeFromString(StoredResult.serializer(), text) }.getOrNull() ?: return null
        return build(id = stored.id, result = stored.result, printer = stored.printer, message = stored.message)
    }

    private fun build(id: String?, result: String?, printer: String?, message: String?): OctoAppResult? {
        // The id names a folder under the handoff directory: a path segment only
        if (id.isNullOrEmpty() || id == "." || id == ".." || id.any { it == '/' || it == '\\' || it == '\u0000' }) return null
        val kind = when (result) {
            "printing" -> OctoAppResultKind.Printing
            "uploaded" -> OctoAppResultKind.Uploaded
            "offline" -> OctoAppResultKind.Offline
            "busy" -> OctoAppResultKind.Busy
            "cancelled" -> OctoAppResultKind.Cancelled
            // "failed" and any value a newer OctoApp invents.
            else -> OctoAppResultKind.Failed
        }
        return OctoAppResult(id = id, kind = kind, printer = printer.orEmpty(), message = message?.takeIf { it.isNotEmpty() })
    }

    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    internal fun encode(value: String): String = buildString {
        for (byte in value.encodeToByteArray()) {
            val c = (byte.toInt() and 0xff).toChar()
            if (c in UNRESERVED) append(c) else append('%').append((byte.toInt() and 0xff).toString(16).uppercase().padStart(2, '0'))
        }
    }

    internal fun decode(value: String): String {
        val bytes = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length && value.substring(i + 1, i + 3).toIntOrNull(16) != null) {
                bytes += value.substring(i + 1, i + 3).toInt(16).toByte()
                i += 3
            } else {
                bytes.addAll(c.toString().encodeToByteArray().toList())
                i++
            }
        }
        return bytes.toByteArray().decodeToString()
    }
}
