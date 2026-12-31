package de.crysxd.pocketknife.profiles.library

import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.OrcaType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

/**
 * Pack JSON value (string or array of strings) to Orca's `opt_serialize` form, driven by [OrcaKeys.types].
 * Mirrors `ConfigOption*::serialize` in OrcaSlicer `Config.hpp`: numbers print like C++ `ostream << double`
 * (6 significant digits, no trailing zeros), percents get `%`, points `XxY` (scalar `X,Y`), `Strings` are `;`-joined and
 * quoted by `escape_strings_cstyle`, `String` is escaped by `escape_string_cstyle`.
 */
internal object ValueSerializer {
    /** Serialized value of [key] (type from [OrcaKeys.types]; unknown keys are kept as text, arrays as `Strings`). */
    fun serialize(key: String, value: JsonElement): String {
        val type = OrcaKeys.types[key] ?: return serializeUntyped(value)
        return serialize(type, value, key)
    }

    /** [key] only selects the legacy value rewrites ([LegacyValues]); pass it when it is known. */
    fun serialize(type: OrcaType, value: JsonElement, key: String = ""): String =
        if (isVector(type)) {
            join(type, elements(type, value, key))
        } else {
            // Orca joins a JSON array into one string with `,` and deserializes that (Config.cpp load_from_json), e.g. `thumbnails`
            val raw = (value as? JsonPrimitive)?.content ?: (value as? JsonArray)?.let { arr -> arr.joinToString(",") { rawOf(it) } } ?: value.toString()
            scalar(type, raw, key)
        }

    private fun rawOf(e: JsonElement): String = (e as? JsonPrimitive)?.content ?: e.toString()

    /**
     * Elements of a vector value in canonical (serialized element) form. Legacy value rewrites ([LegacyValues]) apply to a string value
     * and to a one-element array: `load_from_json` calls `handle_legacy` for an array with an empty value (Config.cpp ~1010, key rename
     * only) but then `set_deserialize` -> `set_deserialize_nothrow` runs `handle_legacy` again on the `,`-joined array (Config.cpp 606),
     * so a value rewrite matches the join, which equals the element only for a one-element array (verified, not a bug).
     */
    fun elements(type: OrcaType, value: JsonElement, key: String = ""): List<String> {
        var raw: List<String> = when (value) {
            is JsonArray -> value.map(::rawOf)
            is JsonPrimitive -> splitSerialized(type, LegacyValues.map(key, value.content))
            else -> listOf(value.toString())
        }
        if (value is JsonArray && raw.size == 1) raw = listOf(LegacyValues.map(key, raw[0]))
        // Orca deserializes the `,`-joined array, so an element like "5000,5000" is two numbers (Config.hpp 932 / 1116)
        if (value is JsonArray && (type == OrcaType.Floats || type == OrcaType.Ints || type == OrcaType.Points) && raw.any { ',' in it }) {
            raw = raw.joinToString(",").split(',')
        }
        if (raw.isEmpty()) {
            // Orca deserializes an empty array as "", which pushes one 0 for numeric vectors and nothing for points / strings.
            return when (type) {
                OrcaType.Floats, OrcaType.Ints, OrcaType.Percents, OrcaType.FloatsOrPercents -> listOf("0")
                else -> emptyList()
            }
        }
        return raw.map { element(type, it) }
    }

    fun isVector(type: OrcaType): Boolean = when (type) {
        OrcaType.Floats, OrcaType.Ints, OrcaType.Bools, OrcaType.Enums, OrcaType.Percents, OrcaType.FloatsOrPercents,
        OrcaType.Points, OrcaType.PointsGroups, OrcaType.Strings,
        -> true
        else -> false
    }

    /** One element of a vector, or the whole value of a scalar, in canonical form (not yet escaped for Strings / String). */
    fun element(type: OrcaType, raw: String): String {
        val s = raw.trim()
        return when (type) {
            // Orca reads numbers with `istringstream >> double / int` (Config.hpp 844, 951, 1040, 1130): only the leading number counts, so a legacy
            // `50%` in a plain float key is 50 (`initial_layer_infill_speed`, `bridge_speed`, ...); no number at all gives 0 in a vector.
            OrcaType.Float -> if (s == "nil") s else leadingNumber(s)?.let(::formatNumber) ?: if (s.isEmpty()) "0" else raw
            OrcaType.Floats -> if (s == "nil") s else leadingNumber(s)?.let(::formatNumber) ?: "0"
            OrcaType.Int -> if (s == "nil") s else leadingNumber(s, integer = true)?.toLong()?.toString() ?: if (s.isEmpty()) "0" else raw
            OrcaType.Ints -> if (s == "nil") s else leadingNumber(s, integer = true)?.toLong()?.toString() ?: "0"
            OrcaType.Bool, OrcaType.Bools -> when {
                s == "1" || s.equals("true", ignoreCase = true) -> "1"
                s == "0" || s.equals("false", ignoreCase = true) -> "0"
                else -> raw
            }
            OrcaType.Percent, OrcaType.Percents -> if (s == "nil") s else s.removeSuffix("%").trim().toDoubleOrNull()?.let { formatNumber(it) + "%" } ?: raw
            // `ConfigOptionFloatOrPercent::deserialize` (Config.hpp 1381): `iss >> value` (leading number, `2,5` is 2), percent = any `%` in the text
            OrcaType.FloatOrPercent, OrcaType.FloatsOrPercents ->
                if (s == "nil") s else leadingNumber(s)?.let { formatNumber(it) + if ('%' in s) "%" else "" } ?: raw
            OrcaType.Point -> point(s)?.let { (x, y) -> formatNumber(x) + "," + formatNumber(y) } ?: raw
            OrcaType.Points -> pointsElement(s)
            else -> raw
        }
    }

    /**
     * One point of `ConfigOptionPoints::deserialize` (Config.hpp 1628): `std::getline(.., 'x')` for x, again for y, each read with `>>` (leading number, 0 if
     * missing). So `-20` is `-20x0`, `0X0` has no separator (x = 0, y = 0) and spaces around the numbers are skipped.
     */
    private fun pointsElement(s: String): String {
        val parts = s.split('x')
        val x = leadingNumber(parts[0].trim()) ?: 0.0
        val y = parts.getOrNull(1)?.let { leadingNumber(it.trim()) } ?: 0.0
        return formatNumber(x) + "x" + formatNumber(y)
    }

    /** Numeric prefix of [s] like C++ `istream >> double` (or `>> int` when [integer]); null if there is none. */
    private fun leadingNumber(s: String, integer: Boolean = false): Double? {
        var i = 0
        if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
        val digitsStart = i
        while (i < s.length && s[i].isDigit()) i++
        var digits = i - digitsStart
        if (!integer && i < s.length && s[i] == '.') {
            i++
            val fracStart = i
            while (i < s.length && s[i].isDigit()) i++
            digits += i - fracStart
        }
        if (digits == 0) return null
        if (!integer && i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            var j = i + 1
            if (j < s.length && (s[j] == '+' || s[j] == '-')) j++
            val expStart = j
            while (j < s.length && s[j].isDigit()) j++
            if (j > expStart) i = j
        }
        return s.substring(0, i).toDoubleOrNull()
    }

    private fun scalar(type: OrcaType, raw: String, key: String): String = when (type) {
        // `ConfigOptionString::deserialize` unescapes (`unescape_string_cstyle`, Config.cpp 150), serialize escapes again: a literal `\n` stays `\n`,
        // `\\` becomes `\`, a lone `\x` becomes `x`; a trailing lone backslash fails the deserialize (value kept as it is here).
        OrcaType.String -> LegacyValues.map(key, raw).let { escapeString(unescapeString(it) ?: it) }
        else -> element(type, LegacyValues.map(key, raw))
    }

    private fun serializeUntyped(value: JsonElement): String = when (value) {
        is JsonPrimitive -> value.content
        is JsonArray -> escapeStrings(value.map { (it as? JsonPrimitive)?.content ?: it.toString() })
        else -> value.toString()
    }

    /** `XxY`, `X,Y` (any case of x) to its two numbers. */
    private fun point(s: String): Pair<Double, Double>? {
        val parts = s.split('x', 'X', ',').map { it.trim() }
        if (parts.size != 2) return null
        val x = parts[0].toDoubleOrNull() ?: return null
        val y = parts[1].toDoubleOrNull() ?: return null
        return x to y
    }

    /** Joins canonical elements the way the vector's `serialize()` does. */
    fun join(type: OrcaType, elements: List<String>): String = when (type) {
        OrcaType.Strings -> escapeStrings(elements)
        OrcaType.PointsGroups -> elements.joinToString("#")
        else -> elements.joinToString(",")
    }

    /** Inverse of [join] for a serialized (default) value. */
    fun splitSerialized(type: OrcaType, s: String): List<String> = when (type) {
        OrcaType.Strings -> unescapeStrings(s)
        OrcaType.PointsGroups -> if (s.isEmpty()) emptyList() else s.split('#')
        OrcaType.Points -> if (s.isEmpty()) emptyList() else s.split(',').map { it.trim() }
        else -> if (s.isEmpty()) emptyList() else s.split(',').map { it.trim() }
    }

    /** `unescape_string_cstyle` (Config.cpp 150): `\r` and `\n` become control characters, any other escaped character is itself; null on a trailing backslash. */
    fun unescapeString(s: String): String? {
        if ('\\' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\') {
                if (++i == s.length) return null
                out.append(
                    when (val n = s[i]) {
                        'r' -> '\r'
                        'n' -> '\n'
                        else -> n
                    },
                )
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }

    /** `escape_string_cstyle`. */
    fun escapeString(s: String): String = buildString {
        for (c in s) when (c) {
            '\r' -> append("\\r")
            '\n' -> append("\\n")
            '\\', '"' -> append('\\').append(c)
            else -> append(c)
        }
    }

    /** `escape_strings_cstyle`: `;`-joined, an element is quoted only if it holds a special character (or is the only, empty element). */
    fun escapeStrings(strs: List<String>): String = buildString {
        strs.forEachIndexed { j, str ->
            if (j > 0) append(';')
            val quote = (strs.size == 1 && str.isEmpty()) || str.any { it == ' ' || it == '\t' || it == ';' || it == '\\' || it == '"' || it == '\r' || it == '\n' }
            if (quote) {
                append('"')
                for (c in str) when (c) {
                    '\\', '"' -> append('\\').append(c)
                    '\r' -> append("\\r")
                    '\n' -> append("\\n")
                    else -> append(c)
                }
                append('"')
            } else {
                append(str)
            }
        }
    }

    /** `unescape_strings_cstyle`: `;`-separated, optionally quoted elements with `\n`, `\r`, `\\`, `\"` escapes. */
    fun unescapeStrings(s: String): List<String> {
        if (s.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        var quoted = false
        while (i < s.length) {
            val c = s[i]
            when {
                quoted && c == '\\' && i + 1 < s.length -> {
                    i++
                    cur.append(
                        when (val n = s[i]) {
                            'n' -> '\n'
                            'r' -> '\r'
                            else -> n
                        },
                    )
                }
                c == '"' -> quoted = !quoted
                c == ';' && !quoted -> {
                    out += cur.toString()
                    cur.clear()
                }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }

    /** Sign of `d - digits * 10^pow10` for positive finite [d], exactly (big integer arithmetic on both sides scaled to integers). */
    private fun compareExact(d: Double, digits: Long, pow10: Int): Int {
        val bits = d.toRawBits()
        val expBits = ((bits shr 52) and 0x7FF).toInt()
        val frac = bits and ((1L shl 52) - 1)
        val mant = if (expBits == 0) frac else frac or (1L shl 52)
        val e2 = (if (expBits == 0) 1 else expBits) - 1075
        // d = mant * 2^e2, target = digits * 10^pow10; move every negative exponent to the other side
        val left = Nat(mant)
        val right = Nat(digits)
        if (e2 >= 0) left.mulPow(2, e2) else right.mulPow(2, -e2)
        if (pow10 >= 0) right.mulPow(10, pow10) else left.mulPow(10, -pow10)
        return left.compareTo(right)
    }

    /** Minimal non-negative big integer (base 1e9, little endian) for [compareExact]. */
    private class Nat(value: Long) {
        private val parts = ArrayList<Long>().apply {
            var v = value
            do { add(v % BASE); v /= BASE } while (v > 0)
        }

        fun mulPow(factor: Int, times: Int) {
            var remaining = times
            // chunks keep `part * chunk + carry` below Long.MAX_VALUE (part < 1e9, chunk < 2^30)
            val chunkExp = if (factor == 2) 29 else 9
            val chunkSize = if (factor == 2) 1L shl 29 else 1_000_000_000L
            while (remaining > 0) {
                val n = minOf(remaining, chunkExp)
                var m = 1L
                repeat(n) { m *= factor }
                if (n == chunkExp) m = chunkSize
                var carry = 0L
                for (i in parts.indices) {
                    val v = parts[i] * m + carry
                    parts[i] = v % BASE
                    carry = v / BASE
                }
                while (carry > 0) { parts.add(carry % BASE); carry /= BASE }
                remaining -= n
            }
        }

        fun compareTo(other: Nat): Int {
            if (parts.size != other.parts.size) return parts.size.compareTo(other.parts.size)
            for (i in parts.indices.reversed()) if (parts[i] != other.parts[i]) return parts[i].compareTo(other.parts[i])
            return 0
        }

        private companion object {
            const val BASE = 1_000_000_000L
        }
    }

    /** C++ `ostream << double` (`%g`, 6 significant digits): `90.0` is `90`, `0.10` is `0.1`, `1e-05`, `1e+06`. */
    fun formatNumber(d: Double): String {
        if (d.isNaN()) return "nil"
        if (d.isInfinite()) return if (d > 0) "inf" else "-inf"
        if (d == 0.0) return if (1.0 / d < 0) "-0" else "0"
        val negative = d < 0
        // Shortest decimal digits and exponent from Kotlin's toString (e.g. "1.234E-5", "123.45").
        val text = abs(d).toString()
        val mantissa: String
        var exp10: Int
        val e = text.indexOf('E')
        if (e >= 0) {
            mantissa = text.substring(0, e)
            exp10 = text.substring(e + 1).toInt()
        } else {
            mantissa = text
            exp10 = 0
        }
        val dot = mantissa.indexOf('.')
        val intPart = if (dot >= 0) mantissa.substring(0, dot) else mantissa
        val fracPart = if (dot >= 0) mantissa.substring(dot + 1) else ""
        var digits = (intPart + fracPart).trimStart('0')
        val leadingZeros = (intPart + fracPart).length - (intPart + fracPart).trimStart('0').length
        // decimal exponent of the first significant digit
        exp10 += intPart.length - 1 - leadingZeros
        digits = digits.trimEnd('0').ifEmpty { "0" }
        // round to 6 significant digits (half up on the shortest representation)
        if (digits.length > 6) {
            // printf rounds the exact binary value: a shortest repr that ends exactly on a 7th digit `5` (110.5855) is a tie only on paper, the double is
            // slightly above or below it (110.5855 is below, so Orca prints 110.585). Decide those by exact comparison, a true tie rounds to even.
            val roundUp = if (digits.length == 7 && digits[6] == '5') {
                val cmp = compareExact(abs(d), digits.toLong(), exp10 - 6)
                cmp > 0 || (cmp == 0 && (digits[5] - '0') % 2 == 1)
            } else {
                digits[6] >= '5'
            }
            var head = digits.substring(0, 6).toLong()
            if (roundUp) head++
            var h = head.toString()
            if (h.length > 6) {
                exp10++
                h = h.substring(0, 6)
            }
            digits = h.trimEnd('0').ifEmpty { "0" }
        }
        val sb = StringBuilder()
        if (negative) sb.append('-')
        if (exp10 < -4 || exp10 >= 6) {
            sb.append(digits[0])
            if (digits.length > 1) sb.append('.').append(digits, 1, digits.length)
            sb.append('e').append(if (exp10 < 0) '-' else '+')
            val ae = abs(exp10)
            if (ae < 10) sb.append('0')
            sb.append(ae)
        } else if (exp10 >= 0) {
            if (digits.length <= exp10 + 1) {
                sb.append(digits).append("0".repeat(exp10 + 1 - digits.length))
            } else {
                sb.append(digits, 0, exp10 + 1).append('.').append(digits, exp10 + 1, digits.length)
            }
        } else {
            sb.append("0.").append("0".repeat(-exp10 - 1)).append(digits)
        }
        return sb.toString()
    }
}

/**
 * Orca `PrintConfigDef::handle_legacy` value rewrites (PrintConfig.cpp, 2.5.0) for values that stay under their key.
 * Orca applies them to every value while loading a preset; the pack still carries the legacy spellings.
 */
internal object LegacyValues {
    private val zigZagKeys = setOf(
        "sparse_infill_pattern", "top_surface_pattern", "bottom_surface_pattern",
        "internal_solid_infill_pattern", "ironing_pattern", "support_ironing_pattern",
    )

    fun map(key: String, value: String): String {
        fun truthy() = value == "1" || value.equals("true", ignoreCase = true)
        fun falsy() = value == "0" || value.equals("false", ignoreCase = true)
        return when {
            key == "curr_bed_type" && value == "SuperTack Plate" -> "Supertack Plate"
            key == "timelapse_type" && value == "2" -> "0"
            key == "support_type" && value == "normal" -> "normal(manual)"
            key == "support_type" && value == "tree" -> "tree(manual)"
            key == "support_type" && value == "hybrid(auto)" -> "tree(auto)"
            key == "support_base_pattern" && value == "none" -> "hollow"
            key == "tree_support_wall_count" && value == "-1" -> "0"
            key == "overhang_fan_threshold" && value == "5%" -> "10%"
            key in setOf("nozzle_volume_type", "default_nozzle_volume_type", "printer_extruder_variant", "print_extruder_variant", "filament_extruder_variant", "extruder_variant_list") ->
                value.replace("Normal", "Standard").replace("Big Traffic", "High Flow")
            key == "extruder_type" -> value.replace("DirectDrive", "Direct Drive")
            key == "enable_power_loss_recovery" -> if (truthy()) "enable" else if (falsy()) "disable" else value
            key == "enable_arc_fitting" -> if (truthy()) "enabled" else if (falsy()) "disabled" else value
            key == "ensure_vertical_shell_thickness" -> if (value == "1") "ensure_all" else if (value == "0") "ensure_moderate" else value
            key == "ironing_angle" && value.startsWith("-") -> "0"
            key == "draft_shield" && value == "limited" -> "disabled"
            key in zigZagKeys && value == "zig-zag" -> "rectilinear"
            key == "filament_map_mode" && value == "Auto" -> "Auto For Flush"
            key == "wall_direction" && value == "auto" -> "ccw"
            key == "filament_type" && value == "ASA-Aero" -> "ASA-AERO"
            else -> value
        }
    }
}
