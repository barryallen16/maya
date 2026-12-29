package app.maya.screen.state

import app.maya.contracts.Fingerprint
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType

/** Inline synthetic snapshot builders for the SCR2–3 state tests. */
object StateTestFixtures {
    val baseFlags = NodeFlags(
        clickable = false,
        longClickable = false,
        editable = false,
        scrollable = false,
        checkable = false,
        checked = false,
        enabled = true,
        selected = false,
        focused = false,
        focusable = false,
        password = false,
        visibleToUser = true,
        showingHintText = false,
    )

    /** Node bound to window [windowId]; [pkg] defaults to that window's package when [windowPkg] is set. */
    fun node(
        key: Int,
        parent: Int? = null,
        windowId: Int = 0,
        pkg: String = "com.example.app",
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        bounds: Rect = Rect(0, 0, 100, 100),
        flags: NodeFlags = baseFlags,
    ): Node = Node(
        key = NodeKey(key),
        parent = parent?.let { NodeKey(it) },
        depth = if (parent == null) 0 else 1,
        windowId = windowId,
        pkg = pkg,
        cls = cls,
        viewId = viewId?.let { if (it.contains(':')) it else "$pkg:id/$it" },
        text = text,
        desc = desc,
        hint = "",
        stateDesc = "",
        rawText = text,
        bounds = bounds,
        flags = flags,
        actions = emptySet(),
        drawOrder = key,
    )

    /** Node in a dedicated window whose package matches [pkg]; uses window id [windowId]. */
    fun windowNode(
        key: Int,
        pkg: String,
        windowId: Int = 0,
        parent: Int? = null,
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        flags: NodeFlags = baseFlags,
    ): Node = node(
        key = key,
        parent = parent,
        windowId = windowId,
        pkg = pkg,
        cls = cls,
        viewId = viewId,
        text = text,
        desc = desc,
        flags = flags,
    )

    fun window(
        id: Int = 0,
        type: WindowType = WindowType.APPLICATION,
        pkg: String? = "com.example.app",
        layer: Int = if (type == WindowType.SYSTEM) 10 else 0,
    ): WindowInfo = WindowInfo(
        id = id,
        type = type,
        pkg = pkg,
        title = null,
        layer = layer,
        active = true,
        focused = true,
    )

    fun snapshot(
        nodes: List<Node>,
        windows: List<WindowInfo> = listOf(window(id = 0)),
        pkg: String = windows.first().pkg ?: "com.example.app",
        activityHint: String? = null,
    ): ScreenSnapshot = ScreenSnapshot(
        seq = 1,
        eventSeq = 1,
        capturedAtMs = 1_000,
        windows = windows,
        nodes = nodes,
        fingerprint = Fingerprint(pkg, activityHint, emptyList(), 0L),
        masked = false,
    )

    fun snapshotInWindow(
        pkg: String,
        nodes: List<Node>,
        type: WindowType = WindowType.APPLICATION,
        layer: Int = 0,
    ): ScreenSnapshot = snapshot(
        nodes = nodes.map { it.copy(windowId = 0, pkg = pkg) },
        windows = listOf(window(id = 0, type = type, pkg = pkg, layer = layer)),
        pkg = pkg,
    )

    fun clickable(): NodeFlags = baseFlags.copy(clickable = true)

    fun checkedNode(checked: Boolean): NodeFlags = baseFlags.copy(checkable = true, checked = checked)
}
