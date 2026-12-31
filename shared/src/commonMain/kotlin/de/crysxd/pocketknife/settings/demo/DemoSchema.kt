package de.crysxd.pocketknife.settings.demo

import de.crysxd.pocketknife.settings.schema.AreaList
import de.crysxd.pocketknife.settings.schema.Auto
import de.crysxd.pocketknife.settings.schema.ColourHex
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.EnumPick
import de.crysxd.pocketknife.settings.schema.FloatOrPercent
import de.crysxd.pocketknife.settings.schema.Help
import de.crysxd.pocketknife.settings.schema.InfoGroups
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.Option
import de.crysxd.pocketknife.settings.schema.Percent
import de.crysxd.pocketknife.settings.schema.Placeholder
import de.crysxd.pocketknife.settings.schema.RectPart
import de.crysxd.pocketknife.settings.schema.RectSide
import de.crysxd.pocketknife.settings.schema.Rule
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Schema
import de.crysxd.pocketknife.settings.schema.SectionIcon
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.StringsItem
import de.crysxd.pocketknife.settings.schema.VectorItem
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.schema

/**
 * Debug / test schema that uses every field kind, codec and condition (drives the debug automation).
 * Keys are real Orca options; labels are literals because this schema never ships in a release screen.
 */
internal object DemoSchema {
    private fun float(default: Double) = Scalar(type = OrcaType.Float, default = Value.Num(default))

    private fun choices(vararg ids: String) = ids.map { Option(id = it, label = it.replaceFirstChar(Char::uppercase).replace('_', ' '), description = null) }

    val schema: Schema = schema(Kind.Printer) {
        tab(id = "general", title = "General", icon = SectionIcon.Info) {
            text(id = "name", key = null, label = "Name")
            readOnly(
                id = "nozzle_info",
                key = "nozzle_diameter",
                label = "Library nozzle",
                format = { r -> "${r.number("nozzle_diameter") ?: 0.4} mm" },
            )
        }
        tab(id = "bed", title = "Bed", icon = SectionIcon.Bed) {
            rule(Rule { r -> if ((r.number("printable_height") ?: 0.0) > 400.0) "Very tall prints may wobble" else null })
            group(id = "size", title = "Size") {
                number(id = "bed_w", key = "printable_area", label = "Bed width", codec = RectPart(RectSide.Width), unit = "mm", min = 50.0, max = 1000.0, decimals = 1)
                number(id = "bed_d", key = "printable_area", label = "Bed depth", codec = RectPart(RectSide.Depth), unit = "mm", min = 50.0, max = 1000.0, decimals = 1)
                number(id = "bed_x", key = "printable_area", label = "Origin X", codec = RectPart(RectSide.X), unit = "mm", view = View.Advanced)
                number(id = "bed_y", key = "printable_area", label = "Origin Y", codec = RectPart(RectSide.Y), unit = "mm", view = View.Advanced)
                number(id = "height", key = "printable_height", label = "Max height", codec = float(250.0), unit = "mm", min = 10.0, max = 2000.0, decimals = 0, help = Help(text = "Tallest object the printer can build, measured from the bed.", defaultRaw = "250"))
            }
            group(id = "areas", title = "Excluded") {
                areas(id = "exclude", key = "bed_exclude_area", label = "Excluded areas", codec = AreaList())
            }
        }
        tab(id = "motion", title = "Motion", icon = SectionIcon.Motion) {
            pick(
                id = "flavor",
                key = "gcode_flavor",
                label = "G-code flavor",
                codec = EnumPick(values = setOf("marlin", "marlin2", "klipper", "reprapfirmware"), default = Value.Choice("marlin2")),
                options = choices("marlin", "marlin2", "klipper", "reprapfirmware"),
                help = Help(text = "Firmware dialect of the printer. It changes how temperatures, speeds and retraction are written.", defaultRaw = "marlin2"),
            )
            number(id = "speed_x", key = "machine_max_speed_x", label = "Max speed X", codec = VectorItem(index = 0, inner = float(500.0)), unit = "mm/s", min = 1.0, max = 2000.0, decimals = 0, help = Help(text = "Highest speed the X axis may reach. Higher values need a stiff, well tuned printer.", defaultRaw = "500"))
            number(
                id = "speed_x_silent",
                key = "machine_max_speed_x",
                label = "Max speed X (silent)",
                codec = VectorItem(index = 1, inner = float(200.0)),
                unit = "mm/s",
                min = 1.0,
                max = 2000.0,
                decimals = 0,
                view = View.Advanced,
                enabledWhen = Condition.Eq(key = "gcode_flavor", raw = "marlin2"),
                disabledHint = "Silent mode needs Marlin 2",
            )
            toggle(
                id = "fw_retraction",
                key = "use_firmware_retraction",
                label = "Firmware retraction",
                codec = Scalar(type = OrcaType.Bool, default = Value.Flag(false)),
                readOnlyWhen = Condition.Eq(key = "gcode_flavor", raw = "klipper"),
                help = Help(text = "Let the firmware retract the filament (G10 and G11) instead of the slicer writing extruder moves.", defaultRaw = "0"),
            )
        }
        tab(id = "extruder", title = "Extruder", icon = SectionIcon.Extruder) {
            number(
                id = "nozzle",
                key = "nozzle_diameter",
                label = "Nozzle diameter",
                codec = VectorItem(index = 0, inner = float(0.4)),
                unit = "mm",
                min = 0.1,
                max = 2.0,
                decimals = 2,
                rules = listOf(Rule { r -> if ((r.number("nozzle_diameter") ?: 0.0) > 1.0) "Large nozzles lose fine detail" else null }),
                help = Help(text = "Diameter of the nozzle opening.", defaultRaw = "0.4"),
            )
            number(
                id = "line_width",
                key = "line_width",
                label = "Line width",
                codec = FloatOrPercent(ratioOver = "nozzle_diameter", default = Value.Measure(v = 0.45, percent = false)),
                unit = "mm",
                min = 0.1,
                max = 2.0,
                decimals = 3,
                help = Help(text = "Width of the extruded line. Millimetres, or a percentage of the nozzle diameter.", defaultRaw = "0.45"),
            )
            number(
                id = "layer_height",
                key = "layer_height",
                label = "Layer height",
                codec = float(0.2),
                unit = "mm",
                min = 0.05,
                max = 0.6,
                help = Help(text = "Thickness of each printed layer. Thinner layers look smoother and print slower.", defaultRaw = "0.2"),
            )
            number(
                id = "infill",
                key = "sparse_infill_density",
                label = "Infill density",
                codec = Percent(default = Value.Measure(v = 15.0, percent = true)),
                unit = "%",
                min = 0.0,
                max = 100.0,
                decimals = 0,
                help = Help(text = "Share of the inside of a model that is filled with material. Zero prints hollow parts.", defaultRaw = "15%"),
            )
            pick(
                id = "infill_pattern",
                key = "sparse_infill_pattern",
                label = "Infill pattern",
                codec = EnumPick(values = setOf("grid", "gyroid", "honeycomb"), default = Value.Choice("grid")),
                options = choices("grid", "gyroid", "honeycomb"),
                enabledWhen = Condition.Gt(key = "sparse_infill_density", n = 0.0),
                disabledHint = "Needs infill above 0%",
                help = Help(text = "Pattern drawn inside the model. Gyroid is strong in every direction and prints quietly.", defaultRaw = "grid"),
            )
            pick(
                id = "brim_type",
                key = "brim_type",
                label = "Brim",
                codec = EnumPick(values = setOf("no_brim", "outer_only", "inner_only", "outer_and_inner"), default = Value.Choice("no_brim")),
                options = choices("no_brim", "outer_only", "inner_only", "outer_and_inner"),
                searchable = true,
                help = Help(text = "Flat rim around the first layer that keeps corners from lifting off the bed.", defaultRaw = "no_brim"),
            )
            number(
                id = "brim_width",
                key = "brim_width",
                label = "Brim width",
                codec = float(5.0),
                unit = "mm",
                min = 0.0,
                max = 50.0,
                visibleWhen = Condition.Not(Condition.Eq(key = "brim_type", raw = "no_brim")),
                help = Help(text = "How far the brim reaches out from the model.", defaultRaw = "5"),
            )
            toggle(id = "prime_tower", key = "enable_prime_tower", label = "Prime tower", codec = Scalar(type = OrcaType.Bool, default = Value.Flag(false)), view = View.Advanced, help = Help(text = "Print a tower that wipes the nozzle after a tool or colour change.", defaultRaw = "0"))
            number(
                id = "ironing_fan",
                key = "ironing_fan_speed",
                label = "Ironing fan",
                codec = Auto(sentinel = -1.0, inner = VectorItem(index = 0, inner = Scalar(type = OrcaType.Int, default = Value.Num(-1.0)))),
                unit = "%",
                min = 0.0,
                max = 100.0,
                decimals = 0,
                view = View.Advanced,
            )
            colour(id = "colour", key = "filament_colour", label = "Colour", codec = StringsItem(index = 0, inner = ColourHex()))
        }
        tab(id = "gcode", title = "G-code", icon = SectionIcon.Gcode, advancedOnlyListed = true) {
            gcode(
                id = "start_gcode",
                key = "machine_start_gcode",
                label = "Start G-code",
                codec = Scalar(type = OrcaType.String, default = Value.Text("")),
                placeholders = listOf(
                    Placeholder(label = "Bed temp", insert = "[bed_temperature_initial_layer_single]"),
                    Placeholder(label = "Nozzle temp", insert = "[nozzle_temperature_initial_layer]"),
                    Placeholder(label = "Layer", insert = "[layer_num]"),
                ),
                infoGroupsId = InfoGroups.ORCA,
                help = Help(text = "G-code that runs before the print starts: homing, heating, purge line.", defaultRaw = null),
            )
            gcode(
                id = "end_gcode",
                key = "machine_end_gcode",
                label = "End G-code",
                codec = Scalar(type = OrcaType.String, default = Value.Text("")),
                placeholders = listOf(Placeholder(label = "Max Z", insert = "[max_layer_z]")),
                infoGroupsId = InfoGroups.ORCA,
            )
        }
    }

    val compiled: CompiledSchema by lazy { CompiledSchema(schema) }

    /** The same tabs with section menu + group jump menu (Pages): phone menu page, tablet two-pane. */
    val compiledPages: CompiledSchema by lazy {
        CompiledSchema(Schema(kind = schema.kind, navigation = Navigation.Pages, jumpMenu = true, tabs = schema.tabs))
    }

    // ---- large schema (performance work, debug command `settingsDemoLarge`) ----

    private val words = listOf(
        "wall", "speed", "layer", "infill", "support", "nozzle", "bridge", "cooling", "retraction", "seam", "outer", "inner",
        "top", "bottom", "first", "line", "width", "height", "gap", "angle", "overhang", "perimeter", "fan", "flow",
        "ratio", "acceleration", "jerk", "travel", "skirt", "brim", "raft", "pressure", "solid", "sparse", "ironing", "fuzzy",
    )
    private val sectionTitles = listOf(
        "Quality", "Strength", "Speed", "Support", "Cooling", "Retraction", "Walls", "Surfaces", "Bridges", "Adhesion", "Ironing", "Special", "Others",
    )
    private val sectionIcons = listOf(
        SectionIcon.Quality, SectionIcon.Strength, SectionIcon.Speed, SectionIcon.Support, SectionIcon.Temperature, SectionIcon.Extruder,
        SectionIcon.Strength, SectionIcon.Quality, SectionIcon.Bed, SectionIcon.Bed, SectionIcon.Motion, SectionIcon.Info, SectionIcon.Notes,
    )

    private fun sentence(seed: Int): String = buildString {
        var i = seed
        while (length < 190) {
            append(words[i % words.size]).append(' ')
            i = (i * 7 + 3) % 10007
        }
    }.trim().replaceFirstChar(Char::uppercase) + "."

    private fun keysOf(type: OrcaType) = OrcaKeys.types.filterValues { it == type }.keys.sorted()

    /** 13 sections x 6 groups x 5 rows = 390 rows (234 numbers, 78 toggles, 78 picks), Pages navigation, help on every row. */
    fun large(navigation: Navigation = Navigation.Pages): Schema {
        val floats = ArrayDeque(keysOf(OrcaType.Float))
        val ints = ArrayDeque(keysOf(OrcaType.Int))
        val bools = ArrayDeque(keysOf(OrcaType.Bool))
        val enums = ArrayDeque(keysOf(OrcaType.Enum))
        fun nextNumberKey(): Pair<String, OrcaType> =
            if (floats.isNotEmpty()) floats.removeFirst() to OrcaType.Float else ints.removeFirst() to OrcaType.Int
        return schema(Kind.Print, navigation = navigation) {
            for (t in sectionTitles.indices) {
                tab(id = "t$t", title = sectionTitles[t], icon = sectionIcons[t]) {
                    for (g in 0 until 6) {
                        group(id = "t$t.g$g", title = "${words[(t + g * 5) % words.size].replaceFirstChar(Char::uppercase)} ${words[(g * 3 + t) % words.size]}") {
                            for (i in 0 until 5) {
                                val n = t * 30 + g * 5 + i
                                val label = "${words[n % words.size].replaceFirstChar(Char::uppercase)} ${words[(n / 3 + 5) % words.size]} ${n + 1}"
                                val view = if (i == 2 || i == 4) View.Advanced else View.Simple
                                val help = Help(text = sentence(n), defaultRaw = "1")
                                val kind = if (i == 3 && bools.isNotEmpty()) 1 else if (i == 4 && enums.isNotEmpty()) 2 else 0
                                when (kind) {
                                    1 -> toggle(
                                        id = "f$n",
                                        key = bools.removeFirst(),
                                        label = label,
                                        codec = Scalar(type = OrcaType.Bool, default = Value.Flag(false)),
                                        view = view,
                                        help = help,
                                    )
                                    2 -> pick(
                                        id = "f$n",
                                        key = enums.removeFirst(),
                                        label = label,
                                        codec = EnumPick(values = setOf("alpha", "beta", "gamma"), default = Value.Choice("alpha")),
                                        options = choices("alpha", "beta", "gamma"),
                                        view = view,
                                        help = help,
                                    )
                                    else -> {
                                        val (key, type) = nextNumberKey()
                                        number(
                                            id = "f$n",
                                            key = key,
                                            label = label,
                                            codec = Scalar(type = type, default = Value.Num(1.0)),
                                            unit = if (n % 4 == 0) "mm/s" else "mm",
                                            min = 0.0,
                                            max = 1000.0,
                                            decimals = 1,
                                            view = view,
                                            help = help,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Library base for [large]: every key the schema reads. */
    fun largeBase(schema: Schema = large()): Map<String, String> {
        val compiled = CompiledSchema(schema)
        return compiled.fields.mapNotNull { field ->
            val key = field.key ?: return@mapNotNull null
            key to when (field) {
                is de.crysxd.pocketknife.settings.schema.Field.Toggle -> "0"
                is de.crysxd.pocketknife.settings.schema.Field.Pick -> "alpha"
                else -> "1"
            }
        }.toMap()
    }
}
