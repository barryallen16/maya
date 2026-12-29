package app.maya.screen.selector

import app.maya.contracts.WindowType
import java.text.Normalizer

data class Selector(val raw: String, val expr: SelectorExpr)

sealed interface SelectorExpr

data class And(val terms: List<SelectorExpr>) : SelectorExpr

data class Child(val parent: SelectorExpr, val child: SelectorExpr) : SelectorExpr

data class Descendant(val ancestor: SelectorExpr, val descendant: SelectorExpr) : SelectorExpr

sealed interface Atom : SelectorExpr

data class RefAtom(val name: String) : Atom

data class IdAtom(val value: String?, val regex: Regex?) : Atom

enum class TextField { TEXT, DESC, LABEL }

data class TextAtom(
    val field: TextField,
    val text: String?,
    val regex: Regex?,
    val substring: Boolean,
) : Atom

data class ClassAtom(val name: String) : Atom

data class PkgAtom(val pkg: String) : Atom

data class WindowAtom(val type: WindowType) : Atom

enum class NodeFlag {
    CLICKABLE,
    LONG_CLICKABLE,
    EDITABLE,
    SCROLLABLE,
    CHECKABLE,
    CHECKED,
    ENABLED,
    SELECTED,
    FOCUSED,
    FOCUSABLE,
    PASSWORD,
    VISIBLE,
}

data class FlagAtom(val flag: NodeFlag, val expected: Boolean) : Atom

data class NthAtom(val index: Int?) : Atom

data class HasAtom(val expr: SelectorExpr) : Atom

data class WithinAtom(val name: String) : Atom

data class TopLtAtom(val value: Int) : Atom

data class BottomGtAtom(val value: Int) : Atom

data class CoversScreenGeAtom(val fraction: Double) : Atom

internal fun normalizeText(value: String): String {
    val nfc = Normalizer.normalize(value, Normalizer.Form.NFC)
    val sb = StringBuilder(nfc.length)
    var pendingSpace = false
    for (ch in nfc) {
        val c = if (ch == '\u00A0' || ch == '\u202F') ' ' else ch
        if (c.isWhitespace()) {
            if (sb.isNotEmpty()) pendingSpace = true
        } else {
            if (pendingSpace) sb.append(' ')
            pendingSpace = false
            sb.append(c)
        }
    }
    return sb.toString()
}
