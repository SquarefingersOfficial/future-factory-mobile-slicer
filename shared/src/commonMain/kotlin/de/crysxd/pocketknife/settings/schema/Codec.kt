package de.crysxd.pocketknife.settings.schema

import de.crysxd.pocketknife.profiles.library.ValueSerializer
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Orca raw string <-> typed [Value].
 *
 * Laws (AC19): `encode(decode(raw), raw) == raw` for every raw, and `encode(Opaque(raw), _) == raw`.
 * Raw formats (checked against options.json defaults and the Orca library profiles): bool "1"/"0", vectors
 * "500,200" (comma), percents "70%", points "0x0,200x0,200x200,0x200" (comma between points, "x" inside),
 * colour "#RRGGBB", "nil" = unset vector item (decodes to [Value.Opaque]).
 */
internal interface Codec {
    /** `null` raw (key missing) decodes to the codec's default. */
    fun decode(raw: String?): Value

    /** [previousRaw] is the current draft raw of the key (or null): parts the codec does not edit are kept. */
    fun encode(value: Value, previousRaw: String?): String
}

private const val SCALE = 1_000_000.0

/** Shortest plain decimal text without float noise: 200.0 -> "200", 0.1 + 0.2 -> "0.3", never an exponent. */
internal fun formatNumber(v: Double): String {
    val scaled = (abs(v) * SCALE).roundToLong()
    val int = scaled / 1_000_000L
    val frac = (scaled % 1_000_000L).toString().padStart(length = 6, padChar = '0').trimEnd('0')
    val sign = if (v < 0 && scaled != 0L) "-" else ""
    return if (frac.isEmpty()) "$sign$int" else "$sign$int.$frac"
}

internal fun parseNumber(raw: String): Double? {
    val d = raw.trim().toDoubleOrNull() ?: return null
    return if (d.isNaN() || d.isInfinite()) null else d
}

/** Encode helper: unchanged value keeps the previous text byte for byte ("0.20" stays "0.20"). */
private inline fun Codec.keeping(value: Value, previousRaw: String?, encodeChanged: () -> String): String {
    if (value is Value.Opaque) return value.raw
    if (previousRaw != null && decode(previousRaw) == value) return previousRaw
    return encodeChanged()
}

/** One value: number (float / int), bool, enum id, string. */
internal class Scalar(val type: OrcaType, private val default: Value) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        return when (type) {
            OrcaType.Float, OrcaType.Floats -> parseNumber(raw)?.let { Value.Num(it) }
            OrcaType.Int, OrcaType.Ints -> parseNumber(raw)?.takeIf { it == it.roundToLong().toDouble() }?.let { Value.Num(it) }
            OrcaType.Bool, OrcaType.Bools -> when (raw) {
                "1" -> Value.Flag(true)
                "0" -> Value.Flag(false)
                else -> null
            }
            OrcaType.Enum, OrcaType.Enums -> Value.Choice(raw)
            // Orca stores String options escaped (`\n` for a newline, `escape_string_cstyle`): the editor shows the real text.
            OrcaType.String -> Value.Text(ValueSerializer.unescapeString(raw) ?: raw)
            else -> Value.Text(raw)
        } ?: Value.Opaque(raw)
    }

    override fun encode(value: Value, previousRaw: String?): String = keeping(value, previousRaw) {
        when (value) {
            is Value.Num -> formatNumber(value.v)
            is Value.Flag -> if (value.on) "1" else "0"
            is Value.Choice -> value.id
            is Value.Text -> if (type == OrcaType.String) ValueSerializer.escapeString(value.s) else value.s
            else -> previousRaw ?: ""
        }
    }
}

/**
 * Item [index] of a comma separated vector ("500,200" = [normal, silent]); the other items are kept.
 * An index past the end decodes to the inner default; on encode the vector is padded with the last item.
 *
 * [fill] (print variant vectors): reads item [index], and an edit writes the new value into **every** item (the element count
 * of the stored vector is kept, an empty one gets one item), so the engine sees the value whichever variant (printer / extruder
 * index) it reads. An unchanged value keeps the stored text. A change transfer must not keep it ("100,60" + a changed value 100 has to
 * become "100,100"): it uses [encodeAll], given the target profile's vector as previousRaw so its element count is kept.
 */
internal class VectorItem(val index: Int, val inner: Codec, val fill: Boolean = false, val whole: Boolean = false) : Codec {
    // [whole]: the option is one list the row picks as a whole (Plate settings filament order "2,1,3"), not one item of it.
    override fun decode(raw: String?): Value = if (whole) inner.decode(raw) else inner.decode(raw?.split(',')?.getOrNull(index))

    /** [value] in every item of [previousRaw] (one item when it is null or empty), even when item [index] already equals it. */
    fun encodeAll(value: Value, previousRaw: String?): String {
        if (value is Value.Opaque) return encode(value = value, previousRaw = previousRaw)
        val parts = previousRaw?.split(',').orEmpty()
        val item = inner.encode(value = value, previousRaw = parts.getOrNull(index))
        return List(size = parts.size.coerceAtLeast(minimumValue = 1)) { item }.joinToString(separator = ",")
    }

    override fun encode(value: Value, previousRaw: String?): String {
        if (whole) return inner.encode(value = value, previousRaw = previousRaw)
        val parts = previousRaw?.split(',').orEmpty().toMutableList()
        // An Opaque value is a raw item passed through (law: encode(Opaque(raw)) puts raw back), never filled.
        if (fill && value !is Value.Opaque) {
            if (previousRaw != null && decode(previousRaw) == value) return previousRaw
            return encodeAll(value = value, previousRaw = previousRaw)
        }
        val item = inner.encode(value = value, previousRaw = parts.getOrNull(index))
        while (parts.size <= index) parts.add(parts.lastOrNull() ?: item)
        parts[index] = item
        return parts.joinToString(separator = ",")
    }
}

/**
 * Item [index] of an Orca `Strings` option (one string per extruder, `;` separated, quoted and escaped by `escape_strings_cstyle`):
 * [inner] sees the plain element text. Other items are kept; an index past the end is padded with the last item.
 */
internal class StringsItem(val index: Int, val inner: Codec) : Codec {
    override fun decode(raw: String?): Value = inner.decode(raw?.let { ValueSerializer.unescapeStrings(it).getOrNull(index) })

    override fun encode(value: Value, previousRaw: String?): String {
        val parts = previousRaw?.let { ValueSerializer.unescapeStrings(it) }.orEmpty().toMutableList()
        // Unchanged value: keep the stored text byte for byte (quoting, empty elements of a multi extruder list).
        if (previousRaw != null) {
            val current = parts.getOrNull(index)
            if (current != null && (if (value is Value.Opaque) value.raw == current else inner.decode(current) == value)) return previousRaw
        }
        val item = inner.encode(value = value, previousRaw = parts.getOrNull(index))
        while (parts.size <= index) parts.add(parts.lastOrNull() ?: item)
        parts[index] = item
        return ValueSerializer.escapeStrings(parts)
    }
}

internal enum class RectSide { Width, Depth, X, Y }

/** One dimension of a single rectangle stored as 4 corner points ("printable_area"); anything else is Opaque. */
internal class RectPart(private val side: RectSide, private val default: Value = Value.Num(0.0)) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        val rect = AreaList.parseRects(raw)?.singleOrNull() ?: return Value.Opaque(raw)
        return Value.Num(
            when (side) {
                RectSide.Width -> rect.w
                RectSide.Depth -> rect.d
                RectSide.X -> rect.x
                RectSide.Y -> rect.y
            },
        )
    }

    override fun encode(value: Value, previousRaw: String?): String {
        if (value !is Value.Num) return (value as? Value.Opaque)?.raw ?: previousRaw.orEmpty()
        if (previousRaw != null && decode(previousRaw) == value) return previousRaw
        val rect = if (previousRaw == null) {
            Rect(x = 0.0, y = 0.0, w = 200.0, d = 200.0)
        } else {
            AreaList.parseRects(previousRaw)?.singleOrNull() ?: return previousRaw // custom shape: not editable here
        }
        val next = when (side) {
            RectSide.Width -> rect.copy(w = value.v)
            RectSide.Depth -> rect.copy(d = value.v)
            RectSide.X -> rect.copy(x = value.v)
            RectSide.Y -> rect.copy(y = value.v)
        }
        return AreaList.format(listOf(next))
    }
}

/** One coordinate of a single point option stored as "x,y" (`bed_mesh_min`); anything else is Opaque. */
internal class PointPart(val index: Int, private val default: Value = Value.Num(0.0)) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        val parts = raw.split(',')
        if (parts.size != 2) return Value.Opaque(raw)
        return parseNumber(parts[index].trim())?.let { Value.Num(it) } ?: Value.Opaque(raw)
    }

    override fun encode(value: Value, previousRaw: String?): String {
        if (value !is Value.Num) return (value as? Value.Opaque)?.raw ?: previousRaw.orEmpty()
        if (previousRaw != null && decode(previousRaw) == value) return previousRaw
        val parts = previousRaw?.split(',')?.takeIf { it.size == 2 }?.toMutableList() ?: mutableListOf("0", "0")
        parts[index] = formatNumber(value.v)
        return parts.joinToString(separator = ",")
    }
}

/** "70%" -> Measure(70, percent). Anything without "%" (e.g. "nil") is Opaque. */
internal class Percent(private val default: Value = Value.Measure(v = 0.0, percent = true)) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        if (!raw.endsWith('%')) return Value.Opaque(raw)
        return parseNumber(raw.dropLast(1))?.let { Value.Measure(v = it, percent = true) } ?: Value.Opaque(raw)
    }

    override fun encode(value: Value, previousRaw: String?): String = keeping(value, previousRaw) {
        if (value is Value.Measure) formatNumber(value.v) + "%" else previousRaw.orEmpty()
    }
}

/** "0.42" (mm) or "105%" (of [ratioOver], resolved by the projector through DraftReader.ratioBase). */
internal class FloatOrPercent(
    val ratioOver: String?,
    private val default: Value = Value.Measure(v = 0.0, percent = false),
) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        val percent = raw.endsWith('%')
        val number = parseNumber(if (percent) raw.dropLast(1) else raw) ?: return Value.Opaque(raw)
        return Value.Measure(v = number, percent = percent)
    }

    override fun encode(value: Value, previousRaw: String?): String = keeping(value, previousRaw) {
        if (value is Value.Measure) formatNumber(value.v) + if (value.percent) "%" else "" else previousRaw.orEmpty()
    }
}

/**
 * Excluded areas: comma separated corner points, 4 per rectangle ("0x0,18x0,18x28,0x28"). Orca's "no area" is
 * "0x0" (a single point) or "": decodes to an empty list. A group that is not an axis aligned rectangle makes the
 * whole value Opaque (passes through).
 */
internal class AreaList(private val default: Value = Value.Rects(emptyList())) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        return parseRects(raw)?.let { Value.Rects(it) } ?: Value.Opaque(raw)
    }

    override fun encode(value: Value, previousRaw: String?): String = keeping(value, previousRaw) {
        if (value is Value.Rects) format(value.list) else previousRaw.orEmpty()
    }

    companion object {
        /** null = not a rectangle list. Empty list = "no area". */
        fun parseRects(raw: String): List<Rect>? {
            val text = raw.trim()
            if (text.isEmpty() || text == "0x0") return emptyList()
            val points = text.split(',').map { part ->
                val xy = part.trim().split('x')
                if (xy.size != 2) return null
                Pair(parseNumber(xy[0]) ?: return null, parseNumber(xy[1]) ?: return null)
            }
            if (points.size % 4 != 0) return null
            return points.chunked(4).map { (a, b, c, d) ->
                val rect = Rect(x = a.first, y = a.second, w = b.first - a.first, d = d.second - a.second)
                val ok = rect.w > 0 && rect.d > 0 && b.second == a.second && c.first == b.first &&
                    c.second == d.second && d.first == a.first
                if (!ok) return null
                rect
            }
        }

        fun format(rects: List<Rect>): String {
            if (rects.isEmpty()) return "0x0"
            return rects.joinToString(separator = ",") { r ->
                val x1 = formatNumber(r.x)
                val y1 = formatNumber(r.y)
                val x2 = formatNumber(r.x + r.w)
                val y2 = formatNumber(r.y + r.d)
                "${x1}x$y1,${x2}x$y1,${x2}x$y2,${x1}x$y2"
            }
        }
    }
}

/** Enum option id; an id outside [values] is Opaque (shown read-only, AC14), or with [lenient] a Choice shown as is that the user may replace by a listed one. */
internal class EnumPick(val values: Set<String>, private val default: Value, private val lenient: Boolean = false) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        return if (raw in values || lenient) Value.Choice(raw) else Value.Opaque(raw)
    }

    override fun encode(value: Value, previousRaw: String?): String = keeping(value, previousRaw) {
        (value as? Value.Choice)?.id ?: previousRaw.orEmpty()
    }
}

/** [inner] plus a sentinel number (e.g. -1) that the UI shows as grey "Auto"; storage is the inner format. */
internal class Auto(val sentinel: Double, val inner: Codec) : Codec {
    override fun decode(raw: String?): Value = inner.decode(raw)

    override fun encode(value: Value, previousRaw: String?): String = inner.encode(value = value, previousRaw = previousRaw)

    fun isAuto(value: Value): Boolean = value is Value.Num && value.v == sentinel

    fun autoValue(): Value = Value.Num(sentinel)
}

/** "#RRGGBB" or "#RRGGBBAA"; "" (no colour) is Text(""). Decoded upper case, so a value that differs only in case is no change (encode keeps the previous text); new values are upper case. */
internal class ColourHex(private val default: Value = Value.Text("")) : Codec {
    override fun decode(raw: String?): Value {
        if (raw == null) return default
        return if (raw.isEmpty()) Value.Text(raw) else if (isHex(raw)) Value.Text(raw.uppercase()) else Value.Opaque(raw)
    }

    override fun encode(value: Value, previousRaw: String?): String = keeping(value, previousRaw) {
        (value as? Value.Text)?.s?.uppercase() ?: previousRaw.orEmpty()
    }

    companion object {
        fun isHex(s: String): Boolean =
            (s.length == 7 || s.length == 9) && s[0] == '#' && s.drop(1).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
}
