package de.crysxd.pocketknife.profiles.library

import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.OrcaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Resolves a library preset to Orca's fully flattened config (AC3), the way `PresetBundle::resolve_vendor_preset` does:
 * kind defaults, then the `inherits` chain root first, where every record applies its `include`s in list order and then its own keys
 * (later replaces earlier, vectors whole); then `extend_default_config_length` (variant vectors padded / truncated by
 * `VariantKeys`) and `Preset::normalize` (non-variant filament vectors cut to the filament count).
 *
 * Result: `Map<String, String>` in Orca serialization with exactly the keys of `defaults.json` for the kind plus `<kind>_settings_id`.
 * Orca's bookkeeping keys (`name`, `type`, `from`, `instantiation`, `setting_id`, `include`, `description`, `filament_id`) are not part of
 * the result (Orca keeps them on the `Preset` object) and `inherits` is always empty, like in Orca's resolved system presets.
 *
 * Not thread safe (the record cache is a plain map): call from one coroutine / thread at a time.
 */
internal class Flattener(
    private val table: PresetTable,
    private val defaults: Defaults,
    private val assets: LibraryAssets,
    private val cacheSize: Int = 64,
) {
    private val parsed = LinkedHashMap<Int, JsonObject>()

    /** Own keys of a record (parsed pack line), cached up to [cacheSize] records (insertion order eviction). */
    private fun own(record: Int): JsonObject {
        parsed[record]?.let { return it }
        val bytes = assets.readBytes(PACK, table.offset(record), table.length(record))
        val obj = json.parseToJsonElement(bytes.decodeToString()) as JsonObject
        if (parsed.size >= cacheSize) parsed.remove(parsed.keys.first())
        parsed[record] = obj
        return obj
    }

    fun resolve(record: Int): Map<String, String> {
        val kind = table.kind(record)
        require(kind != LibraryKind.Model) { "Models have no flattened config: ${table.name(record)}" }
        val kindDefaults = defaults.forKind(kind)
        val slots = LinkedHashMap<String, Slot>(kindDefaults.size * 2)
        for ((k, v) in kindDefaults) slots[k] = Slot(text = v)
        val settingsIdKey = settingsIdKey(kind)
        val fromPreset = HashSet<String>()

        val chain = ArrayDeque<Int>()
        var cur = record
        while (cur >= 0) {
            check(chain.size < MAX_DEPTH && cur !in chain) { "inherits chain of ${table.name(record)} is too deep or cyclic" }
            chain.addFirst(cur)
            cur = table.parent(cur)
        }
        for (r in chain) {
            for (inc in table.includes(r)) apply(slots, own(inc), kindDefaults, settingsIdKey, fromPreset)
            apply(slots, own(r), kindDefaults, settingsIdKey, fromPreset)
            if (kind == LibraryKind.Machine) {
                // Orca resolves every record on top of its parent's RESOLVED config: `extend_default_config_length` after each record, `Preset::normalize`
                // after each instantiable one. A child of a multi-extruder parent (normalize grew `printer_extruder_variant`) therefore pads its variant
                // keys to the parent's variant count (WonderMaker ZR Ultra S: `hotend_cooling_rate`), which one pass at the end would not see.
                extendLengths(slots, kind, kindDefaults)
                if (r == record || table.isInstantiable(r)) normalizeMachine(slots, kindDefaults)
            }
        }
        if (settingsIdKey !in slots) slots[settingsIdKey] = Slot(text = if (kind == LibraryKind.Filament) "\"\"" else "")

        if (kind == LibraryKind.Machine && "thumbnails" in fromPreset) normalizeThumbnails(slots)
        if (kind != LibraryKind.Machine) extendLengths(slots, kind, kindDefaults)
        if (kind == LibraryKind.Filament) normalizeFilament(slots, kindDefaults)

        val out = LinkedHashMap<String, String>(slots.size * 2)
        for ((k, slot) in slots) out[k] = slot.serialized(typeOf(k))
        out["inherits"] = ""
        return out
    }

    private fun apply(
        slots: MutableMap<String, Slot>,
        obj: JsonObject,
        kindDefaults: Map<String, String>,
        settingsIdKey: String,
        fromPreset: MutableSet<String>,
    ) {
        for ((key, value) in obj) {
            if (key in BOOKKEEPING) continue
            // Orca removes keys that are not in the kind's default config (Preset::remove_invalid_keys).
            if (key !in kindDefaults && key != settingsIdKey) continue
            val type = typeOf(key)
            fromPreset += key
            slots[key] = when {
                type == null -> Slot(text = ValueSerializer.serialize(key, value))
                ValueSerializer.isVector(type) -> Slot(elems = ValueSerializer.elements(type, value, key))
                else -> Slot(text = ValueSerializer.serialize(type, value, key))
            }
        }
    }

    /**
     * `PrintConfigDef::handle_legacy_composite`: `thumbnails` is rewritten to `WxH/EXT, WxH/EXT` (extension from `thumbnails_format`,
     * default PNG), only when a preset sets it (the default text stays as it is). Orca throws on an invalid list; here the text is left as it is.
     */
    private fun normalizeThumbnails(slots: MutableMap<String, Slot>) {
        val text = slots["thumbnails"]?.text ?: return
        if (text.isEmpty()) return
        val defExt = slots["thumbnails_format"]?.text?.takeIf { it.isNotEmpty() } ?: "PNG"
        val parts = text.split(',').map { item ->
            val x = item.indexOf('x')
            if (x <= 0) return
            val rest = item.substring(x + 1)
            val slash = rest.indexOf('/')
            val h = (if (slash >= 0) rest.substring(0, slash) else rest).trim().toDoubleOrNull() ?: return
            val w = item.substring(0, x).trim().toDoubleOrNull() ?: return
            if (w <= 0 || w >= 1000 || h <= 0 || h >= 1000) return
            // `std::getline(iss, ext_str, '/')` (Thumbnails.cpp 571): the extension ends at the next `/`, anything after it is ignored (`COLPIC/#30394F`)
            val ext = (if (slash >= 0) rest.substring(slash + 1).substringBefore('/') else "").ifEmpty { defExt }.uppercase()
            if (ext !in THUMBNAIL_FORMATS) return
            ValueSerializer.formatNumber(w) + "x" + ValueSerializer.formatNumber(h) + "/" + ext
        }
        slots["thumbnails"] = Slot(text = parts.joinToString(", "))
    }

    /** `extend_default_config_length`: variant keys get the variant count (padding repeats the first value, nil is replaced by the default). */
    private fun extendLengths(slots: MutableMap<String, Slot>, kind: LibraryKind, kindDefaults: Map<String, String>) {
        val length: Int
        val sets: List<Pair<Set<String>, Int>>
        when (kind) {
            LibraryKind.Process -> {
                length = slots["print_extruder_variant"]?.count(OrcaType.Strings) ?: 1
                sets = listOf(VariantKeys.print to length)
            }
            LibraryKind.Filament -> {
                length = slots["filament_extruder_variant"]?.count(OrcaType.Strings) ?: 1
                sets = listOf(VariantKeys.filament to length)
            }
            else -> {
                var machine = 1
                slots["nozzle_diameter"]?.let { machine = it.count(OrcaType.Floats) }
                slots["printer_extruder_variant"]?.let { machine = it.count(OrcaType.Strings) }
                sets = listOf(VariantKeys.printer1 to machine, VariantKeys.printer2 to machine * 2)
            }
        }
        for ((keys, len) in sets) {
            for (key in keys) {
                val slot = slots[key] ?: continue
                val type = typeOf(key)?.takeIf { ValueSerializer.isVector(it) } ?: continue
                var elems = slot.elementsOf(type)
                val default = kindDefaults[key]?.let { ValueSerializer.splitSerialized(type, it) }.orEmpty()
                if (elems.isNotEmpty() && elems.all { it == "nil" } && default.isNotEmpty() && key !in VariantKeys.filamentOverride) {
                    elems = List(len) { default.first() }
                } else {
                    elems = resize(elems, len, default)
                }
                slots[key] = Slot(elems = elems)
            }
        }
    }

    /**
     * `Preset::normalize` for machines (Preset.cpp 555-571): a printer with `single_extruder_multi_material = 0` gets `set_num_extruders(nozzle count)`
     * (PrintConfig.cpp 10634): `extruder_variant_list` grows to the nozzle count, `printer_extruder_id` / `printer_extruder_variant` are rebuilt from it
     * (a list item is a `,` separated variant list, `extend_extruder_variant` 10587-10632), the doubled variant keys follow the new variant count and every
     * extruder option key is resized to `get_parameter_size` (variant count, twice the variant count, or the nozzle count). Padding repeats the first element.
     * Orca 2.5.0 has 161 such presets (multi-nozzle Creality / FELIX / Custom tool changers).
     */
    private fun normalizeMachine(slots: MutableMap<String, Slot>, kindDefaults: Map<String, String>) {
        if (slots["single_extruder_multi_material"]?.text != "0") return
        val n = slots["nozzle_diameter"]?.count(OrcaType.Floats) ?: return
        fun elems(key: String, type: OrcaType) = slots[key]?.elementsOf(type).orEmpty()
        fun defaultOf(key: String, type: OrcaType) = kindDefaults[key]?.let { ValueSerializer.splitSerialized(type, it) }.orEmpty()

        val list = resize(elems("extruder_variant_list", OrcaType.Strings), n, defaultOf("extruder_variant_list", OrcaType.Strings))
        slots["extruder_variant_list"] = Slot(elems = list)
        val ids = mutableListOf<String>()
        val variants = mutableListOf<String>()
        list.forEachIndexed { i, item ->
            // boost::split with token_compress_on: adjacent separators collapse, an empty item still yields one empty token
            val parts = item.split(',').filterIndexed { j, part -> j == 0 || part.isNotEmpty() }
            repeat(parts.size) { ids += (i + 1).toString() }
            variants += parts
        }
        slots["printer_extruder_id"] = Slot(elems = ids)
        slots["printer_extruder_variant"] = Slot(elems = variants)

        fun parameterSize(key: String): Int = when (key) {
            in VariantKeys.printer1 -> variants.size
            in VariantKeys.printer2 -> variants.size * 2
            else -> n
        }
        for (key in VariantKeys.printer2) {
            val type = typeOf(key)?.takeIf { it == OrcaType.Floats } ?: continue
            val slot = slots[key] ?: continue
            slots[key] = Slot(elems = resize(slot.elementsOf(type), parameterSize(key), defaultOf(key, type)))
        }
        for (key in EXTRUDER_OPTION_KEYS) {
            val type = typeOf(key)?.takeIf { ValueSerializer.isVector(it) } ?: continue
            val slot = slots[key] ?: continue
            slots[key] = Slot(elems = resize(slot.elementsOf(type), parameterSize(key), defaultOf(key, type)))
        }
    }

    /** `Preset::normalize` for filaments: every vector key that is not per-variant is cut to the filament count. */
    private fun normalizeFilament(slots: MutableMap<String, Slot>, kindDefaults: Map<String, String>) {
        val n = slots["filament_diameter"]?.count(OrcaType.Floats) ?: 1
        for ((key, slot) in slots.entries.toList()) {
            if (key == "compatible_prints" || key == "compatible_printers") continue
            if (key in VariantKeys.filament || key in VariantKeys.filamentDev) continue
            val type = typeOf(key)?.takeIf { ValueSerializer.isVector(it) } ?: continue
            val default = kindDefaults[key]?.let { ValueSerializer.splitSerialized(type, it) }.orEmpty()
            slots[key] = Slot(elems = resize(slot.elementsOf(type), n, default))
        }
    }

    /** `ConfigOptionVector::resize`: truncate, or pad with the first element (the default's first element if empty). */
    private fun resize(elems: List<String>, n: Int, default: List<String>): List<String> = when {
        n == 0 -> emptyList()
        n < elems.size -> elems.subList(0, n)
        n > elems.size -> {
            val fill = elems.firstOrNull() ?: default.firstOrNull()
            if (fill == null) elems else elems + List(n - elems.size) { fill }
        }
        else -> elems
    }

    /** A value either as serialized text (defaults, scalars) or as vector elements (pack arrays, after resizing). */
    private class Slot(var elems: List<String>? = null, var text: String? = null) {
        fun elementsOf(type: OrcaType): List<String> = elems ?: ValueSerializer.splitSerialized(type, text.orEmpty())
        fun count(type: OrcaType): Int = elementsOf(type).size.coerceAtLeast(1)
        fun serialized(type: OrcaType?): String = text ?: ValueSerializer.join(type ?: OrcaType.Strings, elems.orEmpty())
    }

    companion object {
        const val PACK = "pack.jsonl"
        private const val MAX_DEPTH = 32
        private val THUMBNAIL_FORMATS = setOf("PNG", "JPG", "QOI", "BTT_TFT", "COLPIC")

        private val json = Json

        /** `PrintConfigDef::init_extruder_option_keys` (PrintConfig.cpp 8995), without `default_filament_profile` (not resized). */
        private val EXTRUDER_OPTION_KEYS = listOf(
            "default_nozzle_volume_type", "deretraction_speed", "extruder_colour", "extruder_offset", "extruder_printable_height", "extruder_type",
            "long_retractions_when_cut", "max_layer_height", "min_layer_height", "nozzle_diameter", "nozzle_flush_dataset", "nozzle_type", "nozzle_volume",
            "retract_after_wipe", "retract_before_wipe", "retract_length_toolchange", "retract_lift_above", "retract_lift_below", "retract_lift_enforce",
            "retract_restart_extra", "retract_restart_extra_toolchange", "retract_when_changing_layer", "retraction_distances_when_cut", "retraction_length",
            "retraction_minimum_travel", "retraction_speed", "travel_slope", "wipe", "wipe_distance", "z_hop", "z_hop_types",
        )

        /** Keys Orca keeps on the Preset object, not in the resolved config. */
        val BOOKKEEPING = setOf(
            "type", "name", "from", "setting_id", "instantiation", "filament_id", "renamed_from", "description", "include", "inherits",
        )

        fun settingsIdKey(kind: LibraryKind): String = when (kind) {
            LibraryKind.Machine -> "printer_settings_id"
            LibraryKind.Filament -> "filament_settings_id"
            else -> "print_settings_id"
        }

        /** Type of a key; the `*_settings_id` keys are not in options.json. */
        fun typeOf(key: String): OrcaType? = OrcaKeys.types[key] ?: when (key) {
            "filament_settings_id" -> OrcaType.Strings
            "printer_settings_id", "print_settings_id" -> OrcaType.String
            else -> null
        }
    }
}
