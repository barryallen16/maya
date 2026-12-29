package app.maya.screen.selector

import app.maya.contracts.WindowType

/**
 * Parses the §2 selector grammar plus the §5.2 amendments.
 *
 * Syntax errors throw [IllegalArgumentException] carrying the full selector text and the reason.
 * Regex values are always compiled with [RegexOption.IGNORE_CASE]; see `TextAtom` and `IdAtom`
 * for comparison rules. Quoted values support `\"` and `\\`.
 */
object SelectorParser {
    fun parse(raw: String): Selector = Parser(raw).parse()
}

private sealed interface Value {
    data class Literal(val text: String) : Value
    data class RegexValue(val pattern: Regex) : Value
}

private val FLAG_KEYS = mapOf(
    "clickable" to NodeFlag.CLICKABLE,
    "longClickable" to NodeFlag.LONG_CLICKABLE,
    "editable" to NodeFlag.EDITABLE,
    "scrollable" to NodeFlag.SCROLLABLE,
    "checkable" to NodeFlag.CHECKABLE,
    "checked" to NodeFlag.CHECKED,
    "enabled" to NodeFlag.ENABLED,
    "selected" to NodeFlag.SELECTED,
    "focused" to NodeFlag.FOCUSED,
    "focusable" to NodeFlag.FOCUSABLE,
    "password" to NodeFlag.PASSWORD,
    "visible" to NodeFlag.VISIBLE,
)

private val TEXT_KEYS = mapOf(
    "text" to Triple(TextField.TEXT, false, false),
    "text~" to Triple(TextField.TEXT, false, true),
    "desc" to Triple(TextField.DESC, false, false),
    "desc~" to Triple(TextField.DESC, false, true),
    "label" to Triple(TextField.LABEL, false, false),
    "label~" to Triple(TextField.LABEL, false, true),
)

private class Parser(private val raw: String) {
    private var pos = 0

    fun parse(): Selector {
        skipWhitespace()
        if (pos >= raw.length) fail("empty selector")
        val expr = parseExpr()
        skipWhitespace()
        if (pos < raw.length) fail("unexpected '${raw[pos]}' at index $pos")
        return Selector(raw, expr)
    }

    private fun parseExpr(): SelectorExpr {
        var left = parseSegment()
        while (true) {
            skipWhitespace()
            if (pos >= raw.length || raw[pos] != '>') break
            if (pos + 1 < raw.length && raw[pos + 1] == '>') {
                pos += 2
                skipWhitespace()
                left = Descendant(left, parseSegment())
            } else {
                pos += 1
                skipWhitespace()
                left = Child(left, parseSegment())
            }
        }
        return left
    }

    private fun parseSegment(): SelectorExpr {
        val terms = mutableListOf<SelectorExpr>()
        while (true) {
            skipWhitespace()
            if (pos >= raw.length) break
            val c = raw[pos]
            if (c == '>' || c == ')') break
            terms += parseAtom()
        }
        if (terms.isEmpty()) fail("expected a selector term")
        return if (terms.size == 1) terms[0] else And(terms)
    }

    private fun parseAtom(): SelectorExpr {
        val start = pos
        if (raw[pos] == '@') {
            pos += 1
            val name = readName()
            if (name.isEmpty()) fail("empty selector reference")
            return RefAtom(name)
        }
        while (pos < raw.length && isKeyChar(raw[pos])) pos += 1
        val key = raw.substring(start, pos)
        if (key.isEmpty()) fail("unexpected '${raw[pos]}'")
        if (key == "top" && peek('<')) {
            pos += 1
            return TopLtAtom(readInt("top"))
        }
        if (key == "bottom" && peek('>')) {
            pos += 1
            return BottomGtAtom(readInt("bottom"))
        }
        if (key == "coversScreen") {
            if (raw.startsWith(">=", pos)) {
                pos += 2
                return CoversScreenGeAtom(readFraction("coversScreen"))
            }
            if (peek('\u2265')) {
                pos += 1
                return CoversScreenGeAtom(readFraction("coversScreen"))
            }
        }
        if (key == "has") {
            expect(':')
            if (peek('(')) {
                pos += 1
                val inner = parseExpr()
                skipWhitespace()
                expect(')')
                return HasAtom(inner)
            }
            return HasAtom(parseAtom())
        }
        if (key == "within") {
            expect(':')
            expect('@')
            val name = readName()
            if (name.isEmpty()) fail("within: expects @selector")
            return WithinAtom(name)
        }
        if (peek(':')) {
            pos += 1
            return atomWithValue(key, readValue())
        }
        if (key == "last") return NthAtom(null)
        val flag = FLAG_KEYS[key] ?: fail("unknown token '$key'")
        return FlagAtom(flag, true)
    }

    private fun atomWithValue(key: String, value: Value): SelectorExpr {
        val regex = (value as? Value.RegexValue)?.pattern
        val literal = (value as? Value.Literal)?.text
        TEXT_KEYS[key]?.let { (field, _, substring) ->
            return TextAtom(field, literal?.let(::normalizeText), regex, substring)
        }
        return when (key) {
            "id" -> IdAtom(literal, regex)
            "id~" -> IdAtom(null, regex ?: compileRegex(literal ?: fail("id~ expects a value")))
            "class" -> ClassAtom(literal ?: fail("class: expects a literal"))
            "pkg" -> PkgAtom(literal ?: fail("pkg: expects a literal"))
            "window" -> WindowAtom(parseWindowType(literal ?: fail("window: expects a type")))
            "nth" -> {
                val k = (literal ?: fail("nth: expects an index")).toIntOrNull()
                    ?: fail("nth: expects an integer")
                if (k < 0) fail("nth: index must be >= 0")
                NthAtom(k)
            }
            in FLAG_KEYS -> {
                val flag = FLAG_KEYS.getValue(key)
                FlagAtom(flag, parseBool(literal ?: fail("$key: expects true|false")))
            }
            else -> fail("unknown token '$key'")
        }
    }

    private fun readValue(): Value {
        if (pos >= raw.length) fail("missing value after ':'")
        return when (raw[pos]) {
            '"' -> Value.Literal(readQuoted())
            '/' -> Value.RegexValue(readRegex())
            else -> {
                val start = pos
                while (pos < raw.length && !isValueDelimiter(raw[pos])) pos += 1
                if (pos == start) fail("missing value after ':'")
                Value.Literal(raw.substring(start, pos))
            }
        }
    }

    private fun readQuoted(): String {
        pos += 1
        val sb = StringBuilder()
        while (pos < raw.length) {
            val c = raw[pos++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= raw.length) fail("unclosed escape")
                    when (val e = raw[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> fail("unsupported escape '\\$e'")
                    }
                }
                else -> sb.append(c)
            }
        }
        fail("unclosed quote")
    }

    private fun readRegex(): Regex {
        pos += 1
        val sb = StringBuilder()
        var closed = false
        while (pos < raw.length) {
            val c = raw[pos++]
            if (c == '/') {
                closed = true
                break
            }
            if (c == '\\') {
                if (pos >= raw.length) fail("unclosed regex")
                sb.append('\\').append(raw[pos++])
            } else {
                sb.append(c)
            }
        }
        if (!closed) fail("unclosed regex")
        return compileRegex(sb.toString())
    }

    private fun compileRegex(pattern: String): Regex =
        try {
            Regex(pattern, RegexOption.IGNORE_CASE)
        } catch (e: IllegalArgumentException) {
            fail("bad regex '$pattern': ${e.message}")
        }

    private fun parseBool(value: String): Boolean = when (value) {
        "true" -> true
        "false" -> false
        else -> fail("expected true|false, got '$value'")
    }

    private fun parseWindowType(value: String): WindowType =
        WindowType.values().firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: fail("unknown window type '$value'")

    private fun readInt(name: String): Int {
        val start = pos
        while (pos < raw.length && raw[pos].isDigit()) pos += 1
        val digits = raw.substring(start, pos)
        if (digits.isEmpty()) fail("$name expects an integer")
        return digits.toIntOrNull() ?: fail("$name value out of range")
    }

    private fun readFraction(name: String): Double {
        val start = pos
        while (pos < raw.length && (raw[pos].isDigit() || raw[pos] == '.')) pos += 1
        val number = raw.substring(start, pos)
        val fraction = number.toDoubleOrNull() ?: fail("$name expects a number")
        if (fraction < 0.0 || fraction > 1.0) fail("$name fraction must be in 0..1")
        return fraction
    }

    private fun readName(): String {
        val start = pos
        while (pos < raw.length && (raw[pos].isLetterOrDigit() || raw[pos] == '_' || raw[pos] == '-' || raw[pos] == '.')) {
            pos += 1
        }
        return raw.substring(start, pos)
    }

    private fun skipWhitespace() {
        while (pos < raw.length && raw[pos].isWhitespace()) pos += 1
    }

    private fun peek(c: Char): Boolean = pos < raw.length && raw[pos] == c

    private fun expect(c: Char) {
        if (!peek(c)) fail("expected '$c' at index $pos")
        pos += 1
    }

    private fun isKeyChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '~'

    private fun isValueDelimiter(c: Char): Boolean =
        c.isWhitespace() || c == '>' || c == ')' || c == '('

    private fun fail(reason: String): Nothing = throw IllegalArgumentException("selector '$raw': $reason")
}
