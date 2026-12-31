package de.crysxd.pocketknife.settings.filament

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.Strings.FilamentEditor as T
import de.crysxd.pocketknife.profiles.FilamentColors
import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.settings.gcode.GcodeText
import de.crysxd.pocketknife.settings.schema.Auto
import de.crysxd.pocketknife.settings.schema.ColourHex
import de.crysxd.pocketknife.settings.schema.Codec
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.DraftReader
import de.crysxd.pocketknife.settings.schema.EnumPick
import de.crysxd.pocketknife.settings.schema.FactId
import de.crysxd.pocketknife.settings.schema.FieldScope
import de.crysxd.pocketknife.settings.schema.Help
import de.crysxd.pocketknife.settings.schema.InfoGroups
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.Option
import de.crysxd.pocketknife.settings.schema.Percent
import de.crysxd.pocketknife.settings.schema.Placeholder
import de.crysxd.pocketknife.settings.schema.Rule
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Schema
import de.crysxd.pocketknife.settings.schema.hiding
import de.crysxd.pocketknife.settings.schema.SectionIcon
import de.crysxd.pocketknife.settings.schema.StringsItem
import de.crysxd.pocketknife.settings.schema.SummaryScope
import de.crysxd.pocketknife.settings.schema.TabBuilder
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.VectorItem
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.formatNumber
import de.crysxd.pocketknife.settings.schema.schema

/**
 * The Filament schema (filaments spec table). Built per editing session because the bed temperature of the
 * printer's default plate is a Simple row and the other five plates' temperatures are Advanced (never twice).
 */
internal object FilamentSchema {
    const val NAME_ID = "name"
    const val TYPE_KEY = "filament_type"
    const val VENDOR_KEY = "filament_vendor"

    /** Plate ids are Orca's `curr_bed_type` values (what the printer's `defaultPlate` holds); [prefix] starts the two bed temperature keys. */
    class Plate(val id: String, val prefix: String, val label: String) {
        val firstKey: String get() = "${prefix}_temp_initial_layer"
        val otherKey: String get() = "${prefix}_temp"
    }

    /** Orca's six bed types in the order of its enum; [DEFAULT_PLATE] (Orca's default `btPC`) stands in for an unknown or missing plate. [Plate.label] = Orca's name on the filament page. */
    val plates: List<Plate> = listOf(
        Plate("Supertack Plate", "supertack_plate", "Cool Plate (SuperTack)"),
        Plate("Cool Plate", "cool_plate", "Cool Plate"),
        Plate("Textured Cool Plate", "textured_cool_plate", "Textured Cool Plate"),
        Plate("Engineering Plate", "eng_plate", "Engineering Plate"),
        Plate("High Temp Plate", "hot_plate", "Smooth PEI Plate / High Temp Plate"),
        Plate("Textured PEI Plate", "textured_plate", "Textured PEI Plate"),
    )
    const val DEFAULT_PLATE = "Cool Plate"

    /** Plate for a printer's `defaultPlate` ("SuperTack Plate" is the legacy spelling of the pack, see ValueSerializer). */
    fun plateOf(id: String?): Plate =
        plates.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: plates.first { it.id == DEFAULT_PLATE }

    /** Orca's fallback for a printer whose preset names no default plate (`Preset::get_default_bed_type`). */
    const val FALLBACK_DEFAULT_PLATE = "High Temp Plate"

    /** Plates by their legacy number in `default_bed_type` (Orca's `BedType` enum, 1 = first entry); not the order of [plates]. */
    private val platesByNumber = listOf("Cool Plate", "Engineering Plate", "High Temp Plate", "Textured PEI Plate", "Textured Cool Plate", "Supertack Plate")

    /** Plate id of a printer's `default_bed_type`: a plate name or a legacy number ("4" = Textured PEI Plate); null for empty or unknown values. */
    fun defaultPlateId(raw: String?): String? {
        val text = raw?.trim()?.trim('"').orEmpty()
        return text.toIntOrNull()?.let { platesByNumber.getOrNull(it - 1) }
            ?: plates.firstOrNull { it.id.equals(text, ignoreCase = true) }?.id
    }

    /** Pick options of the type row (15 types with a description); the id is Orca's `filament_type` value. */
    val typeOptions: List<Option> = T.TYPES.map { (id, label, description) -> Option(id = id, label = label, description = description) }

    private fun ints(default: Double) = VectorItem(index = 0, inner = Scalar(type = OrcaType.Ints, default = Value.Num(default)))

    private fun floats(default: Double) = VectorItem(index = 0, inner = Scalar(type = OrcaType.Floats, default = Value.Num(default)))

    private fun bools(default: Boolean) = VectorItem(index = 0, inner = Scalar(type = OrcaType.Bools, default = Value.Flag(default)))

    private fun autoInts() = Auto(sentinel = -1.0, inner = ints(-1.0))

    private fun stringsItem(default: String) = StringsItem(index = 0, inner = Scalar(type = OrcaType.Strings, default = Value.Text(default)))

    private fun p(label: String, insert: String) = Placeholder(label = label, insert = insert)

    private val temperatureChips = listOf(
        p(T.CHIP_NOZZLE_TEMP_FIRST, "[nozzle_temperature_initial_layer]"),
        p(T.CHIP_NOZZLE_TEMP, "[nozzle_temperature]"),
        p(T.CHIP_BED_TEMP_FIRST, "[bed_temperature_initial_layer_single]"),
        p(T.CHIP_PRESSURE_ADVANCE, "[pressure_advance]"),
    )

    /** Chips per G-code field (AC19). Names verified against OrcaSlicer 2.5 `PrintConfig.cpp` / `GCode.cpp`. */
    val startChips: List<Placeholder> = temperatureChips + listOf(
        p(T.CHIP_FILAMENT_TYPE, "{filament_type[filament_extruder_id]}"),
        p(T.CHIP_EXTRUDER, "[filament_extruder_id]"),
    )
    val roleChips: List<Placeholder> = listOf(
        p(T.CHIP_ROLE, "{extrusion_role}"),
        p(T.CHIP_LAST_ROLE, "{last_extrusion_role}"),
        p(T.CHIP_LAYER_NUM, "[layer_num]"),
        p(T.CHIP_LAYER_Z, "[layer_z]"),
    )
    val endChips: List<Placeholder> = listOf(
        p(T.CHIP_FILAMENT_TYPE, "{filament_type[filament_extruder_id]}"),
        p(T.CHIP_LAYER_NUM, "[layer_num]"),
        p(T.CHIP_MAX_LAYER_Z, "[max_layer_z]"),
    )

    private val overhangThresholds = listOf("0%", "10%", "25%", "50%", "75%", "95%").map { Option(id = it, label = it.replace("%", " %"), description = null) }

    private fun on(key: String) = Condition.Gt(key = key, n = 0.0)

    private val pressureAdvanceOn = on("enable_pressure_advance")

    /** A toggle whose default is on: a missing (or nil) key counts as on, so its dependent rows stay enabled. */
    private fun onByDefault(key: String) = Condition.Or(listOf(on(key), Condition.Not(Condition.Gt(key = key, n = -1.0))))

    private val slowDownOn = onByDefault("slow_down_for_layer_cooling")
    private val overhangFanOn = onByDefault("enable_overhang_bridge_fan")
    private val library = Condition.Fact(FactId.LibraryProfile)

    // ---- rules (AC13, warnings only) ----

    private val nozzleRule = Rule { r ->
        val n = r.number("nozzle_temperature") ?: return@Rule null
        val low = r.number("nozzle_temperature_range_low")?.takeIf { it > 0.0 }
        val high = r.number("nozzle_temperature_range_high")?.takeIf { it > 0.0 }
        if ((low != null && n < low) || (high != null && n > high)) {
            T.warnNozzleRange(temp = formatNumber(n), low = low?.let(::formatNumber), high = high?.let(::formatNumber))
        } else {
            null
        }
    }

    private fun bedRule(plate: Plate) = Rule { r ->
        val bed = r.number(plate.otherKey) ?: return@Rule null
        val softening = r.number("temperature_vitrification")?.takeIf { it > 0.0 } ?: return@Rule null
        if (bed > softening) T.warnBedSoftening(bed = formatNumber(bed), plate = plate.label, softening = formatNumber(softening)) else null
    }

    private val fanRule = Rule { r ->
        val min = r.number("fan_min_speed") ?: return@Rule null
        val max = r.number("fan_max_speed") ?: return@Rule null
        if (max < min) T.warnFanOrder(max = formatNumber(max), min = formatNumber(min)) else null
    }

    /** [activePlate] = the printer's default plate id (null / unknown = Orca's default plate). */
    fun build(activePlate: String?, currency: String = ""): Schema =
        buildRows(activePlate = activePlate, currency = currency).hiding(FilamentDependencies.hide)

    private fun buildRows(activePlate: String?, currency: String): Schema {
        val active = plateOf(activePlate)
        val curated = curated(active = active, currency = currency)
        return schema(Kind.Filament, Navigation.Pages, helpFor = ::helpOf) {
            tab(id = "filament", title = T.TAB_FILAMENT, icon = SectionIcon.Filament, summary = { s -> filamentSummary(s, active) }) {
                text(id = NAME_ID, key = null, label = T.NAME, readOnlyWhen = library, disabledHint = T.LIBRARY_HINT, modifiedExempt = true)
                orcaGroups(tab = "filament", active = active, curated = curated)
            }
            tab(id = "cooling", title = T.TAB_COOLING, icon = SectionIcon.Cooling, summary = ::coolingSummary) {
                orcaGroups(tab = "cooling", active = active, curated = curated)
            }
            tab(id = "gcode", title = T.TAB_GCODE, icon = SectionIcon.Gcode, advancedOnlyListed = true, summary = ::gcodeSummary) {
                orcaGroups(tab = "gcode", active = active, curated = curated)
            }
            tab(id = "notes", title = T.TAB_NOTES, icon = SectionIcon.Notes, plain = true, summary = ::notesSummary) {
                gcode(
                    id = "filament_notes",
                    key = "filament_notes",
                    label = T.NOTES,
                    codec = stringsItem(""),
                    view = View.Simple,
                )
            }
        }
    }

    private fun helpOf(key: String): Help? = FilamentGenerated.help[key]?.let { Help(text = it.text, defaultRaw = it.default) }

    /**
     * One group per Orca group of the page, rows in Orca's order: the curated row where the schema has one, a generated
     * Advanced row otherwise. The six plates' temperatures sit in the one "Bed temperature" group, active plate first.
     */
    private fun TabBuilder.orcaGroups(tab: String, active: Plate, curated: Map<String, FieldScope.() -> Unit>) {
        for ((groupId, list) in FilamentGenerated.rows.filter { it.tab == tab }.groupBy { it.groupId }) {
            group(id = groupId, title = list.first().groupTitle) {
                var bedDone = false
                for (row in list) {
                    if (plates.any { row.key == it.firstKey || row.key == it.otherKey }) {
                        if (!bedDone) {
                            bedDone = true
                            bedPair(active, view = View.Simple)
                            for (other in plates.filter { it.id != active.id }) bedPair(other, view = View.Advanced)
                        }
                        continue
                    }
                    val make = curated[row.key]
                    if (make != null) make() else generated(row)
                }
            }
        }
    }

    /** Keys the curated rows edit (tests: every one of them sits on an Orca page). */
    val curatedKeys: Set<String> by lazy { curated(active = plateOf(null), currency = "").keys }

    /** Generated Advanced row: kind and codec from Orca's option metadata, dependencies from [conditions]. */
    private fun FieldScope.generated(row: GeneratedRow) {
        val enabled = conditions[row.key]
        when (row.kind) {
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
                enabledWhen = enabled,
            )
            "Toggle" -> toggle(
                id = row.key,
                key = row.key,
                label = row.label,
                codec = if (row.vector) bools(row.default == "1") else Scalar(type = OrcaType.Bool, default = Value.Flag(row.default == "1")),
                view = View.Advanced,
                enabledWhen = enabled,
            )
            "Gcode" -> gcode(
                id = row.key,
                key = row.key,
                label = row.label,
                codec = if (row.vector) stringsItem("") else Scalar(type = OrcaType.String, default = Value.Text("")),
                view = View.Advanced,
                enabledWhen = enabled,
            )
            else -> error("filament option ${row.key} (${row.kind}) needs a curated row")
        }
    }

    private fun numberCodec(row: GeneratedRow): Codec {
        val type = when {
            row.vector && row.decimals == 0 -> OrcaType.Ints
            row.vector -> OrcaType.Floats
            row.decimals == 0 -> OrcaType.Int
            else -> OrcaType.Float
        }
        val default = Value.Num(row.default.toDoubleOrNull() ?: 0.0)
        val scalar = Scalar(type = type, default = if (row.auto) Value.Num(-1.0) else default)
        val inner = if (row.vector) VectorItem(index = 0, inner = scalar) else scalar
        return if (row.auto) Auto(sentinel = -1.0, inner = inner) else inner
    }

    /** Orca's `toggle_options` of the filament pages that depend on keys of the filament itself (printer dependent ones are not offered). */
    private val conditions: Map<String, Condition> = mapOf(
        "chamber_temperature" to Condition.Gt(key = "activate_chamber_temp_control", n = 0.0),
        "chamber_minimal_temperature" to Condition.Gt(key = "activate_chamber_temp_control", n = 0.0),
        "adaptive_pressure_advance" to pressureAdvanceOn,
        "adaptive_pressure_advance_overhangs" to Condition.And(listOf(pressureAdvanceOn, on("adaptive_pressure_advance"))),
        "adaptive_pressure_advance_bridges" to Condition.And(listOf(pressureAdvanceOn, on("adaptive_pressure_advance"))),
        "adaptive_pressure_advance_model" to Condition.And(listOf(pressureAdvanceOn, on("adaptive_pressure_advance"))),
        "initial_layer_fan_speed" to Condition.Not(on("close_fan_the_first_x_layers")),
        // the two "during print" / "on completion" toggles default to on
        "activate_air_filtration_during_print" to on("activate_air_filtration"),
        "activate_air_filtration_on_completion" to on("activate_air_filtration"),
        "during_print_exhaust_fan_speed" to Condition.And(listOf(on("activate_air_filtration"), onByDefault("activate_air_filtration_during_print"))),
        "complete_print_exhaust_fan_speed" to Condition.And(listOf(on("activate_air_filtration"), onByDefault("activate_air_filtration_on_completion"))),
        // Orca greys it until the volumetric speed fit coefficients are non zero (the key is a quoted Strings value)
        "filament_adaptive_volumetric_speed" to Condition.Not(Condition.Or(listOf(Condition.Eq("volumetric_speed_coefficients", "\"0 0 0 0 0 0\""), Condition.Eq("volumetric_speed_coefficients", "\"\"")))),
    )

    /** The hand written rows (custom label, codec, range, rule), by key. They keep their ids; position and group come from Orca's page. */
    private fun curated(active: Plate, currency: String): Map<String, FieldScope.() -> Unit> {
        val m = LinkedHashMap<String, FieldScope.() -> Unit>()
        m[TYPE_KEY] = {
            pick(
                id = "type",
                key = TYPE_KEY,
                label = T.TYPE,
                codec = StringsItem(index = 0, inner = EnumPick(values = typeOptions.map { it.id }.toSet(), default = Value.Choice("PLA"), lenient = true)),
                options = typeOptions,
                searchable = true,
                readOnlyWhen = library,
                disabledHint = T.LIBRARY_TYPE_HINT,
                modifiedExempt = true,
            )
        }
        m[VENDOR_KEY] = {
            text(
                id = "vendor",
                key = VENDOR_KEY,
                label = T.VENDOR,
                codec = stringsItem(T.VENDOR_UNKNOWN),
                readOnlyWhen = library,
                disabledHint = T.LIBRARY_HINT,
                modifiedExempt = true,
            )
        }
        m["filament_soluble"] = { toggle(id = "soluble", key = "filament_soluble", label = T.SOLUBLE, codec = bools(false), view = View.Advanced) }
        m["filament_is_support"] = { toggle(id = "support_material", key = "filament_is_support", label = T.SUPPORT_MATERIAL, codec = bools(false), view = View.Advanced) }
        m["filament_change_length"] = { number(id = "ramming", key = "filament_change_length", label = T.RAMMING, codec = floats(10.0), unit = "mm", min = 0.0, max = 200.0, decimals = 1, view = View.Advanced) }
        m["default_filament_colour"] = { colour(id = "colour", key = "default_filament_colour", label = T.COLOUR, codec = StringsItem(index = 0, inner = ColourHex()), fallback = ::typeColour) }
        m["filament_diameter"] = { number(id = "diameter", key = "filament_diameter", label = T.DIAMETER, codec = floats(1.75), unit = "mm", min = 1.0, max = 3.0, decimals = 2) }
        m["filament_density"] = { number(id = "density", key = "filament_density", label = T.DENSITY, codec = floats(1.24), unit = "g/cm³", min = 0.5, max = 3.0, decimals = 2) }
        m["filament_shrink"] = { number(id = "shrink_xy", key = "filament_shrink", label = T.SHRINK_XY, codec = shrink(), unit = "%", min = 50.0, max = 150.0, decimals = 1, view = View.Advanced) }
        m["filament_shrinkage_compensation_z"] = { number(id = "shrink_z", key = "filament_shrinkage_compensation_z", label = T.SHRINK_Z, codec = shrink(), unit = "%", min = 50.0, max = 150.0, decimals = 1, view = View.Advanced) }
        m["filament_cost"] = { number(id = "price", key = "filament_cost", label = T.PRICE, codec = floats(0.0), unit = "$currency/kg", min = 0.0, max = 10000.0, decimals = 2) }
        m["temperature_vitrification"] = { number(id = "softening", key = "temperature_vitrification", label = T.SOFTENING, codec = ints(100.0), unit = "°C", min = 0.0, max = 500.0, decimals = 0, view = View.Advanced) }
        m["idle_temperature"] = { number(id = "idle", key = "idle_temperature", label = T.IDLE, codec = ints(0.0), unit = "°C", min = 0.0, max = 500.0, decimals = 0, view = View.Advanced, help = Help(text = T.IDLE_HINT, defaultRaw = null)) }
        m["nozzle_temperature_range_low"] = { number(id = "range_low", key = "nozzle_temperature_range_low", label = T.RANGE_MIN, codec = ints(190.0), unit = "°C", min = 0.0, max = 500.0, decimals = 0, view = View.Advanced) }
        m["nozzle_temperature_range_high"] = { number(id = "range_high", key = "nozzle_temperature_range_high", label = T.RANGE_MAX, codec = ints(240.0), unit = "°C", min = 0.0, max = 500.0, decimals = 0, view = View.Advanced) }
        m["filament_flow_ratio"] = { number(id = "flow", key = "filament_flow_ratio", label = T.FLOW_RATIO, codec = floats(1.0), unit = "", min = 0.5, max = 1.5, decimals = 3) }
        m["enable_pressure_advance"] = { toggle(id = "pa_enable", key = "enable_pressure_advance", label = T.PRESSURE_ADVANCE_ENABLE, codec = bools(false), view = View.Advanced) }
        m["pressure_advance"] = { number(id = "pa", key = "pressure_advance", label = T.PRESSURE_ADVANCE, codec = floats(0.02), unit = "", min = 0.0, max = 2.0, decimals = 3, view = View.Advanced, enabledWhen = pressureAdvanceOn) }
        m["adaptive_pressure_advance"] = { toggle(id = "pa_adaptive", key = "adaptive_pressure_advance", label = T.ADAPTIVE_PRESSURE_ADVANCE, codec = bools(false), view = View.Advanced, enabledWhen = pressureAdvanceOn) }
        m["chamber_temperature"] = { number(id = "chamber_target", key = "chamber_temperature", label = T.CHAMBER_TARGET, codec = ints(0.0), unit = "°C", min = 0.0, max = 100.0, decimals = 0, view = View.Advanced, enabledWhen = conditions["chamber_temperature"]) }
        m["chamber_minimal_temperature"] = { number(id = "chamber_min", key = "chamber_minimal_temperature", label = T.CHAMBER_MIN, codec = ints(0.0), unit = "°C", min = 0.0, max = 100.0, decimals = 0, view = View.Advanced, enabledWhen = conditions["chamber_minimal_temperature"]) }
        m["nozzle_temperature_initial_layer"] = { number(id = "nozzle_first", key = "nozzle_temperature_initial_layer", label = T.NOZZLE_FIRST, codec = ints(200.0), unit = "°C", min = 0.0, max = 500.0, decimals = 0) }
        m["nozzle_temperature"] = { number(id = "nozzle_other", key = "nozzle_temperature", label = T.NOZZLE_OTHER, codec = ints(200.0), unit = "°C", min = 0.0, max = 500.0, decimals = 0, rules = listOf(nozzleRule)) }
        m["filament_max_volumetric_speed"] = { number(id = "max_speed", key = "filament_max_volumetric_speed", label = T.MAX_VOLUMETRIC_SPEED, codec = floats(15.0), unit = "mm³/s", min = 0.1, max = 100.0, decimals = 1) }
        m["fan_min_speed"] = { number(id = "fan_min", key = "fan_min_speed", label = T.FAN_MIN, codec = floats(20.0), unit = "%", min = 0.0, max = 100.0, decimals = 0) }
        m["fan_cooling_layer_time"] = { number(id = "fan_min_time", key = "fan_cooling_layer_time", label = T.FAN_MIN_TIME, codec = floats(60.0), unit = "s", min = 0.0, decimals = 0) }
        m["fan_max_speed"] = { number(id = "fan_max", key = "fan_max_speed", label = T.FAN_MAX, codec = floats(100.0), unit = "%", min = 0.0, max = 100.0, decimals = 0, rules = listOf(fanRule)) }
        m["slow_down_layer_time"] = { number(id = "fan_max_time", key = "slow_down_layer_time", label = T.FAN_MAX_TIME, codec = floats(8.0), unit = "s", min = 0.0, decimals = 0) }
        m["close_fan_the_first_x_layers"] = { number(id = "fan_off_layers", key = "close_fan_the_first_x_layers", label = T.FAN_OFF_LAYERS, codec = ints(1.0), unit = "layers", min = 0.0, decimals = 0, view = View.Advanced) }
        m["full_fan_speed_layer"] = { number(id = "fan_full_layer", key = "full_fan_speed_layer", label = T.FAN_FULL_LAYER, codec = ints(0.0), unit = "layer", min = 0.0, decimals = 0, view = View.Advanced) }
        m["reduce_fan_stop_start_freq"] = { toggle(id = "fan_always_on", key = "reduce_fan_stop_start_freq", label = T.FAN_ALWAYS_ON, codec = bools(true), view = View.Advanced) }
        m["slow_down_for_layer_cooling"] = { toggle(id = "slow_down", key = "slow_down_for_layer_cooling", label = T.SLOW_DOWN, codec = bools(true), view = View.Advanced) }
        m["dont_slow_down_outer_wall"] = { toggle(id = "keep_outer", key = "dont_slow_down_outer_wall", label = T.KEEP_OUTER_WALLS, codec = bools(true), view = View.Advanced, enabledWhen = slowDownOn) }
        m["slow_down_min_speed"] = { number(id = "slow_min_speed", key = "slow_down_min_speed", label = T.SLOW_DOWN_MIN_SPEED, codec = floats(10.0), unit = "mm/s", min = 0.0, decimals = 0, view = View.Advanced, enabledWhen = slowDownOn) }
        m["enable_overhang_bridge_fan"] = { toggle(id = "overhang_fan", key = "enable_overhang_bridge_fan", label = T.OVERHANG_FAN, codec = bools(true), view = View.Advanced) }
        m["overhang_fan_threshold"] = {
            pick(
                id = "overhang_threshold",
                key = "overhang_fan_threshold",
                label = T.OVERHANG_THRESHOLD,
                codec = VectorItem(index = 0, inner = EnumPick(values = overhangThresholds.map { it.id }.toSet(), default = Value.Choice("95%"))),
                options = overhangThresholds,
                view = View.Advanced,
                enabledWhen = overhangFanOn,
            )
        }
        m["overhang_fan_speed"] = { number(id = "overhang_speed", key = "overhang_fan_speed", label = T.OVERHANG_SPEED, codec = ints(100.0), unit = "%", min = 0.0, max = 100.0, decimals = 0, view = View.Advanced, enabledWhen = overhangFanOn) }
        m["internal_bridge_fan_speed"] = { number(id = "bridge_fan", key = "internal_bridge_fan_speed", label = T.INTERNAL_BRIDGE_FAN, codec = autoInts(), unit = "%", min = 0.0, max = 100.0, decimals = 0, view = View.Advanced, enabledWhen = overhangFanOn) }
        m["support_material_interface_fan_speed"] = { number(id = "interface_fan", key = "support_material_interface_fan_speed", label = T.SUPPORT_INTERFACE_FAN, codec = autoInts(), unit = "%", min = 0.0, max = 100.0, decimals = 0, view = View.Advanced) }
        m["ironing_fan_speed"] = { number(id = "ironing_fan", key = "ironing_fan_speed", label = T.IRONING_FAN, codec = autoInts(), unit = "%", min = 0.0, max = 100.0, decimals = 0, view = View.Advanced) }
        m["filament_start_gcode"] = { code(id = "gcode_start", key = "filament_start_gcode", label = T.GCODE_START, chips = startChips, info = InfoGroups.FILAMENT_START_END) }
        m["filament_change_extrusion_role_gcode"] = { code(id = "gcode_role", key = "filament_change_extrusion_role_gcode", label = T.GCODE_ROLE, chips = roleChips, info = InfoGroups.FILAMENT_ROLE) }
        m["filament_end_gcode"] = { code(id = "gcode_end", key = "filament_end_gcode", label = T.GCODE_END, chips = endChips, info = InfoGroups.FILAMENT_START_END) }
        return m
    }

    private fun shrink() = VectorItem(index = 0, inner = Percent(default = Value.Measure(v = 100.0, percent = true)))

    private fun FieldScope.code(id: String, key: String, label: String, chips: List<Placeholder>, info: String) =
        gcode(
            id = id,
            key = key,
            label = label,
            codec = stringsItem(""),
            placeholders = chips,
            infoGroupsId = info,
            view = View.Advanced,
        )

    /** First / other layer bed temperature of [plate]; ids are stable (`<prefix>_first` / `_other`), only [view] differs (Simple = active plate). */
    private fun FieldScope.bedPair(plate: Plate, view: View) {
        val prefix = plate.prefix
        number(
            id = "${prefix}_first",
            key = plate.firstKey,
            label = T.bedLabel(plate.label, first = true),
            codec = ints(60.0),
            unit = "°C",
            min = 0.0,
            max = 500.0,
            decimals = 0,
            view = view,
        )
        number(
            id = "${prefix}_other",
            key = plate.otherKey,
            label = T.bedLabel(plate.label, first = false),
            codec = ints(60.0),
            unit = "°C",
            min = 0.0,
            max = 500.0,
            decimals = 0,
            view = view,
            rules = listOf(bedRule(plate)),
        )
    }

    // ---- section summaries (Pages menu) ----

    /** First element of a `Strings` option, unescaped. */
    private fun str(r: DraftReader, key: String): String? = r.raw(key)?.let { ValueSerializer.unescapeStrings(it).firstOrNull() }

    private fun filamentSummary(s: SummaryScope, active: Plate): String {
        val r = s.reader
        val f = s.fmt
        return T.summaryFilament(
            type = str(r, TYPE_KEY).orEmpty(),
            nozzle = r.number("nozzle_temperature")?.let { f.number(it, 0) }.orEmpty(),
            bed = r.number(active.otherKey)?.let { f.number(it, 0) }.orEmpty(),
        )
    }

    private fun coolingSummary(s: SummaryScope): String =
        T.summaryCooling(
            min = s.fmt.number(s.reader.number("fan_min_speed") ?: 0.0, 0),
            max = s.fmt.number(s.reader.number("fan_max_speed") ?: 0.0, 0),
        )

    private fun lines(s: SummaryScope, key: String): Int = str(s.reader, key).orEmpty().let { if (it.isBlank()) 0 else GcodeText.lineCount(it) }

    private fun gcodeSummary(s: SummaryScope): String = T.summaryGcode(start = lines(s, "filament_start_gcode"), end = lines(s, "filament_end_gcode"))

    private fun notesSummary(s: SummaryScope): String = Strings.editLines(lines(s, "filament_notes"))

    /** Schema for the plate, compiled (integrity checked). */
    fun compiled(activePlate: String?, currency: String = ""): CompiledSchema = CompiledSchema(build(activePlate, currency))

    /** What tests and the integrity check use. */
    val default: CompiledSchema by lazy { compiled(null) }
}

/** The per-type colour the list dot and slice chip show while no colour is stored; same source as the chip. */
private fun typeColour(reader: DraftReader): String {
    val type = reader.draft["filament_type"]?.let { ValueSerializer.unescapeStrings(it).firstOrNull() }.orEmpty()
    return FilamentColors.hex(FilamentColors.of(mapOf("filament_type" to type)))
}
