package app.maya.stubs.core

/**
 * A minimal JSON writer for event records, free of Android classes so it can be unit tested.
 * Maps become objects (insertion order kept), collections and arrays become arrays, numbers and
 * booleans stay literal, and anything else is written as its string form.
 */
object Json {
    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(value)
            is Int, is Long, is Short, is Byte -> sb.append(value)
            is Double -> if (value.isFinite()) sb.append(value) else quote(sb, value.toString())
            is Float -> if (value.isFinite()) sb.append(value) else quote(sb, value.toString())
            is Number -> sb.append(value)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    quote(sb, k.toString())
                    sb.append(':')
                    append(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> appendArray(sb, value.iterator())
            is Array<*> -> appendArray(sb, value.iterator())
            is IntArray -> appendArray(sb, value.iterator())
            is LongArray -> appendArray(sb, value.iterator())
            is BooleanArray -> appendArray(sb, value.iterator())
            is FloatArray -> appendArray(sb, value.iterator())
            is DoubleArray -> appendArray(sb, value.iterator())
            else -> quote(sb, value.toString())
        }
    }

    private fun appendArray(sb: StringBuilder, items: Iterator<*>) {
        sb.append('[')
        var first = true
        for (item in items) {
            if (!first) sb.append(',')
            first = false
            append(sb, item)
        }
        sb.append(']')
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                // U+2028 and U+2029 are valid JSON but break line-based readers and JavaScript.
                '\u2028', '\u2029' -> sb.append(String.format("\\u%04x", c.code))
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }
}
