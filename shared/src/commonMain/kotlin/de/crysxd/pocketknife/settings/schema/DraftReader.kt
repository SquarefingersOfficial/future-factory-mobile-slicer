package de.crysxd.pocketknife.settings.schema

private const val MAX_RATIO_DEPTH = 4

/**
 * Typed reads of the raw draft by key, driven by [OrcaKeys] (independent of any field codec), so conditions and
 * rules never parse strings. Plural types (floats, bools, ...) read item 0 (the first extruder / "normal").
 */
internal class DraftReader(val draft: Map<String, String>, val facts: ProfileFacts) {
    fun raw(key: String): String? = draft[key]

    /** Number of [key]; "%" is ignored; missing, "nil" or unparsable: null. */
    fun number(key: String): Double? = parseMeasure(firstItem(key) ?: return null)

    fun bool(key: String): Boolean? = when (firstItem(key)) {
        "1" -> true
        "0" -> false
        else -> null
    }

    /** String / enum value (item 0 for plural types). Strings are not split: they may contain commas. */
    fun text(key: String): String? = firstItem(key)

    fun isPercent(key: String): Boolean = draft[key]?.let { itemOf(key, it).endsWith('%') } == true

    /**
     * Base a percent value of [key] is relative to (its `ratio_over` option), in the unit of that option:
     * draft first, then `facts.extra` (printer keys), `nozzle_diameter` also from `facts.nozzleDiameter`.
     * A base that is itself a percent is resolved recursively (depth cap 4). Null or 0: null (switch disabled).
     */
    fun ratioBase(key: String): Double? = ratioBase(key = key, depth = 0)

    private fun ratioBase(key: String, depth: Int): Double? {
        if (depth >= MAX_RATIO_DEPTH) return null
        val over = OrcaKeys.ratioOver[key] ?: return null
        val raw = draft[over] ?: facts.extra[over]
        val base = if (raw != null) {
            val item = itemOf(over, raw)
            val value = parseMeasure(item) ?: return null
            if (item.endsWith('%')) (ratioBase(key = over, depth = depth + 1) ?: return null) * value / 100.0 else value
        } else if (over == "nozzle_diameter") {
            facts.nozzleDiameter
        } else {
            null
        }
        return base?.takeIf { it != 0.0 }
    }

    private fun firstItem(key: String): String? = draft[key]?.let { itemOf(key, it) }

    private fun itemOf(key: String, raw: String): String = when (OrcaKeys.types[key]) {
        OrcaType.Floats, OrcaType.Ints, OrcaType.Bools, OrcaType.Enums, OrcaType.Percents, OrcaType.FloatsOrPercents,
        -> raw.substringBefore(',')
        else -> raw
    }

    private fun parseMeasure(raw: String): Double? = parseNumber(raw.trim().removeSuffix("%"))
}
