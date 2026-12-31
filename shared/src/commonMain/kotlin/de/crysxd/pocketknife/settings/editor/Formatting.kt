package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.gcode.GcodeText
import de.crysxd.pocketknife.settings.schema.AreaList
import de.crysxd.pocketknife.settings.schema.Auto
import de.crysxd.pocketknife.settings.schema.Field
import de.crysxd.pocketknife.settings.schema.RectPart
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.formatNumber
import de.crysxd.pocketknife.settings.schema.innermost
import kotlin.math.pow
import kotlin.math.round

/** Display strings of the editor. Stored values always use '.', [separator] only shapes what the user sees. */
internal class Formatting(private val separator: Char) {
    /** Rounded to [decimals], trailing zeros trimmed ("0.20" -> "0.2", "250.0" -> "250"). */
    fun number(v: Double, decimals: Int): String {
        val factor = 10.0.pow(decimals)
        val text = formatNumber(round(v * factor) / factor)
        return if (separator == '.') text else text.replace('.', separator)
    }

    fun withUnit(text: String, unit: String): String = when {
        unit.isEmpty() -> text
        unit == "%" -> "$text%"
        else -> "$text $unit"
    }

    /** Unit shown next to a number row: "%" for percent measures. */
    fun unitOf(field: Field.Number, value: Value): String =
        if (value is Value.Measure && value.percent) "%" else field.unit.orEmpty()

    fun lineCount(text: String): Int = GcodeText.lineCount(text)

    /** Text of a value for prompts ("Library: 0.8 mm · Yours: 0.5 mm"): label, unit and codec aware. */
    fun describe(field: Field, value: Value): String {
        if (value is Value.Opaque) {
            val inner = field.codec?.innermost()
            return if (inner is RectPart || inner is AreaList) Strings.EDIT_CUSTOM_SHAPE else value.raw
        }
        return when (field) {
            is Field.Number -> {
                val n = when (value) {
                    is Value.Num -> value.v
                    is Value.Measure -> value.v
                    else -> return ""
                }
                if ((field.codec as? Auto)?.isAuto(value) == true) {
                    Strings.EDIT_AUTO
                } else {
                    withUnit(text = number(v = n, decimals = field.decimals), unit = unitOf(field = field, value = value))
                }
            }
            is Field.Toggle -> if ((value as? Value.Flag)?.on == true) Strings.EDIT_ON else Strings.EDIT_OFF
            is Field.Pick -> {
                val id = (value as? Value.Choice)?.id.orEmpty()
                field.options.firstOrNull { it.id == id }?.label ?: id
            }
            is Field.Areas -> areasSummary((value as? Value.Rects)?.list?.size ?: 0)
            is Field.Gcode -> Strings.editLines(lineCount((value as? Value.Text)?.s.orEmpty()))
            is Field.Text, is Field.Colour -> (value as? Value.Text)?.s.orEmpty()
            is Field.ReadOnly -> ""
        }
    }

    fun areasSummary(count: Int): String = if (count == 0) Strings.EDIT_NO_AREAS else Strings.editAreas(count)
}
