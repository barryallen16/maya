package app.maya.screen.snapshot

import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot

/**
 * Empty EditTexts report their hint as `text`. Base design §5.1: such a text moves into `hint`
 * and `text` becomes empty, so no selector, parser or readback compares a literal hint string.
 */
object HintAsText {
    /**
     * True when [node] is an editable field showing its hint: the `showingHintText` flag, or the
     * node's text equals its hint text (both normalised).
     */
    fun isShowingHint(node: Node): Boolean {
        if (!node.flags.editable) return false
        if (node.flags.showingHintText) return true
        if (node.text.isEmpty() || node.hint.isEmpty()) return false
        return normalise(node.text) == normalise(node.hint)
    }

    /** Returns the snapshot with hint-as-text run moved into `hint` and `text` left empty. */
    fun apply(snapshot: ScreenSnapshot): ScreenSnapshot =
        snapshot.copy(nodes = snapshot.nodes.map { apply(it) })

    private fun apply(node: Node): Node {
        if (!isShowingHint(node) || node.text.isEmpty()) return node
        return node.copy(text = "", hint = node.hint.ifEmpty { node.text })
    }

    private fun normalise(value: String): String = SnapshotNormaliser.normalise(value)
}
