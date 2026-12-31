package de.crysxd.pocketknife.core

/**
 * Flushes the file at [path] to stable storage (`fsync`). kotlinx-io has no sync call; the profile store needs it so the rename of a
 * temp file over a profile cannot publish a file whose contents are still only in the page cache after a power loss.
 */
internal expect fun fsyncFile(path: String)
