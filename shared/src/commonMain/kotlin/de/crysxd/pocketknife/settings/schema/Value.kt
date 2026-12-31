package de.crysxd.pocketknife.settings.schema

/** Typed form of one Orca raw string, produced and consumed by a [Codec]. */
internal sealed interface Value {
    /** Number (Number rows, Auto sentinel is compared by the codec). */
    data class Num(val v: Double) : Value

    /** Percent / FloatOrPercent: [percent] tells whether [v] is "70%" (true) or "0.42" (false). */
    data class Measure(val v: Double, val percent: Boolean) : Value

    data class Flag(val on: Boolean) : Value

    /** Text, G-code, colour. */
    data class Text(val s: String) : Value

    /** Pick / enum option id. */
    data class Choice(val id: String) : Value

    /** AreaList. */
    data class Rects(val list: List<Rect>) : Value

    /** Undecodable ("Custom shape", unknown enum, "nil"): shown read-only, [raw] passes through unchanged. */
    data class Opaque(val raw: String) : Value
}

/** Axis aligned rectangle: origin ([x], [y]) = corner with the smallest coordinates, [w] wide, [d] deep. */
internal data class Rect(val x: Double, val y: Double, val w: Double, val d: Double)
