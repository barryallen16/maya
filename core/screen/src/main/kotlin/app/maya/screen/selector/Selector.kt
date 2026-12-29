package app.maya.screen.selector

import app.maya.contracts.WindowType
import java.text.Normalizer

/** Parsed selector expression; [raw] keeps the original selector text for diagnostics. */
data class Selector(val raw: String, val expr: SelectorExpr)

sealed interface SelectorExpr

/** Whitespace-separated terms that must all match the same node. */
data class And(val terms: List<SelectorExpr>) : SelectorExpr

/** `A > B`: B matches the node and A matches its direct parent. */
data class Child(val parent: SelectorExpr, val child: SelectorExpr) : SelectorExpr

/** `A >> B`: B matches the node and A matches an ancestor within 64 parent hops. */
data class Descendant(val ancestor: SelectorExpr, val descendant: SelectorExpr) : SelectorExpr

sealed interface Atom : SelectorExpr

/** `@name` selector reference resolved by the caller. */
data class RefAtom(val name: String) : Atom

/** `id:<value>` or `id~:/regex/`; [value] is exact, [regex] matches after stripping `:id/`. */
data class IdAtom(val value: String?, val regex: Regex?) : Atom

enum class TextField { TEXT, DESC, LABEL }

/** `text:`/`text~:`/`desc:`/`desc~:`/`label:`/`label~:` compared on NFC-normalised values. */
data class TextAtom(
    val field: TextField,
    val text: String?,
    val regex: Regex?,
    val substring: Boolean,
) : Atom

/** `class:<name>` matches the simple or fully qualified [app.maya.contracts.Node.cls], case-insensitively. */
data class ClassAtom(val name: String) : Atom

/** `pkg:<name>` exact match against [app.maya.contracts.Node.pkg]. */
data class PkgAtom(val pkg: String) : Atom

/** `window:<type>` match against the node window's [app.maya.contracts.WindowInfo.type]. */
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

/** Boolean flag atom; bare `clickable` means true, `clickable:false` means false. */
data class FlagAtom(val flag: NodeFlag, val expected: Boolean) : Atom

/** `nth:<k>` (zero-based) or `last` ([index] null) in document order (`drawOrder`). */
data class NthAtom(val index: Int?) : Atom

/** `has:<expr>`: at least one strict descendant matches [expr]. */
data class HasAtom(val expr: SelectorExpr) : Atom

/** `within:@name`: descendant of, or bounds contained in, a node matching the reference. */
data class WithinAtom(val name: String) : Atom

/** `top<N`: node bounds top is less than [value]. */
data class TopLtAtom(val value: Int) : Atom

/** `bottom>N`: node bounds bottom is greater than [value]. */
data class BottomGtAtom(val value: Int) : Atom

/** `coversScreen>=x`: node area over screen area is at least [fraction] (0..1). */
data class CoversScreenGeAtom(val fraction: Double) : Atom

/**
 * Label/text normalisation applied before every comparison: Unicode NFC, NBSP/ narrow NBSP to
 * space, trim, and collapse internal whitespace. Same rule as base design §5.1.
 */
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
