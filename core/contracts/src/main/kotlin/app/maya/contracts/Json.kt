package app.maya.contracts

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer

/**
 * Immutable hand-written JSON tree for `:core:*` modules, with no `org.json` dependency.
 * Base design §3.2 (`:core:contracts` JSON helper).
 */
sealed interface JsonValue {
    /** JSON object; entries are canonicalised by sorted key order. Base design §3.2. */
    data class Obj(val entries: Map<String, JsonValue>) : JsonValue

    /** JSON array; element order is preserved. Base design §3.2. */
    data class Arr(val items: List<JsonValue>) : JsonValue

    /** JSON string, NFC-normalised when canonicalised. Base design §3.2. */
    data class Str(val value: String) : JsonValue

    /** JSON integer kept at arbitrary precision. Base design §3.2. */
    data class IntNum(val value: BigInteger) : JsonValue

    /** JSON floating-point number serialised as shortest round-trip text. Base design §3.2. */
    data class FloatNum(val value: Double) : JsonValue

    /** JSON boolean. Base design §3.2. */
    data class Bool(val value: Boolean) : JsonValue

    /** JSON null. Base design §3.2. */
    data object Null : JsonValue

    companion object {
        fun obj(vararg entries: Pair<String, JsonValue>): Obj = Obj(linkedMapOf(*entries))
        fun arr(vararg items: JsonValue): Arr = Arr(items.toList())
        fun str(value: String): Str = Str(value)
        fun int(value: Long): IntNum = IntNum(BigInteger.valueOf(value))
        fun num(value: Double): FloatNum = FloatNum(value)
        fun bool(value: Boolean): Bool = Bool(value)
    }
}

/**
 * Strict JSON parser and canonical serialiser for core data. Base design §3.2.
 *
 * Canonical form: object keys sorted by Unicode code point, no insignificant whitespace,
 * strings and keys NFC-normalised, shortest round-trip numbers, integer literals kept exact.
 */
object Json {
    /** Parses a strict JSON document. Throws [IllegalArgumentException] on malformed input or duplicate keys. */
    fun parse(text: String): JsonValue = Parser(text).parseDocument()

    private class Parser(private val text: String) {
        private var index = 0

        fun parseDocument(): JsonValue {
            val value = parseValue()
            skipWhitespace()
            if (index != text.length) fail("trailing content")
            return value
        }

        private fun skipWhitespace() {
            while (index < text.length && text[index] in WHITESPACE) index++
        }

        private fun parseValue(): JsonValue {
            skipWhitespace()
            if (index >= text.length) fail("unexpected end of input")
            return when (val c = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.Str(parseString())
                't' -> parseLiteral("true", JsonValue.Bool(true))
                'f' -> parseLiteral("false", JsonValue.Bool(false))
                'n' -> parseLiteral("null", JsonValue.Null)
                '-', in '0'..'9' -> parseNumber()
                else -> fail("unexpected '$c'")
            }
        }

        private fun parseLiteral(literal: String, value: JsonValue): JsonValue {
            if (!text.startsWith(literal, index)) fail("expected $literal")
            index += literal.length
            return value
        }

        private fun parseObject(): JsonValue.Obj {
            expect('{')
            skipWhitespace()
            val entries = LinkedHashMap<String, JsonValue>()
            if (peek() == '}') {
                index++
                return JsonValue.Obj(entries)
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail("expected object key")
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                if (entries.containsKey(key)) fail("duplicate key '$key'")
                entries[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return JsonValue.Obj(entries)
                    }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun parseArray(): JsonValue.Arr {
            expect('[')
            skipWhitespace()
            val items = ArrayList<JsonValue>()
            if (peek() == ']') {
                index++
                return JsonValue.Arr(items)
            }
            while (true) {
                items += parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return JsonValue.Arr(items)
                    }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (index >= text.length) fail("unterminated string")
                when (val c = text[index++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= text.length) fail("unterminated escape")
                        when (val escape = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) fail("short unicode escape")
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16) ?: fail("bad unicode escape")
                                out.append(code.toChar())
                                index += 4
                            }
                            else -> fail("bad escape '\\$escape'")
                        }
                    }
                    else -> {
                        if (c < ' ') fail("control character in string")
                        out.append(c)
                    }
                }
            }
        }

        private fun parseNumber(): JsonValue {
            val start = index
            if (peek() == '-') index++
            if (index >= text.length) fail("invalid number")
            if (text[index] == '0') {
                index++
            } else if (text[index] in '1'..'9') {
                while (index < text.length && text[index] in '0'..'9') index++
            } else {
                fail("invalid number")
            }
            var floating = false
            if (index < text.length && text[index] == '.') {
                floating = true
                index++
                if (index >= text.length || text[index] !in '0'..'9') fail("invalid fraction")
                while (index < text.length && text[index] in '0'..'9') index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                floating = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                if (index >= text.length || text[index] !in '0'..'9') fail("invalid exponent")
                while (index < text.length && text[index] in '0'..'9') index++
            }
            val raw = text.substring(start, index)
            if (!floating) return JsonValue.IntNum(BigInteger(raw))
            val value = raw.toDoubleOrNull() ?: fail("invalid number '$raw'")
            if (!value.isFinite()) fail("number out of range '$raw'")
            return JsonValue.FloatNum(value)
        }

        private fun peek(): Char = if (index >= text.length) '\u0000' else text[index]

        private fun expect(c: Char) {
            if (index >= text.length || text[index] != c) fail("expected '$c'")
            index++
        }

        private fun fail(message: String): Nothing =
            throw IllegalArgumentException("invalid JSON: $message at offset $index")

        companion object {
            private val WHITESPACE = setOf(' ', '\t', '\n', '\r')
        }
    }
}

/**
 * Serialises this value to canonical JSON: sorted keys, no whitespace, NFC strings,
 * shortest round-trip floating numbers, exact integer literals. Base design §3.2 (`canonical()`).
 *
 * Number formatting follows ECMAScript/JCS shortest round-trip rules: plain decimal for
 * values in `[1e-6, 1e21)`, scientific `d[.ddd]e±n` outside, zero as `0`, integral floats
 * without `.0`. Integer literals are emitted as exact signed decimal.
 */
fun JsonValue.canonical(): String = CanonicalWriter().apply { write(this@canonical) }.result()

/** Parses [json] and returns its canonical form. Base design §3.2. */
fun canonical(json: String): String = Json.parse(json).canonical()

private class CanonicalWriter {
    private val out = StringBuilder()

    fun result(): String = out.toString()

    fun write(value: JsonValue) {
        when (value) {
            is JsonValue.Obj -> writeObj(value)
            is JsonValue.Arr -> writeArr(value)
            is JsonValue.Str -> out.append(quote(value.value))
            is JsonValue.IntNum -> out.append(value.value.toString())
            is JsonValue.FloatNum -> out.append(formatFloat(value.value))
            is JsonValue.Bool -> out.append(if (value.value) "true" else "false")
            JsonValue.Null -> out.append("null")
        }
    }

    private fun writeObj(value: JsonValue.Obj) {
        val entries = value.entries
            .map { (key, item) -> normalize(key) to item }
            .sortedWith(compareBy(CodePointOrder) { it.first })
        out.append('{')
        entries.forEachIndexed { index, (key, item) ->
            if (index > 0) out.append(',')
            out.append(quote(key))
            out.append(':')
            write(item)
        }
        out.append('}')
    }

    private fun writeArr(value: JsonValue.Arr) {
        out.append('[')
        value.items.forEachIndexed { index, item ->
            if (index > 0) out.append(',')
            write(item)
        }
        out.append(']')
    }

    private fun quote(raw: String): String {
        val normalized = normalize(raw)
        val quoted = StringBuilder(normalized.length + 2)
        quoted.append('"')
        for (ch in normalized) {
            when (ch) {
                '"' -> quoted.append("\\\"")
                '\\' -> quoted.append("\\\\")
                '\b' -> quoted.append("\\b")
                '\u000C' -> quoted.append("\\f")
                '\n' -> quoted.append("\\n")
                '\r' -> quoted.append("\\r")
                '\t' -> quoted.append("\\t")
                else ->
                    if (ch < ' ') quoted.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    else quoted.append(ch)
            }
        }
        quoted.append('"')
        return quoted.toString()
    }

    private fun normalize(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFC)

    private fun formatFloat(value: Double): String {
        if (!value.isFinite()) throw IllegalArgumentException("JSON cannot represent $value")
        if (value == 0.0) return "0"
        val negative = value < 0.0
        val magnitude = if (negative) -value else value
        val rounded = shortestDecimal(magnitude)
        val stripped = rounded.stripTrailingZeros()
        val digits = stripped.unscaledValue().abs().toString()
        val exponent10 = -stripped.scale()
        val digitCount = digits.length
        val pointPosition = exponent10 + digitCount
        val body = when {
            digitCount <= pointPosition && pointPosition <= 21 ->
                digits + "0".repeat(pointPosition - digitCount)
            pointPosition in 1..21 ->
                digits.substring(0, pointPosition) + "." + digits.substring(pointPosition)
            pointPosition in -5..0 ->
                "0." + "0".repeat(-pointPosition) + digits
            else -> {
                val mantissa = if (digitCount == 1) digits else digits[0] + "." + digits.substring(1)
                val exponent = pointPosition - 1
                mantissa + "e" + (if (exponent >= 0) "+" else "") + exponent
            }
        }
        return if (negative) "-$body" else body
    }

    private fun shortestDecimal(value: Double): BigDecimal {
        val exact = BigDecimal(value)
        for (precision in 1..17) {
            val candidate = exact.round(MathContext(precision, RoundingMode.HALF_EVEN))
            if (candidate.toDouble() == value) return candidate
        }
        return exact.round(MathContext(17, RoundingMode.HALF_EVEN))
    }

    private object CodePointOrder : Comparator<String> {
        override fun compare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a.codePointAt(i)
                val cb = b.codePointAt(j)
                if (ca != cb) return ca.compareTo(cb)
                i += Character.charCount(ca)
                j += Character.charCount(cb)
            }
            return when {
                i < a.length -> 1
                j < b.length -> -1
                else -> 0
            }
        }
    }
}
