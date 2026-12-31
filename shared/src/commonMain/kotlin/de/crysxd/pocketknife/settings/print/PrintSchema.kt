package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings.PrintEditor as T
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.DraftReader
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.FactId
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.Schema
import de.crysxd.pocketknife.settings.schema.SectionIcon
import de.crysxd.pocketknife.settings.schema.SummaryScope
import de.crysxd.pocketknife.settings.schema.schema
import de.crysxd.pocketknife.settings.schema.View
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.SchemaBuilder
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Percent
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.EnumPick
import de.crysxd.pocketknife.settings.schema.Option
import de.crysxd.pocketknife.settings.schema.Rule

/**
 * The Print schema: the five Orca process pages from [PrintGenerated] (options.json +
 * layout.json + print.toml), dependency rules and warnings from [PrintCuration], one name row, section summaries.
 * Nothing in it depends on the project, so it is compiled once ([compiled]); the nozzle diameter for the mm / % base comes
 * from the session's `ProfileFacts`.
 */
internal object PrintSchema {
    const val NAME_ID = "name"

    private val library = Condition.Fact(FactId.LibraryProfile)

    fun build(): Schema = schema(Kind.Print, Navigation.Pages, jumpMenu = true, helpFor = { PrintGenerated.help[it] }) {
        tab(id = "quality", title = title("quality"), icon = SectionIcon.Quality, summary = ::qualitySummary) {
            text(id = NAME_ID, key = null, label = T.NAME, readOnlyWhen = library, disabledHint = T.LIBRARY_HINT, modifiedExempt = true)
            rule(PrintCuration.layerHeightRule)
            PrintGenerated.quality(this)
        }
        tab(id = "strength", title = title("strength"), icon = SectionIcon.Strength, summary = ::strengthSummary) {
            rule(PrintCuration.topShellRule)
            PrintGenerated.strength(this)
        }
        tab(id = "speed", title = title("speed"), icon = SectionIcon.Speed, summary = ::speedSummary) {
            rule(PrintCuration.travelSpeedRule)
            PrintGenerated.speed(this)
        }
        tab(id = "support", title = title("support"), icon = SectionIcon.Support, summary = ::supportSummary) {
            PrintGenerated.support(this)
        }
        tab(id = "others", title = title("others"), icon = SectionIcon.Others, summary = ::othersSummary) {
            PrintGenerated.others(this)
        }
        multiColorTab()
    }

    /** Page id of the multi-color keys; "All prime tower settings" of the Filaments tab opens it (multi-color spec AC46). */
    const val MULTI_COLOR_ID = "multicolor"

    /** Cone walls need a non-Bambu printer with wipe tower Type 2 (Orca resets Cone to Rectangle otherwise). */
    private val coneRule = Rule { r ->
        val extra = r.facts.extra
        val unsupported = extra["printer_model"].orEmpty().startsWith("Bambu Lab") || extra["wipe_tower_type"] == "type1"
        T.TOWER_CONE_UNSUPPORTED.takeIf { r.raw("wipe_tower_wall_type") == "cone" && unsupported }
    }

    private fun flt(d: Double) = Scalar(type = OrcaType.Float, default = Value.Num(d))
    private fun pct(d: Double) = Percent(default = Value.Measure(v = d, percent = true))
    private fun bln(d: Boolean) = Scalar(type = OrcaType.Bool, default = Value.Flag(d))

    /**
     * The keys of Orca's Multimaterial page that matter on a phone (prime tower and flushing), hand written: the rest of that page
     * (per feature filaments, ooze prevention, interlocking) stays out of the schema, its values pass through (multi-color spec AC46).
     */
    private fun SchemaBuilder.multiColorTab() {
        tab(id = MULTI_COLOR_ID, title = T.MULTI_COLOR, icon = SectionIcon.Filament, summary = ::multiColorSummary) {
            group(id = "$MULTI_COLOR_ID.tower", title = T.MULTI_COLOR_TOWER) {
                toggle(id = "enable_prime_tower", key = "enable_prime_tower", label = "Enable prime tower", codec = bln(false))
                // Orca: wall type Rib sizes a square tower from the flush volume and ignores the width (ConfigManipulation: width off with Rib).
                pick(
                    id = "wipe_tower_wall_type",
                    key = "wipe_tower_wall_type",
                    label = T.TOWER_WALL_TYPE,
                    codec = EnumPick(values = setOf("rib", "rectangle", "cone"), default = Value.Choice("rib")),
                    options = listOf(
                        Option(id = "rib", label = "Rib", description = null),
                        Option(id = "rectangle", label = "Rectangle", description = null),
                        Option(id = "cone", label = "Cone", description = null),
                    ),
                    rules = listOf(coneRule),
                )
                number(
                    id = "prime_tower_width",
                    key = "prime_tower_width",
                    label = "Width",
                    codec = flt(60.0),
                    unit = "mm",
                    min = 2.0,
                    decimals = 0,
                    visibleWhen = Condition.OneOf(key = "wipe_tower_wall_type", raws = setOf("rectangle", "cone")),
                )
                number(id = "prime_volume", key = "prime_volume", label = "Prime volume", codec = flt(45.0), unit = "mm\u00B3", min = 1.0, decimals = 0)
                number(id = "prime_tower_brim_width", key = "prime_tower_brim_width", label = "Brim width", codec = flt(3.0), unit = "mm", min = -1.0, decimals = 1, view = View.Advanced)
                number(id = "prime_tower_infill_gap", key = "prime_tower_infill_gap", label = "Infill gap", codec = pct(150.0), unit = "%", min = 100.0, decimals = 0, view = View.Advanced)
                number(id = "wipe_tower_rotation_angle", key = "wipe_tower_rotation_angle", label = "Rotation angle", codec = flt(0.0), unit = "\u00B0", decimals = 0, view = View.Advanced)
                number(id = "wipe_tower_extra_spacing", key = "wipe_tower_extra_spacing", label = "Purge line spacing", codec = pct(100.0), unit = "%", min = 100.0, max = 300.0, decimals = 0, view = View.Advanced)
                number(id = "wipe_tower_extra_flow", key = "wipe_tower_extra_flow", label = "Extra flow for purging", codec = pct(100.0), unit = "%", min = 100.0, max = 300.0, decimals = 0, view = View.Advanced)
                number(id = "wipe_tower_max_purge_speed", key = "wipe_tower_max_purge_speed", label = "Maximum print speed", codec = flt(90.0), unit = "mm/s", min = 10.0, decimals = 0, view = View.Advanced)
            }
            group(id = "$MULTI_COLOR_ID.flush", title = T.MULTI_COLOR_FLUSH) {
                toggle(id = "flush_into_infill", key = "flush_into_infill", label = "Flush into objects' infill", codec = bln(false))
                toggle(id = "flush_into_support", key = "flush_into_support", label = "Flush into objects' support", codec = bln(true))
            }
        }
    }

    private fun title(id: String): String = PrintGenerated.sectionTitles.getValue(id)

    /** Schema compiled once (integrity checked on first use). */
    val compiled: CompiledSchema by lazy { CompiledSchema(build()) }

    // ---- section summaries (Pages menu); a summary runs after construction, so it may read [compiled] ----

    private fun optionLabel(key: String, id: String?): String {
        val pick = compiled.fieldsByKey[key]?.firstOrNull() as? Field.Pick
        return pick?.options?.firstOrNull { it.id == id }?.label ?: id.orEmpty()
    }

    /** Line width in mm: the stored value (a percent is taken of the nozzle); 0 means "use the nozzle". */
    private fun lineWidth(r: DraftReader): Double? {
        val raw = r.raw("line_width") ?: return null
        val value = raw.removeSuffix("%").trim().toDoubleOrNull() ?: return null
        val nozzle = r.ratioBase("line_width")
        val mm = if (raw.endsWith('%')) nozzle?.let { it * value / 100.0 } else value
        return if (mm == null || mm == 0.0) nozzle else mm
    }

    private fun qualitySummary(s: SummaryScope): String =
        T.summaryQuality(
            layer = s.fmt.number(s.reader.number("layer_height") ?: 0.0, 2),
            line = lineWidth(s.reader)?.let { s.fmt.number(it, 2) }.orEmpty(),
        )

    private fun strengthSummary(s: SummaryScope): String {
        val r = s.reader
        return T.summaryStrength(
            walls = (r.number("wall_loops") ?: 0.0).toInt(),
            infill = s.fmt.number(r.number("sparse_infill_density") ?: 0.0, 0),
            pattern = optionLabel("sparse_infill_pattern", r.text("sparse_infill_pattern")),
        )
    }

    private fun speedSummary(s: SummaryScope): String =
        T.summarySpeed(
            wall = s.fmt.number(s.reader.number("outer_wall_speed") ?: 0.0, 0),
            travel = s.fmt.number(s.reader.number("travel_speed") ?: 0.0, 0),
        )

    private fun supportSummary(s: SummaryScope): String {
        val r = s.reader
        return when {
            r.bool("enable_support") == true -> optionLabel("support_type", r.text("support_type"))
            (r.number("raft_layers") ?: 0.0) > 0.0 -> T.summaryRaft((r.number("raft_layers") ?: 0.0).toInt())
            else -> T.SUMMARY_SUPPORT_OFF
        }
    }

    private fun multiColorSummary(s: SummaryScope): String {
        val r = s.reader
        return if (r.bool("enable_prime_tower") == true) T.summaryTowerOn(width = s.fmt.number(r.number("prime_tower_width") ?: 0.0, 0)) else T.SUMMARY_TOWER_OFF
    }

    private fun othersSummary(s: SummaryScope): String {
        val r = s.reader
        val brim = when (r.text("brim_type")) {
            "no_brim" -> T.SUMMARY_NO_BRIM
            "auto_brim" -> T.SUMMARY_AUTO_BRIM
            else -> T.summaryBrim(r.number("brim_width")?.takeIf { it > 0.0 }?.let { s.fmt.number(it, 1) }.orEmpty())
        }
        return T.summaryOthers(skirtLoops = (r.number("skirt_loops") ?: 0.0).toInt(), brim = brim)
    }
}
