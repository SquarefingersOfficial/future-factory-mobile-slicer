package de.crysxd.pocketknife.settings.schema

/** Closed set of profile facts a [Condition] may ask for. */
internal enum class FactId { LibraryProfile, CustomProfile }

internal enum class ProfileSource { Library, Custom }

/**
 * What the profile layer knows besides the draft. [extra] holds keys of other kinds (printer keys such as
 * `nozzle_diameter` while editing a print profile) for `ratio_over` bases.
 */
internal data class ProfileFacts(
    val source: ProfileSource,
    val nozzleDiameter: Double?,
    val activePlate: String?,
    val extra: Map<String, String>,
)

/** Cross-field warning (AC6): message or null. */
internal fun interface Rule {
    fun check(r: DraftReader): String?
}

/** Small tree over keys of the resolved draft, evaluated on every edit. */
internal sealed interface Condition {
    fun eval(r: DraftReader): Boolean

    /** Raw string of [key] equals [raw] (missing key: false). */
    data class Eq(val key: String, val raw: String) : Condition {
        override fun eval(r: DraftReader): Boolean = r.raw(key) == raw
    }

    /** Numeric value of [key] (typed read, item 0 of vectors, "%" ignored) is greater than [n]; missing/nil: false. */
    data class Gt(val key: String, val n: Double) : Condition {
        override fun eval(r: DraftReader): Boolean = (r.number(key) ?: return false) > n
    }

    /** Numeric value of [key] is less than [n]; missing/nil: false. */
    data class Lt(val key: String, val n: Double) : Condition {
        override fun eval(r: DraftReader): Boolean = (r.number(key) ?: return false) < n
    }

    /** Raw string of [key] is one of [raws] (enum In; missing key: false). */
    data class OneOf(val key: String, val raws: Set<String>) : Condition {
        override fun eval(r: DraftReader): Boolean = r.raw(key) in raws
    }

    /** [key] is missing or an empty string. */
    data class Blank(val key: String) : Condition {
        override fun eval(r: DraftReader): Boolean = r.raw(key).isNullOrEmpty()
    }

    /** Value of a key of another kind (printer key while editing a print profile, `facts.extra`) equals [raw]. */
    data class ExtraEq(val key: String, val raw: String) : Condition {
        override fun eval(r: DraftReader): Boolean = r.facts.extra[key] == raw
    }

    /** Number of a key of another kind (`facts.extra`) is greater than [n]; missing: false. */
    data class ExtraGt(val key: String, val n: Double) : Condition {
        override fun eval(r: DraftReader): Boolean = (r.facts.extra[key]?.trim()?.removeSuffix("%")?.toDoubleOrNull() ?: return false) > n
    }

    data class Not(val inner: Condition) : Condition {
        override fun eval(r: DraftReader): Boolean = !inner.eval(r)
    }

    data class And(val all: List<Condition>) : Condition {
        override fun eval(r: DraftReader): Boolean = all.all { it.eval(r) }
    }

    data class Or(val any: List<Condition>) : Condition {
        override fun eval(r: DraftReader): Boolean = any.any { it.eval(r) }
    }

    data class Fact(val id: FactId) : Condition {
        override fun eval(r: DraftReader): Boolean = when (id) {
            FactId.LibraryProfile -> r.facts.source == ProfileSource.Library
            FactId.CustomProfile -> r.facts.source == ProfileSource.Custom
        }
    }
}
