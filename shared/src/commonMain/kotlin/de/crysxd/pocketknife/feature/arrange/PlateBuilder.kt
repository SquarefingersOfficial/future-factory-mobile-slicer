package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.canvas.Bed
import de.crysxd.pocketknife.engine.Plate
import de.crysxd.pocketknife.engine.PlateInstance
import de.crysxd.pocketknife.engine.PlateLayerItem
import de.crysxd.pocketknife.engine.PlateObject
import de.crysxd.pocketknife.engine.PlatePart
import de.crysxd.pocketknife.feature.project.LayerItem
import de.crysxd.pocketknife.feature.project.LayerItemType
import de.crysxd.pocketknife.feature.project.ProjectObject
import de.crysxd.pocketknife.feature.project.ProjectPart
import de.crysxd.pocketknife.settings.print.ObjectOverrides

/**
 * Project objects as the engine takes them: bed coordinates + the printer's origin, per-object overrides.
 * Z is the object's real Z; the engine re-drops every instance onto the bed from whatever Z it is given.
 */
object PlateBuilder {

    /**
     * A clone group becomes one object with one instance per clone (instances.md AC18); the first member gives name, settings, filament
     * slot and parts (members share them, AC17).
     *
     * [slots] = the project's filament slot count. With one slot the plate is exactly as before (no filament keys, merged meshes; multi-color
     * spec AC27); with more, every object carries its 1-based slot and multi-part objects their parts ([partPath]). Slots beyond [slots]
     * print with the last slot.
     *
     * Painting (AC23): [paintPath] turns a relative paint file of the project into the absolute path the engine reads (absolute only at runtime,
     * never persisted). Paint lives on the part meshes of a multi-part object, so a painted multi-part object is sent as parts even with one slot.
     */
    fun plate(
        objects: List<ProjectObject>,
        meshPath: (ProjectObject) -> String,
        bed: Bed,
        slots: Int = 1,
        partPath: (ProjectPart) -> String = { error("no part path") },
        layerItems: List<LayerItem> = emptyList(),
        paintPath: (String) -> String = { error("no paint path") },
        /** False: colour paint stays out of the plate (a free user's "Slice in one color", color painting AC12); support / seam paint go on. */
        colorPaint: Boolean = true,
    ): Plate = Plate(
        layerItems = engineItems(layerItems, slots),
        objects = CloneGroups.groups(objects).map { group ->
            val o = group.first()
            val multi = slots > 1
            fun slot(index: Int) = index.coerceIn(0, slots - 1) + 1
            val sendParts = o.parts.isNotEmpty() && (multi || o.hasPaint)
            PlateObject(
                name = o.name,
                meshPath = meshPath(o),
                overrides = ObjectOverrides.pruned(o.overrides),
                filament = if (multi) slot(o.filamentSlot) else null,
                parts = if (sendParts) {
                    o.parts.map {
                        PlatePart(
                            name = it.name,
                            meshPath = partPath(it),
                            filament = slot(it.filamentSlot),
                            supportPaint = it.supportPaint?.let(paintPath),
                            seamPaint = it.seamPaint?.let(paintPath),
                            colorPaint = it.colorPaint.takeIf { colorPaint }?.let(paintPath),
                        )
                    }
                } else {
                    null
                },
                supportPaint = if (sendParts) null else o.supportPaint?.let(paintPath),
                seamPaint = if (sendParts) null else o.seamPaint?.let(paintPath),
                colorPaint = if (sendParts) null else o.colorPaint.takeIf { colorPaint }?.let(paintPath),
                instances = group.map { c ->
                    PlateInstance(
                        position = listOf(c.transform.position[0] + bed.originX, c.transform.position[1] + bed.originY, c.transform.position[2]),
                        rotation = c.transform.rotation,
                        scale = c.transform.scale,
                    )
                },
            )
        },
    )

    /**
     * Layer items as the engine takes them (multi-color AC35). A filament change needs two slots; a custom item without text has nothing to run.
     * Null when nothing is left, so single-filament plates without items stay exactly as before.
     */
    fun engineItems(items: List<LayerItem>, slots: Int): List<PlateLayerItem>? = items.sortedBy { it.printZ }.mapNotNull { item ->
        when (item.type) {
            LayerItemType.Pause -> PlateLayerItem(printZ = item.printZ, type = "pause")
            LayerItemType.FilamentChange -> if (slots > 1) PlateLayerItem(printZ = item.printZ, type = "tool_change", extruder = item.slot.coerceIn(0, slots - 1) + 1) else null
            LayerItemType.Custom -> item.gcode.takeIf { it.isNotBlank() }?.let { PlateLayerItem(printZ = item.printZ, type = "custom", gcode = it) }
        }
    }.ifEmpty { null }
}
