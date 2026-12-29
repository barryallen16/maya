package app.maya.platform.screen

import app.maya.contracts.A11yAction
import app.maya.contracts.NodeFlags
import app.maya.contracts.Rect
import app.maya.contracts.WindowType

data class RawWindow(
    val id: Int,
    val type: WindowType,
    val pkg: String?,
    val title: String?,
    val layer: Int,
    val active: Boolean,
    val focused: Boolean,
)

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
