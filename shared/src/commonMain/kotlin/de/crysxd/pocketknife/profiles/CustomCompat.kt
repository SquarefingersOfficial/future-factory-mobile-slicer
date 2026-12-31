package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.profiles.library.ValueSerializer
import de.crysxd.pocketknife.settings.schema.OrcaKeys
import de.crysxd.pocketknife.settings.schema.OrcaType

/** The printer a profile is checked against: its own name, the library printer it is based on (Orca `inherits`, null for a custom printer) and its resolved config. */
internal class CompatPrinter(
    val name: String,
    val parentName: String?,
    val values: Map<String, String>,
)

/**
 * Compatibility of a user (custom) filament / print profile with a printer from the profile's own `compatible_printers` and
 * `compatible_printers_condition` (profiles.md AC "custom profiles honour compatibility"). Mirrors Orca's
 * `is_compatible_with_printer` (Preset.cpp 940-972):
 * 1. a profile with a `compatible_printers` list ignores the condition and is compatible when the list names the printer, or (user printer only) the
 *    library printer it inherits from; an empty list means "any printer" (the Orca empty-string element is skipped like the library build does);
 * 2. otherwise a non-empty `compatible_printers_condition` is evaluated against the printer's config (+ `printer_preset`, `num_extruders`); a
 *    condition that cannot be parsed or evaluated counts as compatible (Orca: "in case of an error, return compatible with everything");
 * 3. otherwise compatible.
 */
internal object CustomCompat {
    fun isCompatible(profile: Map<String, String>, printer: CompatPrinter): Boolean {
        val list = profile["compatible_printers"]?.let { ValueSerializer.unescapeStrings(it) }.orEmpty().filter { it.isNotEmpty() }
        if (list.isEmpty()) {
            val condition = profile["compatible_printers_condition"]?.let { ValueSerializer.unescapeString(it) }.orEmpty().trim()
            if (condition.isEmpty()) return true
            return try {
                ConditionEvaluator(printer).evaluate(condition)
            } catch (e: ConditionException) {
                true
            }
        }
        if (printer.name.isEmpty()) return true
        if (printer.name in list) return true
        val parent = printer.parentName
        return parent != null && parent in list
    }
}

internal class ConditionException(message: String) : Exception(message)

/**
 * The boolean subset of Orca's PlaceholderParser expression language (`evaluate_boolean_expression`): `or` / `||`, `and` / `&&`, `not` / `!`,
 * `== != <> < <= > >=`, `=~` / `!~` against a `/regex/` (whole string must match, `boost::regex_match`), `+ - * / %` on numbers, number / string /
 * `true` / `false` literals, config variables and `name[index]`. Both operands of a logical operator are always evaluated (Orca does not short
 * circuit), so an error anywhere is an error. Anything else (functions, `if`, macros) throws [ConditionException].
 */
internal class ConditionEvaluator(private val printer: CompatPrinter) {
    private sealed interface V {
        data class Num(val d: Double, val isInt: Boolean) : V
        data class Str(val s: String) : V
        data class Bool(val b: Boolean) : V
    }

    private sealed interface Tok {
        data class Num(val text: String) : Tok
        data class Str(val s: String) : Tok
        data class Word(val s: String) : Tok
        data class Regex(val pattern: String) : Tok
        data class Op(val s: String) : Tok
    }

    private var tokens: List<Tok> = emptyList()
    private var pos = 0

    fun evaluate(condition: String): Boolean {
        tokens = tokenize(condition)
        pos = 0
        val result = or()
        if (pos != tokens.size) throw ConditionException("trailing tokens")
        return (result as? V.Bool)?.b ?: throw ConditionException("not a boolean expression")
    }

    // ---- tokens ------------------------------------------------------------------------------------

    private fun tokenize(text: String): List<Tok> {
        val out = ArrayList<Tok>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || (c == '.' && text.getOrNull(i + 1)?.isDigit() == true) -> {
                    val start = i
                    while (i < text.length && (text[i].isDigit() || text[i] == '.')) i++
                    out += Tok.Num(text.substring(start, i))
                }
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                    out += Tok.Word(text.substring(start, i))
                }
                c == '"' || c == '\'' -> {
                    val sb = StringBuilder()
                    i++
                    while (i < text.length && text[i] != c) {
                        if (text[i] == '\\' && i + 1 < text.length) i++
                        sb.append(text[i])
                        i++
                    }
                    if (i >= text.length) throw ConditionException("unterminated string")
                    i++
                    out += Tok.Str(sb.toString())
                }
                else -> {
                    val two = text.substring(i, minOf(i + 2, text.length))
                    when {
                        two == "=~" || two == "!~" -> {
                            i += 2
                            out += Tok.Op(two)
                            // The regex literal follows: /pattern/ (a `\/` is an escaped slash that stays part of the pattern).
                            while (i < text.length && text[i].isWhitespace()) i++
                            if (text.getOrNull(i) != '/') throw ConditionException("regex expected")
                            val start = ++i
                            while (i < text.length && text[i] != '/') i += if (text[i] == '\\') 2 else 1
                            if (i >= text.length) throw ConditionException("unterminated regex")
                            out += Tok.Regex(text.substring(start, i))
                            i++
                        }
                        two in TWO_CHAR -> {
                            out += Tok.Op(two)
                            i += 2
                        }
                        c in "<>!+-*/%()[]" -> {
                            out += Tok.Op(c.toString())
                            i++
                        }
                        else -> throw ConditionException("unexpected character $c")
                    }
                }
            }
        }
        return out
    }

    private fun peek(): Tok? = tokens.getOrNull(pos)

    private fun acceptOp(vararg ops: String): String? {
        val t = peek()
        if (t is Tok.Op && t.s in ops) {
            pos++
            return t.s
        }
        return null
    }

    private fun acceptWord(vararg words: String): Boolean {
        val t = peek()
        if (t is Tok.Word && t.s in words) {
            pos++
            return true
        }
        return false
    }

    // ---- grammar -----------------------------------------------------------------------------------

    private fun or(): V {
        var lhs = and()
        while (acceptWord("or") || acceptOp("||") != null) lhs = logical(lhs, and(), isOr = true)
        return lhs
    }

    private fun and(): V {
        var lhs = equality()
        while (acceptWord("and") || acceptOp("&&") != null) lhs = logical(lhs, equality(), isOr = false)
        return lhs
    }

    private fun logical(lhs: V, rhs: V, isOr: Boolean): V {
        if (lhs !is V.Bool || rhs !is V.Bool) throw ConditionException("logical operation on non-boolean operands")
        return V.Bool(if (isOr) lhs.b || rhs.b else lhs.b && rhs.b)
    }

    private fun equality(): V {
        var lhs = relational()
        while (true) {
            val op = acceptOp("==", "!=", "<>") ?: return lhs
            lhs = V.Bool(compare(lhs, relational(), '=') == (op == "=="))
        }
    }

    private fun relational(): V {
        var lhs = regexMatch()
        while (true) {
            val op = acceptOp("<", "<=", ">", ">=") ?: return lhs
            val rhs = regexMatch()
            lhs = V.Bool(
                when (op) {
                    "<" -> compare(lhs, rhs, '<')
                    ">" -> compare(lhs, rhs, '>')
                    "<=" -> !compare(lhs, rhs, '>')
                    else -> !compare(lhs, rhs, '<')
                },
            )
        }
    }

    private fun regexMatch(): V {
        val lhs = additive()
        val op = acceptOp("=~", "!~") ?: return lhs
        val pattern = (peek() as? Tok.Regex)?.pattern ?: throw ConditionException("regex expected")
        pos++
        val subject = (lhs as? V.Str)?.s ?: throw ConditionException("left hand side of a regex match must be a string")
        val matched = try {
            Regex(pattern, setOf(RegexOption.DOT_MATCHES_ALL)).matches(subject)
        } catch (e: IllegalArgumentException) {
            throw ConditionException("bad regex")
        }
        return V.Bool(if (op == "=~") matched else !matched)
    }

    private fun additive(): V {
        var lhs = multiplicative()
        while (true) {
            val op = acceptOp("+", "-") ?: return lhs
            lhs = arithmetic(lhs, multiplicative(), op[0])
        }
    }

    private fun multiplicative(): V {
        var lhs = unary()
        while (true) {
            val op = acceptOp("*", "/", "%") ?: return lhs
            lhs = arithmetic(lhs, unary(), op[0])
        }
    }

    private fun unary(): V {
        if (acceptWord("not") || acceptOp("!") != null) {
            val v = unary() as? V.Bool ?: throw ConditionException("not on a non-boolean")
            return V.Bool(!v.b)
        }
        if (acceptOp("-") != null) {
            val v = unary() as? V.Num ?: throw ConditionException("minus on a non-number")
            return V.Num(-v.d, v.isInt)
        }
        if (acceptOp("+") != null) return unary() as? V.Num ?: throw ConditionException("plus on a non-number")
        return primary()
    }

    private fun primary(): V {
        when (val t = peek() ?: throw ConditionException("unexpected end")) {
            is Tok.Num -> {
                pos++
                val d = t.text.toDoubleOrNull() ?: throw ConditionException("bad number")
                return V.Num(d, isInt = '.' !in t.text)
            }
            is Tok.Str -> {
                pos++
                return V.Str(t.s)
            }
            is Tok.Op -> {
                if (t.s != "(") throw ConditionException("unexpected ${t.s}")
                pos++
                val v = or()
                if (acceptOp(")") == null) throw ConditionException("missing )")
                return v
            }
            is Tok.Word -> {
                pos++
                if (t.s == "true") return V.Bool(true)
                if (t.s == "false") return V.Bool(false)
                var index: Int? = null
                if (acceptOp("[") != null) {
                    val i = or() as? V.Num ?: throw ConditionException("index must be a number")
                    if (!i.isInt || acceptOp("]") == null) throw ConditionException("bad index")
                    index = i.d.toInt()
                }
                return variable(t.s, index)
            }
            is Tok.Regex -> throw ConditionException("unexpected regex")
        }
    }

    // ---- values ------------------------------------------------------------------------------------

    private fun variable(key: String, index: Int?): V {
        when (key) {
            "printer_preset" -> if (index == null) return V.Str(printer.name)
            "num_extruders" -> if (index == null) return V.Num(elements("nozzle_diameter", OrcaType.Floats).size.toDouble(), isInt = true)
        }
        val raw = printer.values[key] ?: throw ConditionException("unknown variable $key")
        val type = OrcaKeys.types[key] ?: throw ConditionException("unknown variable $key")
        val plural = type in PLURAL
        if (plural != (index != null)) throw ConditionException("variable $key needs ${if (plural) "an index" else "no index"}")
        val text = if (plural) elements(key, type).getOrNull(index!!) ?: throw ConditionException("index out of range") else raw
        return when (type) {
            OrcaType.Int, OrcaType.Ints -> V.Num(text.trim().toDoubleOrNull() ?: throw ConditionException("bad int"), isInt = true)
            OrcaType.Float, OrcaType.Floats, OrcaType.Percent, OrcaType.Percents ->
                V.Num(text.trim().removeSuffix("%").toDoubleOrNull() ?: throw ConditionException("bad number"), isInt = false)
            OrcaType.Bool, OrcaType.Bools -> V.Bool(text.trim() == "1" || text.trim() == "true")
            OrcaType.String -> V.Str(ValueSerializer.unescapeString(text) ?: throw ConditionException("bad string"))
            OrcaType.Strings, OrcaType.Enum, OrcaType.Enums -> V.Str(text)
            else -> throw ConditionException("variable $key has an unsupported type")
        }
    }

    private fun elements(key: String, type: OrcaType): List<String> {
        val raw = printer.values[key] ?: throw ConditionException("unknown variable $key")
        return if (type == OrcaType.Strings) ValueSerializer.unescapeStrings(raw) else if (raw.isEmpty()) emptyList() else raw.split(',')
    }

    private fun compare(lhs: V, rhs: V, op: Char): Boolean {
        if (lhs is V.Num && rhs is V.Num) {
            val useDouble = !lhs.isInt || !rhs.isInt
            return when (op) {
                '=' -> if (useDouble) kotlin.math.abs(lhs.d - rhs.d) < 1e-8 else lhs.d == rhs.d
                '<' -> lhs.d < rhs.d
                else -> lhs.d > rhs.d
            }
        }
        if (lhs is V.Bool && rhs is V.Bool) {
            if (op != '=') throw ConditionException("cannot compare booleans")
            return lhs.b == rhs.b
        }
        if (lhs is V.Str || rhs is V.Str) {
            val a = text(lhs)
            val b = text(rhs)
            return when (op) {
                '=' -> a == b
                '<' -> a < b
                else -> a > b
            }
        }
        throw ConditionException("cannot compare the types")
    }

    private fun text(v: V): String = when (v) {
        is V.Str -> v.s
        is V.Bool -> v.b.toString()
        is V.Num -> if (v.isInt) v.d.toLong().toString() else v.d.toString()
    }

    private fun arithmetic(lhs: V, rhs: V, op: Char): V {
        if (lhs !is V.Num || rhs !is V.Num) throw ConditionException("arithmetic on non-numbers")
        val isInt = lhs.isInt && rhs.isInt
        val d = when (op) {
            '+' -> lhs.d + rhs.d
            '-' -> lhs.d - rhs.d
            '*' -> lhs.d * rhs.d
            '/' -> if (rhs.d == 0.0) throw ConditionException("division by zero") else if (isInt) (lhs.d.toLong() / rhs.d.toLong()).toDouble() else lhs.d / rhs.d
            else -> if (rhs.d == 0.0 || !isInt) throw ConditionException("bad modulo") else (lhs.d.toLong() % rhs.d.toLong()).toDouble()
        }
        return V.Num(d, isInt)
    }

    private companion object {
        val TWO_CHAR = setOf("==", "!=", "<>", "<=", ">=", "&&", "||")
        val PLURAL = setOf(OrcaType.Floats, OrcaType.Ints, OrcaType.Bools, OrcaType.Enums, OrcaType.Strings, OrcaType.Percents)
    }
}
