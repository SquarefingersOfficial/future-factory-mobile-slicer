package de.crysxd.pocketknife.feature.report

import de.crysxd.pocketknife.core.DeviceInfo
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.core.Platform
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.ReportFiles
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ZipWriter
import de.crysxd.pocketknife.core.logging.CachedAntiLog
import de.crysxd.pocketknife.core.logging.SensitiveDataMask
import de.crysxd.pocketknife.profiles.export.ProfileExporter
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** What goes into the report (AC4 rows that are on). */
data class ReportContents(val logs: Boolean, val profiles: Boolean, val projectId: String?)

enum class ProjectOutcome { NotRequested, Included, TooLarge, Failed }

/** [zipPath] null = nothing selected, no zip. */
data class BugReport(val zipPath: String?, val project: ProjectOutcome)

/** Writes a project's 3MF into `dir` and returns its file name and path (the existing Export 3MF, projects.md AC12). Call from IO. */
fun interface ProjectExport {
    suspend fun export(projectId: String, dir: String): Result<Pair<String, String>>
}

/**
 * Builds `cache/reports/data.zip` (AC6): `app.log`, the crash files, `device.txt`, `settings.txt`, `profiles/`
 * and `project/<name>.3mf`, in a deflated zip written in Kotlin. A zip over [maxBytes] with the project is rebuilt without it (AC7).
 */
class CreateBugReport(
    private val platform: Platform,
    private val deviceInfo: DeviceInfo,
    private val preferences: Preferences,
    private val log: CachedAntiLog,
    private val printers: PrinterRepository,
    private val filaments: FilamentRepository,
    private val prints: PrintProfileRepository,
    private val exporter: ProfileExporter,
    private val projectExport: ProjectExport,
    private val engineVersion: () -> String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val maxBytes: Long = MAX_ZIP_BYTES,
) {
    suspend fun create(contents: ReportContents): Result<BugReport> = runCatching {
        val dir = ReportFiles.reportsDir(platform.cacheDir)
        val zip = "$dir/${ReportFiles.ZIP_NAME}"
        withContext(io) {
            Files.mkdirs(dir)
            Files.delete(zip)
        }
        if (!contents.logs && !contents.profiles && contents.projectId == null) {
            Napier.i(tag = TAG, message = "Nothing selected, no zip")
            return@runCatching BugReport(zipPath = null, project = ProjectOutcome.NotRequested)
        }
        // Pending log lines reach the file first (OctoApp: awaitPendingLogs before reading the log).
        log.awaitPendingLogs()
        val base = mutableListOf<Pair<String, ByteArray>>()
        var hasLogFile = false
        if (contents.logs) {
            val bytes = runCatching { log.getCache() }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                base += "app.log" to bytes
                hasLogFile = true
            }
            for (file in listOf(ReportFiles.lastCrash(platform.filesDir), ReportFiles.lastAnr(platform.filesDir))) {
                val text = withContext(io) { Files.readText(file) }
                if (text != null) base += file.substringAfterLast('/') to masked(text).encodeToByteArray()
            }
        }
        base += "device.txt" to masked(deviceText(logsRequested = contents.logs, hasLogFile = hasLogFile)).encodeToByteArray()
        base += "settings.txt" to masked(settingsText()).encodeToByteArray()
        if (contents.profiles) {
            val bundle = exporter.bundleEntries(setOf(LibraryKind.Machine, LibraryKind.Filament, LibraryKind.Process)).getOrThrow()
            bundle.forEach { (name, data) -> base += "profiles/$name" to data }
        }
        var project: ProjectOutcome = ProjectOutcome.NotRequested
        var withProject: List<Pair<String, ByteArray>> = base
        if (contents.projectId != null) {
            val exported = withContext(io) { projectExport.export(projectId = contents.projectId, dir = "$dir/project").getOrNull() }
            if (exported == null) {
                project = ProjectOutcome.Failed
            } else {
                val data = withContext(io) { Files.readBytes(exported.second) }
                withProject = base + ("project/${exported.first}" to data)
                project = ProjectOutcome.Included
            }
            withContext(io) { Files.deleteRecursively("$dir/project") }
        }
        var entries = withProject
        var bytes = withContext(io) { ZipWriter.write(entries) }
        if (project == ProjectOutcome.Included && bytes.size > maxBytes) {
            Napier.i(tag = TAG, message = "Zip with project is ${bytes.size / 1024} kB, over the cap; rebuilding without the project")
            entries = base
            bytes = withContext(io) { ZipWriter.write(entries) }
            project = ProjectOutcome.TooLarge
        }
        withContext(io) { Files.writeBytes(zip, bytes) }
        Napier.i(tag = TAG, message = "Report zip written: ${entries.size} files, ${bytes.size / 1024} kB, project $project")
        BugReport(zipPath = zip, project = project)
    }.onFailure { Napier.w(tag = TAG, message = "Creating the report failed", throwable = it) }

    private fun masked(text: String) = SensitiveDataMask.mask(text)

    private fun deviceText(logsRequested: Boolean, hasLogFile: Boolean) = buildString {
        appendLine("App: Future Factory Mobile Slicer ${platform.appVersion} (${deviceInfo.appBuild})")
        appendLine("Engine: ${engineVersion().ifBlank { "unknown" }}")
        appendLine("OS: ${platform.name}")
        appendLine("Device: ${deviceInfo.model}")
        appendLine("Locale: ${deviceInfo.locale}")
        appendLine("Free storage: ${megabytes(deviceInfo.freeStorageBytes())}")
        appendLine("Memory: ${megabytes(deviceInfo.totalMemoryBytes())}")
        appendLine("Tablet layout: ${if (deviceInfo.isTablet) "yes" else "no"}")
        if (logsRequested && !hasLogFile) appendLine("Logs: ${Strings.Report.NO_LOG_FILE}")
    }

    private fun settingsText() = buildString {
        appendLine("Animate preview: ${onOff(preferences.animatePreview)}")
        appendLine("Preview detail: ${preferences.previewLayers}")
        appendLine("Preview GPU lost (this run): ${if (preferences.previewGpuLost) "yes" else "no"}")
        appendLine("Background slicing: ${onOff(preferences.backgroundSlicing)}")
        appendLine("Crash reporting: ${onOff(preferences.crashReporting)}")
        appendLine("Active printer: ${nameOf(printers.profiles.value, printers.activeId.value)}")
        appendLine("Active filament: ${nameOf(filaments.profiles.value, filaments.activeId.value)}")
        appendLine("Active print profile: ${nameOf(prints.profiles.value, prints.activeId.value)}")
        appendLine("Printer profiles: ${printers.profiles.value.size}")
        appendLine("Filament profiles: ${filaments.profiles.value.size}")
        appendLine("Print profiles: ${prints.profiles.value.size}")
    }

    private fun nameOf(profiles: List<de.crysxd.pocketknife.profiles.store.ProfileSummary>, id: String?) =
        profiles.firstOrNull { it.id == id }?.name ?: "none"

    private fun onOff(value: Boolean) = if (value) "on" else "off"

    private fun megabytes(bytes: Long) = if (bytes < 0) "unknown" else "${bytes / (1024 * 1024)} MB"

    companion object {
        const val MAX_ZIP_BYTES = 20L * 1024 * 1024
        private const val TAG = "BugReport"
    }
}
