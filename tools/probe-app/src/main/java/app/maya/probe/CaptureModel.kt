package app.maya.probe

/** Pure capture model and hand-written JSON encoder. No android imports so tests run on the JVM. */

data class ProbeRect(val l: Int, val t: Int, val r: Int, val b: Int)

enum class ProbeWindowType { APPLICATION, INPUT_METHOD, SYSTEM, ACCESSIBILITY_OVERLAY, SPLIT_DIVIDER, UNKNOWN }

data class ProbeWindowInfo(
    val id: Int,
    val type: ProbeWindowType,
    val pkg: String?,
    val title: String?,
    val layer: Int,
    val active: Boolean,
    val focused: Boolean,
)

enum class ProbeAction { CLICK, LONG_CLICK, SET_TEXT, PASTE, SCROLL_FORWARD, SCROLL_BACKWARD, FOCUS, IME_ENTER, EXPAND, COLLAPSE }

data class ProbeFlags(
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val enabled: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val focusable: Boolean,
    val password: Boolean,
    val visibleToUser: Boolean,
    val showingHintText: Boolean,
)

data class ProbeNode(
    val key: Int,
    val parent: Int?,
    val depth: Int,
    val windowId: Int,
    val pkg: String,
    val cls: String,
    val viewId: String?,
    val text: String,
    val desc: String,
    val hint: String,
    val stateDesc: String,
    val rawText: String,
    val bounds: ProbeRect,
    val flags: ProbeFlags,
    val actions: Set<ProbeAction>,
    val drawOrder: Int,
)

data class ProbeFingerprint(
    val pkg: String,
    val activityHint: String?,
    val markers: List<String>,
    val hash: Long,
)

data class ProbeSnapshot(
    val seq: Long,
    val eventSeq: Long,
    val capturedAtMs: Long,
    val windows: List<ProbeWindowInfo>,
    val nodes: List<ProbeNode>,
    val fingerprint: ProbeFingerprint,
    val masked: Boolean,
)

/**
 * Schema is the service dump format of `tools/fixtures/snapshot.py`: exact key names in the order
 * listed by the brief, BR-§5.1.
 * Fingerprint hash is FNV-1a 64-bit over the UTF-8 bytes of pkg + "\n" + (activityHint ?: "") +
 * "\n" + markers joined by "\n" (deterministic).
 */
object DumpJson {

    private const val FNV_OFFSET = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    private const val FNV_PRIME = 0x100000001b3L

    fun encode(s: ProbeSnapshot): String = buildString {
        append("{\"seq\":").append(s.seq)
        append(",\"eventSeq\":").append(s.eventSeq)
        append(",\"capturedAtMs\":").append(s.capturedAtMs)
        append(",\"windows\":[")
        s.windows.forEachIndexed { i, w ->
            if (i > 0) append(',')
            appendWindow(w)
        }
        append("],\"nodes\":[")
        s.nodes.forEachIndexed { i, n ->
            if (i > 0) append(',')
            appendNode(n)
        }
        append("],\"fingerprint\":")
        appendFingerprint(s.fingerprint)
        append(",\"masked\":").append(s.masked)
        append('}')
    }

    /**
     * FNV-1a 64-bit over pkg + "\n" + (activityHint ?: "") + "\n" + markers joined by "\n".
     * Documented above; deterministic for a given input.
     */
    fun encodeFingerprintHash(pkg: String, activityHint: String?, markers: List<String>): Long {
        val material = pkg + "\n" + (activityHint ?: "") + "\n" + markers.joinToString("\n")
        var hash = FNV_OFFSET
        for (byte in material.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFF)
            hash *= FNV_PRIME
        }
        return hash
    }

    private fun StringBuilder.appendWindow(w: ProbeWindowInfo) {
        append("{\"id\":").append(w.id)
        append(",\"type\":\"").append(w.type.name).append('"')
        append(",\"pkg\":")
        appendNullableString(w.pkg)
        append(",\"title\":")
        appendNullableString(w.title)
        append(",\"layer\":").append(w.layer)
        append(",\"active\":").append(w.active)
        append(",\"focused\":").append(w.focused)
        append('}')
    }

    private fun StringBuilder.appendNode(n: ProbeNode) {
        append("{\"key\":").append(n.key)
        append(",\"parent\":")
        if (n.parent == null) append("null") else append(n.parent)
        append(",\"depth\":").append(n.depth)
        append(",\"windowId\":").append(n.windowId)
        append(",\"pkg\":")
        appendString(n.pkg)
        append(",\"cls\":")
        appendString(n.cls)
        append(",\"viewId\":")
        appendNullableString(n.viewId)
        append(",\"text\":")
        appendString(n.text)
        append(",\"desc\":")
        appendString(n.desc)
        append(",\"hint\":")
        appendString(n.hint)
        append(",\"stateDesc\":")
        appendString(n.stateDesc)
        append(",\"rawText\":")
        appendString(n.rawText)
        append(",\"bounds\":{\"l\":").append(n.bounds.l)
            .append(",\"t\":").append(n.bounds.t)
            .append(",\"r\":").append(n.bounds.r)
            .append(",\"b\":").append(n.bounds.b).append('}')
        append(",\"flags\":")
        appendFlags(n.flags)
        append(",\"actions\":[")
        n.actions.forEachIndexed { i, a ->
            if (i > 0) append(',')
            append('"').append(a.name).append('"')
        }
        append("],\"drawOrder\":").append(n.drawOrder)
        append('}')
    }

    private fun StringBuilder.appendFlags(f: ProbeFlags) {
        append("{\"clickable\":").append(f.clickable)
        append(",\"longClickable\":").append(f.longClickable)
        append(",\"editable\":").append(f.editable)
        append(",\"scrollable\":").append(f.scrollable)
        append(",\"checkable\":").append(f.checkable)
        append(",\"checked\":").append(f.checked)
        append(",\"enabled\":").append(f.enabled)
        append(",\"selected\":").append(f.selected)
        append(",\"focused\":").append(f.focused)
        append(",\"focusable\":").append(f.focusable)
        append(",\"password\":").append(f.password)
        append(",\"visibleToUser\":").append(f.visibleToUser)
        append(",\"showingHintText\":").append(f.showingHintText)
        append('}')
    }

    private fun StringBuilder.appendFingerprint(fp: ProbeFingerprint) {
        append("{\"pkg\":")
        appendString(fp.pkg)
        append(",\"activityHint\":")
        appendNullableString(fp.activityHint)
        append(",\"markers\":[")
        fp.markers.forEachIndexed { i, m ->
            if (i > 0) append(',')
            appendString(m)
        }
        append("],\"hash\":").append(fp.hash)
        append('}')
    }

    private fun StringBuilder.appendNullableString(value: String?) {
        if (value == null) append("null") else appendString(value)
    }

    /** JSON string: quotes and backslash escaped, and every control char as \n \r \t \b \f or \uXXXX. */
    private fun StringBuilder.appendString(value: String) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch < ' ') append("\\u").append(hex4(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    private fun hex4(code: Int): String {
        val digits = "0123456789abcdef"
        return buildString {
            append(digits[(code shr 12) and 0xF])
            append(digits[(code shr 8) and 0xF])
            append(digits[(code shr 4) and 0xF])
            append(digits[code and 0xF])
        }
    }
}
