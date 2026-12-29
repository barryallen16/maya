package app.maya.buildlogic.codegen

/** Minimal JSON tree used by the deterministic contract codegen. */
internal sealed interface CodegenJson {
    data class Obj(val values: Map<String, CodegenJson>) : CodegenJson
    data class Arr(val values: List<CodegenJson>) : CodegenJson
    data class Str(val value: String) : CodegenJson
    data class Num(val text: String) : CodegenJson
    data class Bool(val value: Boolean) : CodegenJson
    data object Null : CodegenJson
}

internal object CodegenJsonParser {
    fun parse(text: String): CodegenJson {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) parser.fail("trailing content")
        return value
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= text.length

        fun fail(message: String): Nothing = throw IllegalArgumentException("codegen JSON: $message at offset $index")

        fun skipWhitespace() {
            while (!atEnd() && text[index].isWhitespace()) index++
        }

        fun parseValue(): CodegenJson {
            skipWhitespace()
            if (atEnd()) fail("unexpected end of input")
            return when (val c = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> CodegenJson.Str(parseString())
                't' -> parseLiteral("true", CodegenJson.Bool(true))
                'f' -> parseLiteral("false", CodegenJson.Bool(false))
                'n' -> parseLiteral("null", CodegenJson.Null)
                '-', in '0'..'9' -> parseNumber()
                else -> fail("unexpected '$c'")
            }
        }

        private fun parseLiteral(literal: String, value: CodegenJson): CodegenJson {
            if (!text.startsWith(literal, index)) fail("expected $literal")
            index += literal.length
            return value
        }

        private fun parseObject(): CodegenJson.Obj {
            expect('{')
            skipWhitespace()
            val values = LinkedHashMap<String, CodegenJson>()
            if (peek() == '}') {
                index++
                return CodegenJson.Obj(values)
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail("expected object key")
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                if (values.containsKey(key)) fail("duplicate key '$key'")
                values[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return CodegenJson.Obj(values)
                    }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun parseArray(): CodegenJson.Arr {
            expect('[')
            skipWhitespace()
            val values = ArrayList<CodegenJson>()
            if (peek() == ']') {
                index++
                return CodegenJson.Arr(values)
            }
            while (true) {
                values += parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return CodegenJson.Arr(values)
                    }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (atEnd()) fail("unterminated string")
                when (val c = text[index++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (atEnd()) fail("unterminated escape")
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

        private fun parseNumber(): CodegenJson.Num {
            val start = index
            if (peek() == '-') index++
            if (atEnd()) fail("empty number")
            if (text[index] == '0') {
                index++
            } else if (text[index] in '1'..'9') {
                while (!atEnd() && text[index] in '0'..'9') index++
            } else {
                fail("bad number")
            }
            if (!atEnd() && text[index] == '.') {
                index++
                if (atEnd() || text[index] !in '0'..'9') fail("bad fraction")
                while (!atEnd() && text[index] in '0'..'9') index++
            }
            if (!atEnd() && (text[index] == 'e' || text[index] == 'E')) {
                index++
                if (!atEnd() && (text[index] == '+' || text[index] == '-')) index++
                if (atEnd() || text[index] !in '0'..'9') fail("bad exponent")
                while (!atEnd() && text[index] in '0'..'9') index++
            }
            return CodegenJson.Num(text.substring(start, index))
        }

        private fun peek(): Char = if (atEnd()) '\u0000' else text[index]

        private fun expect(c: Char) {
            if (atEnd() || text[index] != c) fail("expected '$c'")
            index++
        }
    }
}
