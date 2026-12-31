package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.DateFormatter
import de.crysxd.pocketknife.core.Files

/** UTC dates, 24 h, English month names. */
class FakeDateFormatter : DateFormatter {
    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    override fun localDay(epochMs: Long) = epochMs.floorDiv(DAY)

    override fun localYear(epochMs: Long) = civil(epochMs).first

    override fun formatTime(epochMs: Long): String {
        val minutes = epochMs.mod(DAY) / 60_000
        return "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"
    }

    override fun formatDate(epochMs: Long, withYear: Boolean): String {
        val (year, month, day) = civil(epochMs)
        return "$day ${months[month - 1]}" + if (withYear) " $year" else ""
    }

    /** Days since epoch → (year, month, day), Howard Hinnant's algorithm. */
    private fun civil(epochMs: Long): Triple<Int, Int, Int> {
        val z = localDay(epochMs) + 719468
        val era = z.floorDiv(146097)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val year = (yoe + era * 400 + if (month <= 2) 1 else 0).toInt()
        return Triple(year, month, day)
    }

    companion object {
        const val DAY = 86_400_000L

        /** Epoch ms of a UTC date and time. */
        fun at(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long {
            val y = if (month <= 2) year - 1 else year
            val era = y.floorDiv(400)
            val yoe = y - era * 400
            val doy = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            val days = era * 146097L + doe - 719468
            return days * DAY + hour * 3_600_000L + minute * 60_000L
        }
    }
}

/** 3MF stand-in: import returns [objects] (mesh files written to outDir), export writes a marker file. */
class FakeThreeMf(
    var objects: List<ImportedObject> = emptyList(),
    var failure: ThreeMfException? = null,
    /** What the engine says about the file besides the meshes (filaments, painting, source). */
    var info: ThreeMfInfo = ThreeMfInfo(),
    /** Plate names of the file (multi-plate AC23); empty = a file without plate data. */
    var plateNames: List<String> = emptyList(),
    /** Plate settings of the file (multi-plate AC38), parallel to [plateNames]. */
    var plateSettings: List<Map<String, String>> = emptyList(),
) : ThreeMf {
    var exported: List<ExportObject>? = null
    var exportedConfigPath: String? = null
    var exportedPlateNames: List<String> = emptyList()
    var exportedPlateSettings: List<Map<String, String>> = emptyList()

    /** Content of the config file at the time of the export. */
    var exportedConfigText: String? = null

    override fun import(path: String, outDir: String): List<ImportedObject> {
        failure?.let { throw it }
        return objects.mapIndexed { i, o ->
            val mesh = "$outDir/$i.stl"
            Files.copy(from = o.meshPath, to = mesh)
            o.copy(meshPath = mesh)
        }
    }

    override fun load(path: String, outDir: String): ImportedFile {
        failure?.let { throw it }
        val copied = objects.mapIndexed { i, o ->
            Files.mkdirs(outDir)
            val mesh = "$outDir/$i.stl"
            Files.copy(from = o.meshPath, to = mesh)
            fun paint(owner: String, p: ImportedPaint): ImportedPaint {
                fun copy(kind: String, path: String?): String? = path?.let { "$outDir/$owner.$kind".also { target -> Files.copy(from = it, to = target) } }
                return p.copy(color = copy("color", p.color), support = copy("support", p.support), seam = copy("seam", p.seam))
            }
            o.copy(
                meshPath = mesh,
                paint = paint("$i", o.paint),
                parts = o.parts.mapIndexed { j, part ->
                    val partMesh = "$outDir/$i-part-$j.stl"
                    Files.copy(from = part.meshPath, to = partMesh)
                    part.copy(meshPath = partMesh, paint = paint("$i-part-$j", part.paint))
                },
            )
        }
        return ImportedFile(objects = copied, info = info, plateNames = plateNames, plateSettings = plateSettings)
    }

    override fun export(objects: List<ExportObject>, configPath: String, outPath: String, plateNames: List<String>, plateSettings: List<Map<String, String>>) {
        exportedPlateNames = plateNames
        exportedPlateSettings = plateSettings
        failure?.let { throw it }
        exported = objects
        exportedConfigPath = configPath
        exportedConfigText = Files.readText(configPath)
        Files.writeText(path = outPath, text = "3mf")
    }
}
