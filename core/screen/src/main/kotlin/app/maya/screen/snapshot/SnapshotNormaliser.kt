package app.maya.screen.snapshot

import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import java.text.Normalizer

object SnapshotNormaliser {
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
