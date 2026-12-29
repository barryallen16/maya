package app.maya.platform.screen

import app.maya.contracts.A11yAction
import app.maya.contracts.NodeFlags
import app.maya.contracts.Rect
import app.maya.contracts.WindowType

/** One accessibility window before conversion to the contracts `WindowInfo`. Base design §5.1. */
data class RawWindow(
    val id: Int,
    val type: WindowType,
    val pkg: String?,
    val title: String?,
    val layer: Int,
    val active: Boolean,
    val focused: Boolean,
)

/**
 * One accessibility node flattened from a window tree in document order; [ordinal] indexes the
 * platform-side live node list so a contracts `NodeKey` can be mapped back to the live node.
 */
data class RawNode(
    val ordinal: Int,
    val windowId: Int,
    val parentOrdinal: Int?,
    val depth: Int,
    val pkg: String,
    val cls: String,
    val viewId: String?,
    val text: String,
    val desc: String,
    val hint: String,
    val stateDesc: String,
    val bounds: Rect,
    val flags: NodeFlags,
    val actions: Set<A11yAction>,
)
