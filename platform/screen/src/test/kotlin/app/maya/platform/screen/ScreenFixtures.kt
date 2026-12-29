package app.maya.platform.screen

import app.maya.contracts.A11yAction
import app.maya.contracts.Fingerprint
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType
import app.maya.screen.snapshot.ScreenInsets

internal object ScreenFixtures {
    const val PKG: String = "com.example.app"
    val NO_INSETS: ScreenInsets = ScreenInsets(left = 0, top = 0, right = 0, bottom = 0, density = 1f)

    fun flags(
        clickable: Boolean = false,
        longClickable: Boolean = false,
        editable: Boolean = false,
        scrollable: Boolean = false,
        checkable: Boolean = false,
        checked: Boolean = false,
        enabled: Boolean = true,
        selected: Boolean = false,
        focused: Boolean = false,
        focusable: Boolean = false,
        password: Boolean = false,
        visibleToUser: Boolean = true,
        showingHintText: Boolean = false,
    ): NodeFlags = NodeFlags(
        clickable = clickable,
        longClickable = longClickable,
        editable = editable,
        scrollable = scrollable,
        checkable = checkable,
        checked = checked,
        enabled = enabled,
        selected = selected,
        focused = focused,
        focusable = focusable,
        password = password,
        visibleToUser = visibleToUser,
        showingHintText = showingHintText,
    )

    fun node(
        key: Int,
        parent: Int? = null,
        windowId: Int = 1,
        pkg: String = PKG,
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        hint: String = "",
        stateDesc: String = "",
        bounds: Rect = Rect(0, 0, 100, 100),
        flags: NodeFlags = flags(),
        actions: Set<A11yAction> = emptySet(),
        drawOrder: Int = key,
        depth: Int = if (parent == null) 0 else 1,
    ): Node = Node(
        key = NodeKey(key),
        parent = parent?.let { NodeKey(it) },
        depth = depth,
        windowId = windowId,
        pkg = pkg,
        cls = cls,
        viewId = viewId,
        text = text,
        desc = desc,
        hint = hint,
        stateDesc = stateDesc,
        rawText = text,
        bounds = bounds,
        flags = flags,
        actions = actions,
        drawOrder = drawOrder,
    )

    fun applicationWindow(pkg: String = PKG, layer: Int = 1): WindowInfo =
        WindowInfo(1, WindowType.APPLICATION, pkg, null, layer, active = true, focused = true)

    fun snapshot(
        nodes: List<Node>,
        windows: List<WindowInfo> = listOf(applicationWindow()),
        fingerprint: Fingerprint = Fingerprint(PKG, null, emptyList(), 0L),
        masked: Boolean = false,
        seq: Long = 1,
    ): ScreenSnapshot = ScreenSnapshot(
        seq = seq,
        eventSeq = seq,
        capturedAtMs = 1_000L + seq,
        windows = windows,
        nodes = nodes,
        fingerprint = fingerprint,
        masked = masked,
    )

    fun rawNode(
        ordinal: Int,
        parentOrdinal: Int? = null,
        windowId: Int = 1,
        pkg: String = PKG,
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        hint: String = "",
        bounds: Rect = Rect(0, 0, 100, 100),
        flags: NodeFlags = flags(),
        actions: Set<A11yAction> = emptySet(),
        depth: Int = if (parentOrdinal == null) 0 else 1,
    ): RawNode = RawNode(
        ordinal = ordinal,
        windowId = windowId,
        parentOrdinal = parentOrdinal,
        depth = depth,
        pkg = pkg,
        cls = cls,
        viewId = viewId,
        text = text,
        desc = desc,
        hint = hint,
        stateDesc = "",
        bounds = bounds,
        flags = flags,
        actions = actions,
    )

    fun rawWindow(
        id: Int = 1,
        type: WindowType = WindowType.APPLICATION,
        pkg: String? = PKG,
        layer: Int = 1,
        title: String? = null,
    ): RawWindow = RawWindow(id, type, pkg, title, layer, active = true, focused = true)
}
