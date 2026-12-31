package de.crysxd.pocketknife.feature.project

/** An object read from a 3MF: mesh written as STL to [meshPath] (all parts merged). */
data class ImportedObject(
    val name: String,
    val meshPath: String,
    val transform: Transform,
    /** The object's printable parts (volumes), empty when the engine reported none. Meshes in object coordinates. */
    val parts: List<ImportedPart> = emptyList(),
    /** 0-based plate of the file the object sits on (`transform.position` is plate-local); 0 for files without plates. */
    val plate: Int = 0,
    /** Paint of an object of exactly one part (the engine lists it on the object entry too): absolute paths in the scratch folder, color-painting AC24. */
    val paint: ImportedPaint = ImportedPaint(),
)

/** One printable volume of an object: [meshPath] STL, [extruder] = the file's filament, 1-based. */
data class ImportedPart(
    val name: String,
    val meshPath: String,
    val extruder: Int,
    val paint: ImportedPaint = ImportedPaint(),
)

/**
 * The paint the engine wrote for a mesh of a 3MF (color-painting AC24): absolute paths of the paint files (null = none),
 * [colorFilaments] = the file's 1-based filament numbers the colour paint uses (its states).
 */
data class ImportedPaint(
    val color: String? = null,
    val support: String? = null,
    val seam: String? = null,
    val colorFilaments: List<Int> = emptyList(),
) {
    val any: Boolean get() = color != null || support != null || seam != null
}

/** A filament of the file's project config (3MF multi-color import, AC38 to AC40). */
data class FileFilament(
    /** 0xAARRGGBB, null when the file has no colour for it. */
    val color: Long?,
    /** Preset name (`filament_settings_id`), "" when unknown. */
    val name: String,
    /** Orca filament id (`filament_ids`, e.g. GFA00), "" when unknown. */
    val orcaId: String,
    /** `filament_type`, e.g. PLA; "" when unknown. */
    val type: String,
)

enum class ThreeMfSource { Bambu, Orca, Prusa, Other }

/** What the engine knows about the file beyond the meshes. */
data class ThreeMfInfo(
    val source: ThreeMfSource = ThreeMfSource.Other,
    /** The `Application` metadata ("BambuStudio-02.01.00.59"), "" when missing. */
    val application: String = "",
    /** The `Origin` metadata of Bambu / Orca files, "" when missing. */
    val origin: String = "",
    /** Some part carries multi-material painting (AC41). */
    val painted: Boolean = false,
    /** Volumes that are not printed (modifiers, negative volumes, support blockers) and were left out. */
    val skippedVolumes: Int = 0,
    val filaments: List<FileFilament> = emptyList(),
    /** Union of the 1-based filament numbers the colour paint of every part uses (empty = no colour paint), color-painting AC25. */
    val paintFilaments: List<Int> = emptyList(),
    /** Colour states above the file's filament count (or above 24) were set back to the part's own filament. */
    val paintClamped: Boolean = false,
    /** Parts whose paint was left out (it did not survive the mesh round trip). */
    val paintDropped: Int = 0,
)

/** A read 3MF: its objects (one per instance) and the file info. */
data class ImportedFile(
    val objects: List<ImportedObject>,
    val info: ThreeMfInfo = ThreeMfInfo(),
    /** Plate names in plate order ("" = unnamed); empty when the file has no plate data (Prusa, generic: one plate). */
    val plateNames: List<String> = emptyList(),
    /** Plate settings per plate (multi-plate AC38) in [ProjectPlate.settings] form, parallel to [plateNames]; empty = none. */
    val plateSettings: List<Map<String, String>> = emptyList(),
)

/** An object to write into a 3MF. */
data class ExportObject(
    val name: String,
    val meshPath: String,
    val transform: Transform,
    /** Per-object Orca keys, written as the object's settings in the 3MF. */
    val overrides: Map<String, String> = emptyMap(),
    /** Clone group (instances.md AC18): consecutive objects with the same group become one 3MF object with several instances. */
    val cloneGroup: String? = null,
    /** 0-based plate; `transform.position` is plate-local (the engine adds the plate's offset in the file). */
    val plate: Int = 0,
    /** Painting AC24: absolute path of the support paint file of [meshPath] (one-part object); null = none. */
    val supportPaint: String? = null,
    /** Absolute path of the seam paint file of [meshPath]; null = none. */
    val seamPaint: String? = null,
    /** Color painting AC21: absolute path of the colour paint file (`PKP3`) of [meshPath]; null = none. */
    val colorPaint: String? = null,
    /**
     * Painted multi-part objects only (paint lives on the part meshes): each part with its paint; [meshPath] is then not read. Empty =
     * [meshPath] is the whole object (as before: multi-part objects without paint go out as one merged mesh).
     */
    val parts: List<ExportPart> = emptyList(),
)

/** A part of a painted [ExportObject]: STL in object coordinates, 1-based filament slot, paint file paths (absolute). */
data class ExportPart(
    val name: String,
    val meshPath: String,
    val filament: Int,
    val supportPaint: String? = null,
    val seamPaint: String? = null,
    val colorPaint: String? = null,
)

class ThreeMfException(val reason: Reason, message: String? = null) : Exception(message) {
    enum class Reason { Unreadable, NoModels }
}

/** Orca-compatible 3MF through libslic3r (spec projects.md AC24/AC25). Blocking; call from IO. */
interface ThreeMf {
    /** Reads [path], writes each object's mesh as STL into [outDir]. Throws [ThreeMfException]. */
    fun import(path: String, outDir: String): List<ImportedObject>

    /** [import] plus parts and the file's filaments. Default: objects only, no info. */
    fun load(path: String, outDir: String): ImportedFile = ImportedFile(objects = import(path = path, outDir = outDir))

    /**
     * Writes [objects] + the assembled engine config file [configPath] (`ConfigAssembler`, AC13) to [outPath].
     * [plateNames] = the plates in order (AC24, "" = unnamed); empty = one plate. Plates beyond the names are created for objects on them.
     * [plateSettings] = each plate's [ProjectPlate.settings] (AC38), parallel to [plateNames]; empty = none.
     */
    fun export(
        objects: List<ExportObject>,
        configPath: String,
        outPath: String,
        plateNames: List<String> = emptyList(),
        plateSettings: List<Map<String, String>> = emptyList(),
    )
}

/** Until the native `pk_load_3mf` / `pk_export_3mf` land. */
object UnavailableThreeMf : ThreeMf {
    override fun import(path: String, outDir: String): List<ImportedObject> =
        throw ThreeMfException(ThreeMfException.Reason.Unreadable, "3MF engine not available")

    override fun export(objects: List<ExportObject>, configPath: String, outPath: String, plateNames: List<String>, plateSettings: List<Map<String, String>>) =
        throw ThreeMfException(ThreeMfException.Reason.Unreadable, "3MF engine not available")
}
