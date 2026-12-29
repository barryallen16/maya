package app.maya.screen.snapshot

import app.maya.contracts.A11yAction
import app.maya.contracts.Fingerprint
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType

/** Inline synthetic snapshot builders for the SCR7 snapshot helper tests. */
object SnapshotFixtures {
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

    fun node(
        key: Int,
        parent: Int? = null,
        windowId: Int = 0,
        pkg: String = "com.example",
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        hint: String = "",
        rawText: String = text,
        bounds: Rect = Rect(0, 0, 100, 100),
        flags: NodeFlags = baseFlags,
        actions: Set<A11yAction> = emptySet(),
        drawOrder: Int = key,
    ): Node = Node(
        key = NodeKey(key),
        parent = parent?.let { NodeKey(it) },
        depth = if (parent == null) 0 else 1,
        windowId = windowId,
        pkg = pkg,
        cls = cls,
        viewId = viewId,
        text = text,
        desc = desc,
        hint = hint,
        stateDesc = "",
        rawText = rawText,
        bounds = bounds,
        flags = flags,
        actions = actions,
        drawOrder = drawOrder,
    )

    fun window(
        id: Int = 0,
        type: WindowType = WindowType.APPLICATION,
        pkg: String? = "com.example",
        layer: Int = 0,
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
        windows: List<WindowInfo> = listOf(window()),
        seq: Long = 1L,
    ): ScreenSnapshot = ScreenSnapshot(
        seq = seq,
        eventSeq = 1L,
        capturedAtMs = 1_000L,
        windows = windows,
        nodes = nodes,
        fingerprint = Fingerprint(pkg = "com.example", activityHint = null, markers = emptyList(), hash = 0L),
        masked = false,
    )

    /** Full-screen 1080x2400 application window used by the occlusion fixtures. */
    fun screenNode(key: Int = 0, drawOrder: Int = 0): Node =
        node(key = key, drawOrder = drawOrder, bounds = Rect(0, 0, 1080, 2400))
}
