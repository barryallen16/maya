package app.maya.contracts

@JvmInline
value class NodeKey(val v: Int)

data class Rect(val l: Int, val t: Int, val r: Int, val b: Int) {
    val width: Int get() = r - l

    val height: Int get() = b - t

    val isVisible: Boolean get() = r > l && b > t

    fun contains(x: Int, y: Int): Boolean = x >= l && x < r && y >= t && y < b

    fun intersects(other: Rect): Boolean =
        isVisible && other.isVisible && l < other.r && r > other.l && t < other.b && b > other.t
}

data class NodeFlags(
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val enabled: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val focusable: Boolean,
    val password: Boolean,
    val visibleToUser: Boolean,
    val showingHintText: Boolean,
)

enum class A11yAction {
    CLICK,
    LONG_CLICK,
    SET_TEXT,
    PASTE,
    SCROLL_FORWARD,
    SCROLL_BACKWARD,
    FOCUS,
    IME_ENTER,
    EXPAND,
    COLLAPSE,
}

fun interface ScreenPredicate {
    fun test(s: ScreenSnapshot): Boolean
}

enum class WindowType { APPLICATION, INPUT_METHOD, SYSTEM, ACCESSIBILITY_OVERLAY, SPLIT_DIVIDER, UNKNOWN }

data class WindowInfo(
    val id: Int,
    val type: WindowType,
    val pkg: String?,
    val title: String?,
    val layer: Int,
    val active: Boolean,
    val focused: Boolean,
)

data class Node(
    val key: NodeKey,
    val parent: NodeKey?,
    val depth: Int,
    val windowId: Int,
    val pkg: String,
    val cls: String,
    val viewId: String?,
    val text: String,
    val desc: String,
    val hint: String,
    val stateDesc: String,
    val rawText: String,
    val bounds: Rect,
    val flags: NodeFlags,
    val actions: Set<A11yAction>,
    val drawOrder: Int,
) {
    val label: String get() = text.ifBlank { desc.ifBlank { hint } }
}

data class Fingerprint(val pkg: String, val activityHint: String?, val markers: List<String>, val hash: Long)

data class ScreenSnapshot(
    val seq: Long,
    val eventSeq: Long,
    val capturedAtMs: Long,
    val windows: List<WindowInfo>,
    val nodes: List<Node>,
    val fingerprint: Fingerprint,
    val masked: Boolean,
)

enum class GlobalAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

sealed interface UiAction {
    data class Tap(val node: NodeKey) : UiAction

    data class LongPress(val node: NodeKey, val ms: Int) : UiAction

    data class Scroll(val node: NodeKey?, val forward: Boolean) : UiAction

    data class Global(val g: GlobalAction) : UiAction

    data class OpenUri(val uri: String) : UiAction

    data class GestureTap(val x: Int, val y: Int) : UiAction
}

enum class ActFailure { STALE_NODE, NOT_FOUND, NO_ACTION, GESTURE_REJECTED, BLOCKED }

sealed interface ActResult {
    data object Done : ActResult

    data class NotPerformed(val why: ActFailure) : ActResult
}

interface ScreenPort {
    fun snapshot(ctx: TurnCtx): ScreenSnapshot

    fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult

    fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot?

    fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot

    fun type(
        field: NodeKey?,
        text: String,
        plan: List<InputStrategy>,
        basis: ScreenSnapshot,
        ctx: TurnCtx,
    ): TypeResult

    fun screenshot(ctx: TurnCtx): ByteArray?
}
