package app.maya.probe

/** Minimal JSON writer for probe results: maps and lists drawn from enums, bools, ints, names and paths. */
internal object ProbeJson {

    fun str(value: String): String {
        val out = StringBuilder("\"")
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append("\\u").append(c.code.toString(16).padStart(4, '0')) else out.append(c)
            }
        }
        return out.append('"').toString()
    }

    fun arr(values: List<String>): String = values.joinToString(",", "[", "]") { str(it) }

    fun strList(values: List<String>): Raw = Raw(arr(values))

    /** Already-encoded JSON inserted verbatim (arrays/objects built from [obj]). */
    class Raw(val json: String)

    fun obj(vararg pairs: Pair<String, Any?>): String = pairs.joinToString(",", "{", "}") { (k, v) ->
        str(k) + ":" + valToJson(v)
    }

    private fun valToJson(v: Any?): String = when (v) {
        null -> "null"
        is Boolean, is Int, is Long -> v.toString()
        is String -> str(v)
        is Raw -> v.json
        else -> str(v.toString())
    }
}
