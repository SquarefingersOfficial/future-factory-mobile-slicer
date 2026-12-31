package de.crysxd.pocketknife.settings.printer

import de.crysxd.pocketknife.core.Strings.PrinterEditor as T
import de.crysxd.pocketknife.settings.schema.AreaList
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Option
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.DraftReader
import de.crysxd.pocketknife.settings.schema.EnumPick
import de.crysxd.pocketknife.settings.schema.FactId
import de.crysxd.pocketknife.settings.schema.InfoGroups
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.Percent
import de.crysxd.pocketknife.settings.schema.PointPart
import de.crysxd.pocketknife.settings.schema.Help
import de.crysxd.pocketknife.settings.schema.SummaryScope
import de.crysxd.pocketknife.settings.schema.TabBuilder
import de.crysxd.pocketknife.settings.gcode.GcodeText
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.schema.Placeholder
import de.crysxd.pocketknife.settings.schema.Rect
import de.crysxd.pocketknife.settings.schema.RectPart
import de.crysxd.pocketknife.settings.schema.RectSide
import de.crysxd.pocketknife.settings.schema.Rule
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Schema
import de.crysxd.pocketknife.settings.schema.hiding
import de.crysxd.pocketknife.settings.schema.SectionIcon
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.VectorItem
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.schema

/**
 * The Printer schema (printers spec table). Built per editing session because the "Default plate" options
 * depend on the model; a printer without a choice of plates has no such row. Everything else is a fixed table.
 */
internal object PrinterSchema {
    const val NAME_ID = "name"
    const val NOZZLE_ID = "nozzle"
    const val NOZZLE_KEY = "nozzle_diameter"

    /** Row ids of the G-code fields (the G-code error sheet names one of them, AC26). */
    /** Field label per G-code config key (AC26 "Edit <field>"). */
    val gcodeLabels: Map<String, String> = mapOf(
        "machine_start_gcode" to T.GCODE_START,
        "machine_end_gcode" to T.GCODE_END,
        "before_layer_change_gcode" to T.GCODE_BEFORE_LAYER,
        "layer_change_gcode" to T.GCODE_LAYER,
        "machine_pause_gcode" to T.GCODE_PAUSE,
        "change_filament_gcode" to T.GCODE_CHANGE_FILAMENT,
    )

    val gcodeKeys: Map<String, String> = mapOf(
        "machine_start_gcode" to "gcode_start",
        "machine_end_gcode" to "gcode_end",
        "before_layer_change_gcode" to "gcode_before_layer",
        "layer_change_gcode" to "gcode_layer",
        "machine_pause_gcode" to "gcode_pause",
        "change_filament_gcode" to "gcode_change_filament",
    )

    private fun floats(default: Double) = VectorItem(index = 0, inner = Scalar(type = OrcaType.Floats, default = Value.Num(default)))

    private fun scalar(default: Double) = Scalar(type = OrcaType.Float, default = Value.Num(default))

    private fun bools(default: Boolean) = VectorItem(index = 0, inner = Scalar(type = OrcaType.Bools, default = Value.Flag(default)))

    private fun enums(default: String, vararg ids: String) =
        VectorItem(index = 0, inner = EnumPick(values = ids.toSet(), default = Value.Choice(default)))

    private fun option(id: String, label: String) = Option(id = id, label = label, description = null)

    private fun p(label: String, insert: String) = Placeholder(label = label, insert = insert)

    private val temps = listOf(
        p(T.CHIP_NOZZLE_TEMP_FIRST, "[nozzle_temperature_initial_layer]"),
        p(T.CHIP_BED_TEMP_FIRST, "[bed_temperature_initial_layer_single]"),
    )
    private val layers = listOf(
        p(T.CHIP_LAYER_NUM, "[layer_num]"),
        p(T.CHIP_LAYER_Z, "[layer_z]"),
        p(T.CHIP_MAX_LAYER_Z, "[max_layer_z]"),
        p(T.CHIP_LAYER_COUNT, "[total_layer_count]"),
    )

    /** AC23: placeholder chips per G-code field. */
    val startChips: List<Placeholder> = temps + listOf(
        p(T.CHIP_BED_X, "{print_bed_max[0]}"),
        p(T.CHIP_BED_Y, "{print_bed_max[1]}"),
        p(T.CHIP_PRINT_MIN_X, "{first_layer_print_min[0]}"),
        p(T.CHIP_PRINT_MIN_Y, "{first_layer_print_min[1]}"),
        p(T.CHIP_PRINT_MAX_X, "{first_layer_print_max[0]}"),
        p(T.CHIP_PRINT_MAX_Y, "{first_layer_print_max[1]}"),
    )
    val endChips: List<Placeholder> = listOf(p(T.CHIP_MAX_LAYER_Z, "[max_layer_z]")) + temps
    val layerChips: List<Placeholder> = layers

    private val flavors = listOf(
        option("marlin2", T.FLAVOR_MARLIN2),
        option("marlin", T.FLAVOR_MARLIN),
        option("klipper", T.FLAVOR_KLIPPER),
        option("reprapfirmware", T.FLAVOR_REPRAP),
    )

    private val zHopTypes = listOf(
        option("Auto Lift", T.ZHOP_AUTO),
        option("Normal Lift", T.ZHOP_NORMAL),
        option("Slope Lift", T.ZHOP_SLOPE),
        option("Spiral Lift", T.ZHOP_SPIRAL),
    )

    private val surfaces = listOf(
        option("All Surfaces", T.SURFACES_ALL),
        option("Top Only", T.SURFACES_TOP),
        option("Bottom Only", T.SURFACES_BOTTOM),
        option("Top and Bottom", T.SURFACES_TOP_BOTTOM),
    )

    private val custom = Condition.Fact(FactId.CustomProfile)
    private val zHopOn = Condition.Gt(key = "z_hop", n = 0.0)
    private val wipeOn = Condition.Eq(key = "wipe", raw = "1")

    /** Rectangle of `printable_area`, null for a custom shape or a missing value. */
    internal fun bed(r: DraftReader): Rect? = r.raw("printable_area")?.let { AreaList.parseRects(it) }?.singleOrNull()

    private fun areas(r: DraftReader): List<Rect> = r.raw("bed_exclude_area")?.let { AreaList.parseRects(it) }.orEmpty()

    /** A bed without area: no value, or every corner at the same point ("0x0,0x0,0x0,0x0", "0x0"). */
    private val bedRule = Rule { r ->
        val raw = r.raw("printable_area")?.trim().orEmpty()
        if (raw.isEmpty() || raw.split(',').map { it.trim() }.distinct().size == 1) T.WARN_BED_ZERO else null
    }

    private val startRule = Rule { r -> if (r.raw("machine_start_gcode").isNullOrBlank()) T.WARN_START_EMPTY else null }

    private val layerMinRule = Rule { r ->
        val nozzle = r.number("nozzle_diameter") ?: return@Rule null
        val min = r.number("min_layer_height") ?: return@Rule null
        val max = r.number("max_layer_height")
        when {
            min > nozzle * 0.8 + EPS -> T.WARN_LAYER_MIN
            max != null && max > 0.0 && max < min - EPS -> T.WARN_LAYER_ORDER
            else -> null
        }
    }

    private val layerMaxRule = Rule { r ->
        val nozzle = r.number("nozzle_diameter") ?: return@Rule null
        val max = r.number("max_layer_height") ?: return@Rule null
        if (max > 0.0 && max > nozzle + EPS) T.WARN_LAYER_MAX else null
    }

    private val excludedRule = Rule { r ->
        val list = areas(r)
        val bed = bed(r)
        val outside = bed != null && list.any { a ->
            a.x < bed.x - EPS || a.y < bed.y - EPS || a.x + a.w > bed.x + bed.w + EPS || a.y + a.d > bed.y + bed.d + EPS
        }
        val overlap = list.indices.any { i -> (i + 1 until list.size).any { j -> overlaps(list[i], list[j]) } }
        when {
            outside -> T.WARN_EXCLUDED_OUTSIDE
            overlap -> T.WARN_EXCLUDED_OVERLAP
            else -> null
        }
    }

    internal fun overlaps(a: Rect, b: Rect): Boolean =
        a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.d && b.y < a.y + a.d

    private const val EPS = 1e-9

    /** Library printers have no Nozzle and no Plate row (nozzle-and-plate AC10: both live on the Printer tab's cards); custom printers a Nozzle diameter. */
    fun build(): Schema = build(withGenerated = true)

    private fun build(withGenerated: Boolean): Schema = buildRows(withGenerated = withGenerated).hiding(PrinterDependencies.hide)

    private fun buildRows(withGenerated: Boolean): Schema {
        val curated = if (withGenerated) curatedKeys else emptySet()
        return schema(Kind.Printer, Navigation.Pages, helpFor = ::helpOf) {
        tab(id = "basic", title = T.TAB_BASIC, icon = SectionIcon.Bed, summary = ::basicSummary) {
            rule(bedRule)
            text(id = NAME_ID, key = null, label = T.NAME)
            number(id = "bed_w", key = "printable_area", label = T.BED_X, codec = RectPart(RectSide.Width), unit = "mm", min = 1.0, decimals = 1)
            number(id = "bed_d", key = "printable_area", label = T.BED_Y, codec = RectPart(RectSide.Depth), unit = "mm", min = 1.0, decimals = 1)
            number(id = "bed_x", key = "printable_area", label = T.ORIGIN_X, codec = RectPart(RectSide.X), unit = "mm", decimals = 1, view = View.Advanced)
            number(id = "bed_y", key = "printable_area", label = T.ORIGIN_Y, codec = RectPart(RectSide.Y), unit = "mm", decimals = 1, view = View.Advanced)
            number(id = "height", key = "printable_height", label = T.HEIGHT, codec = scalar(250.0), unit = "mm", min = 1.0, decimals = 1)
            number(
                id = NOZZLE_ID,
                key = NOZZLE_KEY,
                label = T.NOZZLE_DIAMETER,
                codec = floats(0.4),
                unit = "mm",
                min = 0.01,
                decimals = 2,
                visibleWhen = custom,
                modifiedExempt = true,
            )
            pick(
                id = "flavor",
                key = "gcode_flavor",
                label = T.FLAVOR,
                codec = EnumPick(values = flavors.map { it.id }.toSet(), default = Value.Choice("marlin2")),
                options = flavors,
            )
            number(id = "z_offset", key = "z_offset", label = T.Z_OFFSET, codec = scalar(0.0), unit = "mm", decimals = 2)
            areas(id = "exclude", key = "bed_exclude_area", label = T.EXCLUDED_AREAS, codec = AreaList(), view = View.Advanced, rules = listOf(excludedRule))
            if (withGenerated) generated(tab = "basic", taken = curated)
        }
        tab(id = "extruder", title = T.TAB_EXTRUDER, icon = SectionIcon.Extruder, summary = ::extruderSummary) {
            number(id = "retract_len", key = "retraction_length", label = T.RETRACTION_LENGTH, codec = floats(0.8), unit = "mm", min = 0.0, decimals = 2)
            number(id = "retract_speed", key = "retraction_speed", label = T.RETRACTION_SPEED, codec = floats(30.0), unit = "mm/s", min = 0.0, decimals = 0)
            number(id = "deretract_speed", key = "deretraction_speed", label = T.DERETRACTION_SPEED, codec = floats(0.0), unit = "mm/s", min = 0.0, decimals = 0)
            number(id = "z_hop", key = "z_hop", label = T.Z_HOP, codec = floats(0.4), unit = "mm", min = 0.0, decimals = 2)
            toggle(id = "retract_layer", key = "retract_when_changing_layer", label = T.RETRACT_ON_LAYER, codec = bools(true))
            number(id = "restart_extra", key = "retract_restart_extra", label = T.RESTART_EXTRA, codec = floats(0.0), unit = "mm", decimals = 2, view = View.Advanced)
            number(id = "travel_min", key = "retraction_minimum_travel", label = T.TRAVEL_THRESHOLD, codec = floats(1.0), unit = "mm", min = 0.0, decimals = 2, view = View.Advanced)
            toggle(id = "wipe", key = "wipe", label = T.WIPE, codec = bools(false), view = View.Advanced)
            number(id = "wipe_dist", key = "wipe_distance", label = T.WIPE_DISTANCE, codec = floats(1.0), unit = "mm", min = 0.0, decimals = 2, view = View.Advanced, enabledWhen = wipeOn)
            number(
                id = "wipe_retract",
                key = "retract_before_wipe",
                label = T.RETRACT_BEFORE_WIPE,
                codec = VectorItem(index = 0, inner = Percent(default = Value.Measure(v = 100.0, percent = true))),
                unit = "%",
                min = 0.0,
                max = 100.0,
                decimals = 0,
                view = View.Advanced,
                enabledWhen = wipeOn,
            )
            pick(
                id = "z_hop_type",
                key = "z_hop_types",
                label = T.Z_HOP_TYPE,
                codec = enums("Slope Lift", *zHopTypes.map { it.id }.toTypedArray()),
                options = zHopTypes,
                view = View.Advanced,
                enabledWhen = zHopOn,
            )
            pick(
                id = "z_hop_surfaces",
                key = "retract_lift_enforce",
                label = T.Z_HOP_SURFACES,
                codec = enums("All Surfaces", *surfaces.map { it.id }.toTypedArray()),
                options = surfaces,
                view = View.Advanced,
                enabledWhen = zHopOn,
            )
            number(id = "lift_above", key = "retract_lift_above", label = T.LIFT_ABOVE, codec = floats(0.0), unit = "mm", min = 0.0, decimals = 2, view = View.Advanced, enabledWhen = zHopOn)
            number(id = "lift_below", key = "retract_lift_below", label = T.LIFT_BELOW, codec = floats(0.0), unit = "mm", min = 0.0, decimals = 2, view = View.Advanced, enabledWhen = zHopOn)
            number(id = "travel_slope", key = "travel_slope", label = T.TRAVEL_ANGLE, codec = floats(3.0), unit = "°", min = 1.0, max = 90.0, decimals = 0, view = View.Advanced, enabledWhen = zHopOn)
            number(id = "layer_min", key = "min_layer_height", label = T.MIN_LAYER, codec = floats(0.07), unit = "mm", min = 0.0, decimals = 2, view = View.Advanced, rules = listOf(layerMinRule))
            number(id = "layer_max", key = "max_layer_height", label = T.MAX_LAYER, codec = floats(0.0), unit = "mm", min = 0.0, decimals = 2, view = View.Advanced, rules = listOf(layerMaxRule))
            if (withGenerated) generated(tab = "extruder", taken = curated)
        }
        tab(id = "motion", title = T.TAB_MOTION, icon = SectionIcon.Motion, advancedOnlyListed = true, summary = ::motionSummary) {
            fun limit(id: String, key: String, label: String, unit: String, decimals: Int = 0) =
                number(id = id, key = key, label = label, codec = floats(0.0), unit = unit, min = 0.0, decimals = decimals, view = View.Advanced)
            limit("speed_x", "machine_max_speed_x", T.SPEED_X, "mm/s")
            limit("speed_y", "machine_max_speed_y", T.SPEED_Y, "mm/s")
            limit("speed_z", "machine_max_speed_z", T.SPEED_Z, "mm/s")
            limit("speed_e", "machine_max_speed_e", T.SPEED_E, "mm/s")
            limit("accel_x", "machine_max_acceleration_x", T.ACCEL_X, "mm/s²")
            limit("accel_y", "machine_max_acceleration_y", T.ACCEL_Y, "mm/s²")
            limit("accel_z", "machine_max_acceleration_z", T.ACCEL_Z, "mm/s²")
            limit("accel_e", "machine_max_acceleration_e", T.ACCEL_E, "mm/s²")
            limit("accel_extruding", "machine_max_acceleration_extruding", T.ACCEL_EXTRUDING, "mm/s²")
            limit("accel_retracting", "machine_max_acceleration_retracting", T.ACCEL_RETRACTING, "mm/s²")
            limit("accel_travel", "machine_max_acceleration_travel", T.ACCEL_TRAVEL, "mm/s²")
            limit("jerk_x", "machine_max_jerk_x", T.JERK_X, "mm/s", decimals = 1)
            limit("jerk_y", "machine_max_jerk_y", T.JERK_Y, "mm/s", decimals = 1)
            limit("jerk_z", "machine_max_jerk_z", T.JERK_Z, "mm/s", decimals = 1)
            limit("jerk_e", "machine_max_jerk_e", T.JERK_E, "mm/s", decimals = 1)
            limit("junction", "machine_max_junction_deviation", T.JUNCTION_DEVIATION, "mm", decimals = 3)
            toggle(id = "emit_limits", key = "emit_machine_limits_to_gcode", label = T.EMIT_LIMITS, codec = Scalar(type = OrcaType.Bool, default = Value.Flag(false)), view = View.Advanced)
            if (withGenerated) generated(tab = "motion", taken = curated)
        }
        tab(id = "gcode", title = T.TAB_GCODE, icon = SectionIcon.Gcode, summary = ::gcodeSummary) {
            fun code(key: String, label: String, chips: List<Placeholder>, view: View, rules: List<Rule> = emptyList()) =
                gcode(
                    id = gcodeKeys.getValue(key),
                    key = key,
                    label = label,
                    codec = Scalar(type = OrcaType.String, default = Value.Text("")),
                    placeholders = chips,
                    infoGroupsId = InfoGroups.ORCA,
                    view = view,
                    rules = rules,
                )
            code("machine_start_gcode", T.GCODE_START, startChips, View.Simple, listOf(startRule))
            code("machine_end_gcode", T.GCODE_END, endChips, View.Simple)
            code("before_layer_change_gcode", T.GCODE_BEFORE_LAYER, layerChips, View.Advanced)
            code("layer_change_gcode", T.GCODE_LAYER, layerChips, View.Advanced)
            code("machine_pause_gcode", T.GCODE_PAUSE, layerChips, View.Advanced)
            code("change_filament_gcode", T.GCODE_CHANGE_FILAMENT, layerChips, View.Advanced)
            if (withGenerated) generated(tab = "gcode", taken = curated)
        }
        if (withGenerated) {
            tab(id = "notes", title = T.TAB_NOTES, icon = SectionIcon.Notes, plain = true, summary = ::notesSummary) {
                generated(tab = "notes", taken = curated)
            }
        }
        }
    }

    /** Keys the curated rows already edit (generated rows with such a key are skipped). */
    private val curatedKeys: Set<String> by lazy {
        build(withGenerated = false).tabs.flatMap { t -> t.fields }.mapNotNull { it.key }.toSet()
    }

    private fun helpOf(key: String): Help? = PrinterGenerated.help[key]?.let { Help(text = it.text, defaultRaw = it.default) }

    // ---- generated rows ----

    private fun TabBuilder.generated(tab: String, taken: Set<String>) {
        val rows = PrinterGenerated.rows.filter { it.tab == tab && it.key !in taken }
        for ((groupId, list) in rows.groupBy { it.groupId }) {
            group(id = groupId, title = list.first().groupTitle) {
                for (row in list) when (row.kind) {
                    "Number" -> number(
                        id = row.key,
                        key = row.key,
                        label = row.label,
                        codec = numberCodec(row),
                        unit = row.unit,
                        min = row.min,
                        max = row.max,
                        decimals = row.decimals,
                        view = View.Advanced,
                        enabledWhen = condition(row),
                    )
                    "Toggle" -> toggle(
                        id = row.key,
                        key = row.key,
                        label = row.label,
                        codec = if (row.vector) bools(row.default == "1") else Scalar(type = OrcaType.Bool, default = Value.Flag(row.default == "1")),
                        view = View.Advanced,
                        enabledWhen = condition(row),
                    )
                    "Pick" -> {
                        val default = row.default.takeIf { it in row.enumIds } ?: row.enumIds.first()
                        val pick = EnumPick(values = row.enumIds.toSet(), default = Value.Choice(default))
                        pick(
                            id = row.key,
                            key = row.key,
                            label = row.label,
                            codec = if (row.vector) VectorItem(index = 0, inner = pick) else pick,
                            options = row.enumIds.indices.map { option(row.enumIds[it], row.enumLabels[it]) },
                            view = View.Advanced,
                            enabledWhen = condition(row),
                        )
                    }
                    "Point" -> {
                        val parts = row.default.split(',')
                        for ((index, axis) in listOf("X", "Y").withIndex()) {
                            number(
                                id = "${row.key}_${axis.lowercase()}",
                                key = row.key,
                                label = "${row.label} $axis",
                                codec = PointPart(index = index, default = Value.Num(parts.getOrNull(index)?.toDoubleOrNull() ?: 0.0)),
                                unit = row.unit,
                                min = row.min,
                                decimals = 1,
                                view = View.Advanced,
                            )
                        }
                    }
                    "Text" -> text(
                        id = row.key,
                        key = row.key,
                        label = row.label,
                        codec = Scalar(type = OrcaType.String, default = Value.Text(row.default)),
                        view = View.Advanced,
                    )
                    "Gcode" -> gcode(
                        id = row.key,
                        key = row.key,
                        label = row.label,
                        codec = Scalar(type = OrcaType.String, default = Value.Text("")),
                        placeholders = if (tab == "gcode") layerChips else emptyList(),
                        infoGroupsId = if (tab == "gcode") InfoGroups.ORCA else null,
                        view = if (tab == "notes") View.Simple else View.Advanced,
                    )
                    else -> error("unknown generated row kind ${row.kind}")
                }
            }
        }
    }

    private fun numberCodec(row: GeneratedRow) = Scalar(
        type = when {
            row.vector && row.decimals == 0 -> OrcaType.Ints
            row.vector -> OrcaType.Floats
            row.decimals == 0 -> OrcaType.Int
            else -> OrcaType.Float
        },
        default = Value.Num(row.default.toDoubleOrNull() ?: 0.0),
    ).let { if (row.vector) VectorItem(index = 0, inner = it) else it }

    private fun condition(row: GeneratedRow): Condition? =
        row.enabledWhen?.let { Condition.Eq(key = it.substringBefore('='), raw = it.substringAfter('=')) }

    // ---- section summaries (Pages menu) ----

    private fun basicSummary(s: SummaryScope): String {
        val r = s.reader
        val f = s.fmt
        val rect = bed(r)
        val height = r.number("printable_height")?.let { f.number(it, 1) }.orEmpty()
        val size = if (rect == null) "${T.SUMMARY_CUSTOM_BED} × $height mm" else "${f.number(rect.w, 1)} × ${f.number(rect.d, 1)} × $height mm"
        val flavor = r.text("gcode_flavor").orEmpty().let { id -> flavors.firstOrNull { it.id == id }?.label ?: id }
        return T.summaryBasic(bed = size, flavor = flavor)
    }

    private fun extruderSummary(s: SummaryScope): String {
        val r = s.reader
        val f = s.fmt
        val hop = r.number("z_hop")?.takeIf { it > 0.0 }?.let { f.number(it, 2) }
        return T.summaryExtruder(
            length = f.number(r.number("retraction_length") ?: 0.0, 2),
            speed = f.number(r.number("retraction_speed") ?: 0.0, 0),
            zHop = hop,
        )
    }

    private fun motionSummary(s: SummaryScope): String =
        T.summaryMotion(
            speed = s.fmt.number(s.reader.number("machine_max_speed_x") ?: 0.0, 0),
            accel = s.fmt.number(s.reader.number("machine_max_acceleration_extruding") ?: 0.0, 0),
        )

    private fun lines(s: SummaryScope, key: String): Int =
        s.reader.raw(key).orEmpty().let { GcodeText.lineCount(ValueSerializer.unescapeString(it) ?: it) }

    private fun gcodeSummary(s: SummaryScope): String = T.summaryGcode(start = lines(s, "machine_start_gcode"), end = lines(s, "machine_end_gcode"))

    private fun notesSummary(s: SummaryScope): String = Strings.editLines(lines(s, "printer_notes"))

    fun compiled(): CompiledSchema = CompiledSchema(build())

    /** What tests and the integrity check use. */
    val default: CompiledSchema by lazy { compiled() }
}
