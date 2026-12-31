package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.schema.Auto
import de.crysxd.pocketknife.settings.schema.ColourHex
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.FloatOrPercent
import de.crysxd.pocketknife.settings.schema.Percent
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.innermost

internal sealed interface Checked {
    data class Ok(val value: Value) : Checked
    data class Bad(val error: String) : Checked
}

/** Range of a FloatOrPercent row while it shows percent (AC13). */
private const val PERCENT_MIN = 10.0
private const val PERCENT_MAX = 500.0

private val NUMBER_INPUT = Regex("-?(\\d+([.,]\\d*)?|[.,]\\d+)")

/** Parsing and range checks of typed input (all locale independent: ',' and '.' are accepted). */
internal class Validation(private val formatting: Formatting) {
    /** Locale independent number parse: "0,4" and "0.4" work, units, letters, exponents and empty text do not. */
    fun parse(text: String): Double? {
        val t = text.trim()
        if (!NUMBER_INPUT.matches(t)) return null
        return t.replace(',', '.').toDoubleOrNull()
    }

    /** Checks [text] typed into a Number row whose draft value is [current]. */
    fun number(field: Field.Number, text: String, current: Value): Checked {
        val n = parse(text) ?: return Checked.Bad(Strings.EDIT_ERR_NUMBER)
        val inner = field.codec.innermost()
        val value = when (inner) {
            is Percent -> Value.Measure(v = n, percent = true)
            is FloatOrPercent -> Value.Measure(v = n, percent = (current as? Value.Measure)?.percent == true)
            else -> Value.Num(n)
        }
        val auto = field.codec as? Auto
        if (auto != null && auto.isAuto(Value.Num(n))) return Checked.Ok(value) // the sentinel is never an error
        val percent = inner is FloatOrPercent && (value as Value.Measure).percent
        val min = if (percent) PERCENT_MIN else field.min
        val max = if (percent) PERCENT_MAX else field.max
        val unit = if (percent) "%" else field.unit.orEmpty()
        if (min != null && n < min) {
            return Checked.Bad(Strings.editMin(formatting.withUnit(text = formatting.number(v = min, decimals = field.decimals), unit = unit)))
        }
        if (max != null && n > max) {
            return Checked.Bad(Strings.editMax(formatting.withUnit(text = formatting.number(v = max, decimals = field.decimals), unit = unit)))
        }
        return Checked.Ok(value)
    }

    fun colour(text: String): Checked =
        if (ColourHex.isHex(text.trim())) Checked.Ok(Value.Text(text.trim().uppercase())) else Checked.Bad(Strings.EDIT_ERR_COLOUR)

    fun name(text: String): Checked = if (text.isBlank()) Checked.Bad(Strings.EDIT_ERR_NAME) else Checked.Ok(Value.Text(text))

    /** One area cell: x / y any number, width and depth above 0. Null = invalid. */
    fun areaCell(cell: AreaCell, text: String): Double? {
        val n = parse(text) ?: return null
        return if ((cell == AreaCell.W || cell == AreaCell.D) && n <= 0.0) null else n
    }

    fun areaCellError(cell: AreaCell, text: String): String =
        if (parse(text) == null) Strings.EDIT_ERR_NUMBER else Strings.EDIT_ERR_AREA_SIZE
}
