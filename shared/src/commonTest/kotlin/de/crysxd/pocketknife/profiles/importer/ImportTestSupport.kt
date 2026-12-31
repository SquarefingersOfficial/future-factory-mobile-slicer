package de.crysxd.pocketknife.profiles.importer

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.TestPaths

internal val importFixtureDir = "${TestPaths.REPO_ROOT}/shared/src/commonTest/resources/profile-import"

internal fun fixture(name: String): String = "$importFixtureDir/$name"

/** Writes [bytes] to a fresh temp file called [name]. */
internal fun tempFile(name: String, bytes: ByteArray): String {
    val path = "${TestFiles.newDir()}/$name"
    TestFiles.write(path, bytes)
    return path
}

internal fun tempFile(name: String, text: String): String = tempFile(name, text.encodeToByteArray())

/** A preset file's JSON text. [extra] are raw `"key": value` lines. */
internal fun presetJson(
    name: String,
    kindKey: String = "print_settings_id",
    inherits: String? = "",
    from: String = "User",
    version: String = "2.3.0.3",
    extra: List<String> = emptyList(),
): String {
    val lines = mutableListOf("\"name\": \"$name\"", "\"$kindKey\": \"$name\"", "\"from\": \"$from\"", "\"version\": \"$version\"")
    if (inherits != null) lines += "\"inherits\": \"$inherits\""
    lines += extra
    return "{\n" + lines.joinToString(",\n") + "\n}"
}

/** A zip (deflated entries where that helps), so tests can build bundles with broken or odd entries. A name ending in `/` is a folder. */
internal fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray = de.crysxd.pocketknife.core.ZipWriter.write(entries)

internal fun zipOfText(vararg entries: Pair<String, String>): ByteArray = zipOf(entries.map { it.first to it.second.encodeToByteArray() })
