package de.crysxd.pocketknife.feature.project

import kotlinx.serialization.Serializable

/**
 * Current `project.json` schema (spec projects.md AC26). v2: profile refs + names, snapshots in `profiles.json`.
 * v3 (multi-plate AC22): objects, prime tower and layer items live in [ProjectFile.plates].
 */
const val PROJECT_FORMAT_VERSION = 3

/** A plate (multi-plate spec): its objects, prime tower position and layer items. Printer, profiles and slots are shared by all plates. */
@Serializable
data class ProjectPlate(
    val id: String,
    val name: String,
    val objects: List<ProjectObject> = emptyList(),
    /** Prime tower anchor on the bed (mm, plate coordinates without the printer origin); null = Orca's automatic position. */
    val primeTower: PrimeTowerPlacement? = null,
    /** Pause / filament change / custom G-code at a layer (multi-color spec AC30-AC36). */
    val layerItems: List<LayerItem> = emptyList(),
    /** Multi-plate AC29: "Arrange all plates" keeps this plate's objects where they are. Not written to 3MF. */
    val locked: Boolean = false,
    /**
     * Multi-plate AC36: Plate settings (Orca plate options), Orca key -> serialized value; only the keys that are set (an unset option reads
     * "Same as process"). Merged into the slice request's overrides on top of the project's. Written to 3MF (AC38).
     */
    val settings: Map<String, String> = emptyMap(),
)

/** N plates with N objects each (multi-plate spec). All paths relative to the project folder. */
@Serializable
data class ProjectFile(
    val formatVersion: Int = PROJECT_FORMAT_VERSION,
    val id: String,
    val name: String,
    val createdAt: Long,
    val modifiedAt: Long,
    /** User printer profile id. */
    val printerId: String,
    /** [de.crysxd.pocketknife.profiles.ProfileRef] string: user print profile id or `lib:process/...`. */
    val printProfileId: String,
    /** Filament slots (ProfileRef strings); objects reference an index. v1 of the UI uses slot 0 only. */
    val filamentIds: List<String>,
    /** Display names + colours for the Projects list and for deleted profiles (AC10); refreshed on every save. */
    val profileNames: ProfileNames = ProfileNames(),
    /** Changes to the project's profiles that are not saved into the profiles. Default empty, no migration. */
    val changes: ProjectChanges = ProjectChanges(),
    /** AC10: changes a printer switch dropped, while the "Your changes to ..." prompt waits for Transfer / Discard (survives process death). */
    val pendingTransfer: PendingTransfer? = null,
    /** At least one plate. */
    val plates: List<ProjectPlate>,
    /** Index into [plates] of the plate that was shown last (restored on open, multi-plate AC4). */
    val currentPlate: Int = 0,
    /** Cut models waiting for Paste (multi-plate AC18); their meshes stay in the project folder. */
    val clipboard: List<ProjectObject> = emptyList(),
    /**
     * The project's plate type (Orca's project-level `curr_bed_type`, nozzle-and-plate spec AC11); null = none, the printer's default
     * plate applies. A plate's own bed type (Plate settings) wins over it. Old files read as null (no format bump).
     */
    val plateType: String? = null,
    /**
     * Multi-color: display colour per slot (0xAARRGGBB), parallel to [filamentIds]; a missing entry = the
     * filament's own colour. Never written into a profile.
     */
    val slotColors: List<Long> = emptyList(),
    /** Multi-color flushing volumes (AC47 to AC52); null = automatic from the colours with the profile's multiplier. */
    val flush: FlushSettings? = null,
) {
    /** Index of the current plate, always valid. */
    val currentIndex: Int get() = currentPlate.coerceIn(0, (plates.size - 1).coerceAtLeast(0))

    /** The plate the editor works on. */
    val plate: ProjectPlate get() = plates[currentIndex]

    /** Objects of the current plate (most of the editor works on these). */
    val objects: List<ProjectObject> get() = plate.objects

    val primeTower: PrimeTowerPlacement? get() = plate.primeTower

    val layerItems: List<LayerItem> get() = plate.layerItems

    /** Objects of all plates (clipboard excluded). */
    val allObjects: List<ProjectObject> get() = plates.flatMap { it.objects }

    /** Every object the project still needs meshes for: all plates and the clipboard. */
    val referencedObjects: List<ProjectObject> get() = allObjects + clipboard

    fun withPlate(plateId: String, change: (ProjectPlate) -> ProjectPlate): ProjectFile =
        copy(plates = plates.map { if (it.id == plateId) change(it) else it })

    fun withCurrentPlate(change: (ProjectPlate) -> ProjectPlate): ProjectFile =
        copy(plates = plates.mapIndexed { i, p -> if (i == currentIndex) change(p) else p })

    /** [change] on every object of every plate and of the clipboard (slot changes, override pruning). */
    fun mapAllObjects(change: (ProjectObject) -> ProjectObject): ProjectFile =
        copy(plates = plates.map { p -> p.copy(objects = p.objects.map(change)) }, clipboard = clipboard.map(change))

    /** [change] on the layer items of every plate. */
    fun mapAllLayerItems(change: (LayerItem) -> LayerItem): ProjectFile =
        copy(plates = plates.map { p -> p.copy(layerItems = p.layerItems.map(change)) })

    fun withObjects(objects: List<ProjectObject>): ProjectFile = withCurrentPlate { it.copy(objects = objects) }

    fun withPrimeTower(primeTower: PrimeTowerPlacement?): ProjectFile = withCurrentPlate { it.copy(primeTower = primeTower) }

    fun withLayerItems(layerItems: List<LayerItem>): ProjectFile = withCurrentPlate { it.copy(layerItems = layerItems) }
}

@Serializable
data class PrimeTowerPlacement(val x: Double, val y: Double)

@Serializable
data class LayerItem(
    val id: String,
    /** Z of the layer the item runs before (mm, Orca `CustomGCode::Item::print_z`). */
    val printZ: Double,
    val type: LayerItemType,
    /** [LayerItemType.FilamentChange]: the slot index (0-based) printed from this layer on. */
    val slot: Int = 0,
    /** [LayerItemType.Custom]: the G-code. */
    val gcode: String = "",
)

@Serializable
enum class LayerItemType { Pause, FilamentChange, Custom }

/**
 * Project changes an automatic profile switch (project-changes AC10) took off the project and that Transfer would bring back. [changes] are
 * the dropped changes as they were on the old profiles, [oldSaved] the old profiles' saved values of exactly those keys (per kind, like
 * [changes]); Transfer recomputes the move against the profiles the project uses at that moment. [names] = old profile names for the prompt.
 */
@Serializable
data class PendingTransfer(
    val changes: ProjectChanges,
    val oldSaved: ProjectChanges,
    val names: List<String>,
)

/**
 * Per kind the keys (raw Orca values) whose value differs from the saved profile the project uses (project-changes.md Model).
 * [filaments] has one map per slot, slot 0 is used.
 */
@Serializable
data class ProjectChanges(
    val printer: Map<String, String> = emptyMap(),
    val print: Map<String, String> = emptyMap(),
    val filaments: List<Map<String, String>> = emptyList(),
) {
    val filament: Map<String, String> get() = filaments.firstOrNull().orEmpty()

    val isEmpty: Boolean get() = printer.isEmpty() && print.isEmpty() && filaments.all { it.isEmpty() }

    fun withPrinter(values: Map<String, String>) = copy(printer = values)

    fun withPrint(values: Map<String, String>) = copy(print = values)

    fun withFilament(values: Map<String, String>) = copy(filaments = listOf(values) + filaments.drop(1))

    /**
     * [values] are the changes of the filament in [slot]. Changes belong to the filament (multi-color AC8): every slot of [filamentIds] with the
     * same one gets them, except the colour, which is the slot's own.
     */
    fun withFilament(slot: Int, values: Map<String, String>, filamentIds: List<String>) = copy(
        filaments = filamentIds.mapIndexed { i, id ->
            when {
                i == slot -> values
                id == filamentIds.getOrNull(slot) -> values - COLOUR_KEY + filamentOf(i).filterKeys { it == COLOUR_KEY }
                else -> filamentOf(i)
            }
        },
    )

    /** The changes of the filament in [slot]. */
    fun filamentOf(slot: Int): Map<String, String> = filaments.getOrNull(slot).orEmpty()

    /** A slot without changes takes those of another slot with the same filament (multi-color AC8), without the colour. */
    fun sharedBetweenSlots(filamentIds: List<String>): ProjectChanges {
        if (filaments.all { it.isEmpty() }) return this
        fun values(slot: Int) = filamentOf(slot) - COLOUR_KEY
        return copy(
            filaments = filamentIds.mapIndexed { i, id ->
                if (values(i).isNotEmpty()) return@mapIndexed filamentOf(i)
                val other = filamentIds.indices.firstOrNull { filamentIds[it] == id && values(it).isNotEmpty() } ?: return@mapIndexed filamentOf(i)
                values(other) + filamentOf(i)
            },
        )
    }

    /** Keys equal to the saved profile value are no change any more. */
    fun normalized(savedPrinter: Map<String, String>, savedPrint: Map<String, String>, savedFilaments: List<Map<String, String>>) = ProjectChanges(
        printer = printer.filter { (k, v) -> savedPrinter[k] != v },
        print = print.filter { (k, v) -> savedPrint[k] != v },
        filaments = savedFilaments.mapIndexed { i, saved -> filaments.getOrNull(i).orEmpty().filter { (k, v) -> saved[k] != v } }
            .let { list -> if (list.all { it.isEmpty() }) emptyList() else list },
    )

    private companion object {
        const val COLOUR_KEY = "default_filament_colour"
    }
}

@Serializable
data class ProfileNames(
    val printer: String = "",
    val print: String = "",
    val filaments: List<FilamentLabel> = emptyList(),
)

@Serializable
data class FilamentLabel(
    val name: String,
    /** 0xAARRGGBB */
    val color: Long,
)

/**
 * Resolved Orca configs at the last save (`<project>/profiles.json`, AC9). Kept apart from `project.json` so the Projects list
 * reads only the small file. All values are Orca serialized strings.
 */
@Serializable
data class ProjectSnapshots(
    val printer: Map<String, String>,
    val print: Map<String, String>,
    val filaments: List<Map<String, String>>,
)

/** Profile choice written into a new project (AC11, AC18); empty ids resolve to the fallbacks when the project is opened. */
data class ProjectProfileSet(
    val printerId: String = "",
    val printProfileId: String = "",
    val filamentIds: List<String> = emptyList(),
    val names: ProfileNames = ProfileNames(),
    val snapshots: ProjectSnapshots? = null,
    /** The scratch project's changes (editor before the first import), handed to the new project (project-changes AC16). */
    val changes: ProjectChanges = ProjectChanges(),
    val pendingTransfer: PendingTransfer? = null,
    /** Slot display colours (0xAARRGGBB, parallel to [filamentIds]); empty = every slot shows its filament's colour. */
    val slotColors: List<Long> = emptyList(),
    /** Flushing volumes edited on the empty plate (multi-color AC54); null = automatic. */
    val flush: FlushSettings? = null,
)

@Serializable
data class ProjectObject(
    val id: String,
    val name: String,
    /** Relative: "objects/<id>.stl". */
    val meshFile: String,
    val transform: Transform = Transform(),
    val filamentSlot: Int = 0,
    /** Per-object Orca keys. */
    val overrides: Map<String, String> = emptyMap(),
    /**
     * Multi-part object (multi-color spec, 3MF parts): each part's mesh + slot; empty = one part ([meshFile], [filamentSlot]).
     * [meshFile] stays the merged mesh of all parts (canvas, arrange, older app versions); slicing uses the parts.
     */
    val parts: List<ProjectPart> = emptyList(),
    /**
     * Clone group (instances.md AC17): objects with the same id are clones of one model (one Orca object, N instances) and share
     * [meshFile], [name], [overrides], [filamentSlot] and [parts]. Null = an independent model; a group with one member is an independent model too.
     */
    val cloneGroup: String? = null,
    /**
     * Painting (painting spec AC21): relative path of the immutable paint file (`PKP2`: the engine's split triangles of [meshFile]),
     * `objects/<id>.support.<hash>.pkp`; null = no paint. Only used by a one-part object, a multi-part object stores paint per part.
     * Shared by the clone group (like [meshFile]); older project files have no such field and load unpainted.
     */
    val supportPaint: String? = null,
    /** Seam paint of a one-part object (`objects/<id>.seam.<hash>.pkp`), see [supportPaint]. */
    val seamPaint: String? = null,
    /**
     * Colour paint of a one-part object (`objects/<id>.color.<hash>.pkp`, `PKP3`: state = filament slot 1..24, color-painting spec AC19),
     * see [supportPaint]. Older project files have no such field and load without colour paint.
     */
    val colorPaint: String? = null,
) {
    /** True when this object or one of its parts carries paint (AC3), colour paint included. */
    val hasPaint: Boolean get() = supportPaint != null || seamPaint != null || colorPaint != null || parts.any { it.supportPaint != null || it.seamPaint != null || it.colorPaint != null }

    /** Colour paint on this object or one of its parts. */
    val hasColorPaint: Boolean get() = colorPaint != null || parts.any { it.colorPaint != null }

    /** Every paint file this object points at (relative paths). */
    val paintFiles: List<String> get() = listOfNotNull(supportPaint, seamPaint, colorPaint) + parts.flatMap { listOfNotNull(it.supportPaint, it.seamPaint, it.colorPaint) }

    /** The colour paint files of this object (one per painted mesh). */
    val colorPaintFiles: List<String> get() = listOfNotNull(colorPaint) + parts.mapNotNull { it.colorPaint }

    /** The mesh files that carry the object's paint: [meshFile], or each part's ([ProjectPart.meshFile]). */
    val paintedMeshFiles: List<String> get() = if (parts.isEmpty()) listOf(meshFile) else parts.map { it.meshFile }
}

@Serializable
data class ProjectPart(
    val id: String,
    val name: String,
    /** Relative: "objects/<object id>-<part id>.stl", object coordinates. */
    val meshFile: String,
    val filamentSlot: Int = 0,
    /** Painting AC21: `objects/<object id>-<part id>.support.<hash>.pkp`, one state per triangle of [meshFile]; null = none. */
    val supportPaint: String? = null,
    /** Seam paint of this part, see [supportPaint]. */
    val seamPaint: String? = null,
    /** Colour paint of this part (`objects/<object id>-<part id>.color.<hash>.pkp`, `PKP3`); null = none. */
    val colorPaint: String? = null,
)

@Serializable
data class Transform(
    /** mm, x/y/z of the object's origin on the plate. */
    val position: List<Double> = listOf(0.0, 0.0, 0.0),
    /** Degrees, x/y/z. */
    val rotation: List<Double> = listOf(0.0, 0.0, 0.0),
    val scale: List<Double> = listOf(1.0, 1.0, 1.0),
)

enum class ProjectStatus { Ok, TooNew, Damaged }

/** What the Projects list needs; built without touching meshes. */
data class ProjectSummary(
    val id: String,
    val status: ProjectStatus,
    /** Folder name when [status] is [ProjectStatus.Damaged]. */
    val name: String,
    val modifiedAt: Long,
    val printerId: String?,
    /** From the project's profile names (never touches the profile store). */
    val printerName: String,
    val objectCount: Int,
    /** 0xAARRGGBB per used filament slot. */
    val filamentColors: List<Long>,
    /** Absolute; null when no thumbnail was rendered yet. */
    val thumbnailPath: String?,
    /** Goes up whenever the thumbnail is rewritten (same path); the UIs reload the picture on a change. */
    val thumbnailVersion: Int = 0,
)
