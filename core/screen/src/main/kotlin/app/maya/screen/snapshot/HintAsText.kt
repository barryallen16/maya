package app.maya.screen.snapshot

import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot

object HintAsText {
    fun isShowingHint(node: Node): Boolean {
        if (!node.flags.editable) return false
        if (node.flags.showingHintText) return true
        if (node.text.isEmpty() || node.hint.isEmpty()) return false
        return normalise(node.text) == normalise(node.hint)
    }

    fun apply(snapshot: ScreenSnapshot): ScreenSnapshot =
        snapshot.copy(nodes = snapshot.nodes.map { apply(it) })

    private fun apply(node: Node): Node {
        if (!isShowingHint(node) || node.text.isEmpty()) return node
        return node.copy(text = "", hint = node.hint.ifEmpty { node.text })
    }

    private fun normalise(value: String): String = SnapshotNormaliser.normalise(value)
}
