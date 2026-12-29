package app.maya.screen.snapshot

import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import java.text.Normalizer

/**
 * Text normalisation for every selector, parser and readback. Base design §5.1.
 *
 * `rawText` on a node keeps the original characters and is display-only.
 */
object SnapshotNormaliser {
    /**
     * Normalises [value] per §5.1: NBSP and U+202F become a space, U+2010/U+2011 become "-",
     * U+A789 becomes ":", zero-width and tag characters are stripped, whitespace is trimmed and
     * collapsed. [stripVariationSelectors] strips U+FE0F (used when comparing emoji).
     */
    fun normalise(value: String, stripVariationSelectors: Boolean = false): String {
        val sb = StringBuilder(value.length)
        var pendingSpace = false
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            i += Character.charCount(cp)
            if (isStripped(cp, stripVariationSelectors)) continue
            val mapped = when (cp) {
                0x00A0, 0x202F -> ' '.code
                0x2010, 0x2011 -> '-'.code
                0xA789 -> ':'.code
                else -> cp
            }
            if (isSpace(mapped)) {
                if (sb.isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) sb.append(' ')
                pendingSpace = false
                sb.appendCodePoint(mapped)
            }
        }
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC).trim()
    }

    /** Returns the snapshot with every node's `text`, `desc` and `hint` normalised; `rawText` is kept. */
    fun normaliseSnapshot(snapshot: ScreenSnapshot): ScreenSnapshot =
        snapshot.copy(nodes = snapshot.nodes.map { normaliseNode(it) })

    private fun normaliseNode(node: Node): Node = node.copy(
        text = normalise(node.text),
        desc = normalise(node.desc),
        hint = normalise(node.hint),
    )

    private fun isSpace(cp: Int): Boolean = Character.isWhitespace(cp) || Character.isSpaceChar(cp)

    private fun isStripped(cp: Int, stripVariationSelectors: Boolean): Boolean =
        cp == 0x200B || cp == 0x200C || cp == 0x200E || cp == 0x200F || cp == 0xFEFF ||
            cp == 0x2064 || cp in 0xE0000..0xE007F ||
            (stripVariationSelectors && cp == 0xFE0F)
}
