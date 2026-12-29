package app.maya.probe

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Maps real accessibility windows and node trees into a ProbeSnapshot (base design §5.1).
 * Iterates every window from `service.windows`, never only the active root; popups, sheets and
 * dialogs are separate roots. Keys are sequential across all windows; drawOrder is document order.
 */
object CaptureMapper {

    fun map(
        windows: List<AccessibilityWindowInfo>,
        seq: Long,
        eventSeq: Long,
        capturedAtMs: Long,
    ): ProbeSnapshot {
        val windowInfos = ArrayList<ProbeWindowInfo>(windows.size)
        val nodes = ArrayList<ProbeNode>()
        var drawOrder = 0

        for (window in windows) {
            val root = window.root
            val windowPkg = root?.packageName?.toString()
            val type = mapWindowType(window.type)
            windowInfos.add(
                ProbeWindowInfo(
                    id = window.id,
                    type = type,
                    pkg = windowPkg,
                    title = window.title?.toString(),
                    layer = window.layer,
                    active = window.isActive,
                    focused = window.isFocused,
                )
            )
            drawOrder = appendTree(root, window.id, windowPkg, nodes, drawOrder)
        }

        val masked = windowInfos.any { it.type == ProbeWindowType.APPLICATION && SensitivePackages.isMasked(it.pkg) }
        val kept = if (masked) emptyList() else prune(nodes)
        val fingerprint = fingerprint(windowInfos, kept)
        return ProbeSnapshot(
            seq = seq,
            eventSeq = eventSeq,
            capturedAtMs = capturedAtMs,
            windows = windowInfos,
            nodes = kept,
            fingerprint = fingerprint,
            masked = masked,
        )
    }

    private fun mapWindowType(type: Int): ProbeWindowType = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> ProbeWindowType.APPLICATION
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> ProbeWindowType.INPUT_METHOD
        AccessibilityWindowInfo.TYPE_SYSTEM -> ProbeWindowType.SYSTEM
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> ProbeWindowType.ACCESSIBILITY_OVERLAY
        // TYPE_SPLIT_DIVIDER is an @hide window type, so it only appears as a literal int.
        5 -> ProbeWindowType.SPLIT_DIVIDER
        else -> ProbeWindowType.UNKNOWN
    }

    /**
     * Depth-first traversal of one window root, iterative and cycle-safe via the ancestor path.
     * Returns the updated drawOrder; keys are assigned by the callback starting at the first key.
     */
    private fun appendTree(
        root: AccessibilityNodeInfo?,
        windowId: Int,
        windowPkg: String?,
        out: MutableList<ProbeNode>,
        drawOrder: Int,
    ): Int {
        if (root == null) return drawOrder
        val stack = ArrayDeque<Frame>()
        stack.addLast(Frame(root, null, 0, mutableListOf()))
        var order = drawOrder

        while (stack.isNotEmpty()) {
            val frame = stack.removeLast()
            val info = frame.node
            if (frame.ancestors.any { it === info }) continue
            val key = appendNode(out, frame, windowId, windowPkg, order)
            order += 1
            val path = ArrayList(frame.ancestors).apply { add(info) }
            val children = info.childCount
            for (i in 0 until children) {
                val child = info.getChild(i)
                if (child != null) {
                    stack.addLast(Frame(child, key, frame.depth + 1, path))
                }
            }
        }
        return order
    }

    private fun appendNode(
        out: MutableList<ProbeNode>,
        frame: Frame,
        windowId: Int,
        windowPkg: String?,
        drawOrder: Int,
    ): Int {
        val info = frame.node
        val key = out.size + 1
        val bounds = Rect()
        info.getBoundsInScreen(bounds)
        val rawText = info.text?.toString() ?: ""
        val hintText = info.hintText?.toString() ?: ""
        val stateDesc = info.stateDescription?.toString() ?: ""
        val showingHint = info.isShowingHintText ||
            (info.isEditable && rawText.isNotBlank() && rawText == hintText)

        val node = ProbeNode(
            key = key,
            parent = frame.parent,
            depth = frame.depth,
            windowId = windowId,
            pkg = info.packageName?.toString().orEmpty().ifBlank { windowPkg ?: "" },
            cls = info.className?.toString().orEmpty(),
            viewId = info.viewIdResourceName,
            text = if (showingHint) "" else rawText,
            desc = info.contentDescription?.toString() ?: "",
            hint = if (showingHint) rawText else hintText,
            stateDesc = stateDesc,
            rawText = rawText,
            bounds = ProbeRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
            flags = ProbeFlags(
                clickable = info.isClickable,
                longClickable = info.isLongClickable,
                editable = info.isEditable,
                scrollable = info.isScrollable,
                checkable = info.isCheckable,
                checked = info.isChecked,
                enabled = info.isEnabled,
                selected = info.isSelected,
                focused = info.isFocused,
                focusable = info.isFocusable,
                password = info.isPassword,
                visibleToUser = info.isVisibleToUser,
                showingHintText = showingHint,
            ),
            actions = mapActions(info),
            drawOrder = drawOrder,
        )
        out.add(node)
        return key
    }

    private fun mapActions(info: AccessibilityNodeInfo): Set<ProbeAction> {
        val mapped = LinkedHashSet<ProbeAction>()
        for (action in info.actionList) {
            when (action.id) {
                AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id -> mapped.add(ProbeAction.CLICK)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK.id -> mapped.add(ProbeAction.LONG_CLICK)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id -> mapped.add(ProbeAction.SET_TEXT)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_PASTE.id -> mapped.add(ProbeAction.PASTE)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.id -> mapped.add(ProbeAction.SCROLL_FORWARD)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.id -> mapped.add(ProbeAction.SCROLL_BACKWARD)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_FOCUS.id -> mapped.add(ProbeAction.FOCUS)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id -> mapped.add(ProbeAction.IME_ENTER)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND.id -> mapped.add(ProbeAction.EXPAND)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE.id -> mapped.add(ProbeAction.COLLAPSE)
            }
        }
        return mapped
    }

    /**
     * Keep a node when it has text, desc, viewId or any actionable flag, or when it has a kept
     * descendant. Zero-bounds nodes are kept when they pass the same test (bounds never prune).
     */
    private fun prune(nodes: List<ProbeNode>): List<ProbeNode> {
        val byKey = HashMap<Int, ProbeNode>(nodes.size)
        for (node in nodes) byKey[node.key] = node
        val keep = HashSet<Int>()
        for (node in nodes) {
            if (isInteresting(node)) {
                var current: ProbeNode? = node
                while (current != null && keep.add(current.key)) {
                    current = current.parent?.let { byKey[it] }
                }
            }
        }
        return nodes.filter { it.key in keep }
    }

    private fun isInteresting(node: ProbeNode): Boolean {
        if (node.text.isNotBlank() || node.desc.isNotBlank() || !node.viewId.isNullOrBlank()) return true
        val f = node.flags
        return f.clickable || f.longClickable || f.editable || f.scrollable ||
            f.checkable || f.focusable || f.focused
    }

    private fun fingerprint(windows: List<ProbeWindowInfo>, nodes: List<ProbeNode>): ProbeFingerprint {
        val activeApp = windows.firstOrNull { it.type == ProbeWindowType.APPLICATION && it.active }
        val focused = windows.firstOrNull { it.focused }
        val pkg = activeApp?.pkg
            ?: focused?.pkg
            ?: windows.firstOrNull()?.pkg
            ?: ""
        val activityHint = activeApp?.title?.takeIf { it.isNotBlank() }
        val markers = ArrayList<String>()
        for (node in nodes) {
            for (value in listOf(node.viewId, node.desc)) {
                if (!value.isNullOrBlank() && value !in markers) markers.add(value)
            }
        }
        return ProbeFingerprint(
            pkg = pkg,
            activityHint = activityHint,
            markers = markers,
            hash = DumpJson.encodeFingerprintHash(pkg, activityHint, markers),
        )
    }

    private class Frame(
        val node: AccessibilityNodeInfo,
        val parent: Int?,
        val depth: Int,
        val ancestors: List<AccessibilityNodeInfo>,
    )
}
