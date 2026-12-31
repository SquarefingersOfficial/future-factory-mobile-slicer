package de.crysxd.pocketknife.core.logging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Replaces sensitive text in log lines before they are written. Today: the app container path, so logs (and bug
 * reports built from them) never hold the absolute location of the app's files; it becomes `~`.
 */
object SensitiveDataMask {

    private val masks = MutableStateFlow(mapOf<String, String>())

    /** Every occurrence of [path] is replaced by [replacement]. */
    fun registerPath(path: String, replacement: String = "~") {
        val clean = path.trimEnd('/')
        if (clean.length < 2) return
        masks.update { it + (clean to replacement) }
    }

    /**
     * Registers the app container: the deepest folder holding all [paths] (Android `/data/user/0/<pkg>`, iOS the data
     * container above `Library`). Known aliases (`/private/var`, `/data/data`) are masked too.
     */
    fun registerContainer(vararg paths: String) {
        val common = commonAncestor(paths.toList()).removeSuffix("/Library")
        val variants = buildSet {
            add(common)
            if (common.startsWith("/private/")) add(common.removePrefix("/private"))
            if (common.startsWith("/var/")) add("/private$common")
            if (common.startsWith("/data/user/0/")) add(common.replaceFirst("/data/user/0/", "/data/data/"))
        }
        variants.forEach { registerPath(path = it) }
    }

    fun mask(input: String): String {
        var output = input
        // Longest first so a nested path wins over its parent
        masks.value.entries.sortedByDescending { it.key.length }.forEach { (path, replacement) ->
            if (output.contains(path)) output = output.replace(path, replacement)
        }
        return output
    }

    /** Tests only. */
    fun clear() = masks.update { emptyMap() }

    private fun commonAncestor(paths: List<String>): String {
        val split = paths.map { it.trimEnd('/').split("/") }
        val first = split.firstOrNull() ?: return ""
        var count = 0
        while (count < first.size && split.all { it.size > count && it[count] == first[count] }) count++
        // A single path is its own container only when it is a folder we can't tell apart; use the full common prefix
        return first.take(count).joinToString("/")
    }
}
