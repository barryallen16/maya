package app.maya.platform.screen

import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType

/** Contracts snapshot pieces plus the raw ordinal each `NodeKey` came from and the masked flag. */
data class MappedScreen(
    val windows: List<WindowInfo>,
    val nodes: List<Node>,
    val ordinalByKey: Map<NodeKey, Int>,
    val fingerprintPkg: String,
    val masked: Boolean,
)

/**
 * Pure mapping from a flattened accessibility tree to the contracts `WindowInfo` and `Node` model.
 * Base design §5.1: keep every node with text, desc, viewId, hint or an actionable flag plus its
 * ancestors; drop nothing else; masked packages return no nodes.
 */
object NodeMapper {
    private const val MAX_DEPTH = 64

    fun map(
        windows: List<RawWindow>,
        nodes: List<RawNode>,
        isSensitive: (String?) -> Boolean = SensitivePackages::isSensitive,
    ): MappedScreen {
        val sorted = windows.sortedBy { it.layer }
        val windowInfos = sorted.map {
            WindowInfo(it.id, it.type, it.pkg, it.title, it.layer, it.active, it.focused)
        }
        val fingerprintPkg = sorted.lastOrNull { it.type == WindowType.APPLICATION }?.pkg
            ?: sorted.lastOrNull()?.pkg
            ?: ""
        if (windowInfos.any { isSensitive(it.pkg) } || nodes.any { isSensitive(it.pkg) }) {
            return MappedScreen(windowInfos, emptyList(), emptyMap(), fingerprintPkg, masked = true)
        }

        val byOrdinal = nodes.associateBy { it.ordinal }
        val childrenByParent = nodes.groupBy { it.parentOrdinal }
        val kept = HashSet<Int>(nodes.size)
        for (raw in nodes) {
            if (keeps(raw, childrenByParent, kept)) kept += raw.ordinal
        }

        val keyByOrdinal = HashMap<Int, NodeKey>(nodes.size)
        val ordinalByKey = HashMap<NodeKey, Int>(nodes.size)
        val mapped = ArrayList<Node>(nodes.size)
        val drawByWindow = HashMap<Int, Int>()
        var nextKey = 1
        for (raw in nodes) {
            if (raw.ordinal !in kept) continue
            val key = NodeKey(nextKey++)
            keyByOrdinal[raw.ordinal] = key
            ordinalByKey[key] = raw.ordinal
            val drawOrder = drawByWindow.getOrDefault(raw.windowId, 0)
            drawByWindow[raw.windowId] = drawOrder + 1
            mapped += Node(
                key = key,
                parent = nearestKeptParent(raw.parentOrdinal, keyByOrdinal, byOrdinal),
                depth = raw.depth,
                windowId = raw.windowId,
                pkg = raw.pkg,
                cls = raw.cls,
                viewId = raw.viewId,
                text = raw.text,
                desc = raw.desc,
                hint = raw.hint,
                stateDesc = raw.stateDesc,
                rawText = raw.text,
                bounds = raw.bounds,
                flags = raw.flags,
                actions = raw.actions,
                drawOrder = drawOrder,
            )
        }
        return MappedScreen(windowInfos, mapped, ordinalByKey, fingerprintPkg, masked = false)
    }

    private fun keeps(raw: RawNode, childrenByParent: Map<Int?, List<RawNode>>, kept: MutableSet<Int>): Boolean {
        if (raw.ordinal in kept) return true
        if (qualifies(raw)) {
            kept += raw.ordinal
            return true
        }
        if (raw.depth >= MAX_DEPTH) return false
        val children = childrenByParent[raw.ordinal] ?: return false
        var keep = false
        for (child in children) {
            if (keeps(child, childrenByParent, kept)) keep = true
        }
        if (keep) kept += raw.ordinal
        return keep
    }

    private fun qualifies(raw: RawNode): Boolean =
        raw.text.isNotBlank() || raw.desc.isNotBlank() || !raw.viewId.isNullOrEmpty() ||
            raw.hint.isNotBlank() || actionable(raw.flags)

    private fun actionable(flags: NodeFlags): Boolean =
        flags.clickable || flags.longClickable || flags.editable || flags.scrollable || flags.checkable

    private fun nearestKeptParent(
        parentOrdinal: Int?,
        keyByOrdinal: Map<Int, NodeKey>,
        byOrdinal: Map<Int, RawNode>,
    ): NodeKey? {
        var current = parentOrdinal
        var hops = 0
        while (current != null && hops < MAX_DEPTH) {
            keyByOrdinal[current]?.let { return it }
            current = byOrdinal[current]?.parentOrdinal
            hops += 1
        }
        return null
    }
}
