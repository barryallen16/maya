package app.maya.contracts

/** Opaque accessibility node key within one snapshot. Base design §5.1 (`NodeKey`). */
@JvmInline
value class NodeKey(val v: Int)

/** Screen rectangle in pixels; visible when `r > l && b > t`. Base design §5.1 (`Rect`). */
data class Rect(val l: Int, val t: Int, val r: Int, val b: Int) {
    /** Width in pixels; non-positive for an empty rectangle. Base design §5.1. */
    val width: Int get() = r - l

    /** Height in pixels; non-positive for an empty rectangle. Base design §5.1. */
    val height: Int get() = b - t

    /** True when `r > l && b > t`. Base design §5.1. */
    val isVisible: Boolean get() = r > l && b > t

    /** True when the point `(x, y)` lies inside the rectangle. Base design §5.1 gesture hazard check. */
    fun contains(x: Int, y: Int): Boolean = x >= l && x < r && y >= t && y < b

    /** True when both rectangles are visible and overlap. Base design §5.1 occlusion and hazard bounds. */
    fun intersects(other: Rect): Boolean =
        isVisible && other.isVisible && l < other.r && r > other.l && t < other.b && b > other.t
}

/** Accessibility flags of a node. Base design §5.1 (`NodeFlags`). */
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

/** Accessibility actions declared on a node. Base design §5.1 (`A11yAction`). */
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

/** Predicate over a fresh screen snapshot used by awaits and postconditions. Base design §5.1 (`ScreenPredicate`). */
fun interface ScreenPredicate {
    fun test(s: ScreenSnapshot): Boolean
}

/** Window type as reported by the accessibility service. Base design §5.1 (`WindowInfo.type`). */
enum class WindowType { APPLICATION, INPUT_METHOD, SYSTEM, ACCESSIBILITY_OVERLAY, SPLIT_DIVIDER, UNKNOWN }

/** One accessibility window in a snapshot. Base design §5.1 (`WindowInfo`). */
data class WindowInfo(
    val id: Int,
    val type: WindowType,
    val pkg: String?,
    val title: String?,
    val layer: Int,
    val active: Boolean,
    val focused: Boolean,
)

/** One captured accessibility node. Base design §5.1 (`Node`). */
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
    /** Display label: normalised text, else description, else hint. Base design §5.1 (`Node.label`). */
    val label: String get() = text.ifBlank { desc.ifBlank { hint } }
}

/** Structural screen fingerprint stable under text changes. Base design §5.1 (`Fingerprint`). */
data class Fingerprint(val pkg: String, val activityHint: String?, val markers: List<String>, val hash: Long)

/** Fresh all-window screen snapshot. Base design §5.1 (`ScreenSnapshot`). */
data class ScreenSnapshot(
    val seq: Long,
    val eventSeq: Long,
    val capturedAtMs: Long,
    val windows: List<WindowInfo>,
    val nodes: List<Node>,
    val fingerprint: Fingerprint,
    val masked: Boolean,
)

/** Global system actions allowed through the screen port. Base design §5.1 (`UiAction.Global`). */
enum class GlobalAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

/** Action performed by the screen port; `act` re-finds the node first. Base design §5.1 (`UiAction`). */
sealed interface UiAction {
    /** Tap a node through the tap chain. Base design §5.1. */
    data class Tap(val node: NodeKey) : UiAction

    /** Long-press a node for [ms] milliseconds. Base design §5.1. */
    data class LongPress(val node: NodeKey, val ms: Int) : UiAction

    /** Scroll a node or container in [forward] direction. Base design §5.1. */
    data class Scroll(val node: NodeKey?, val forward: Boolean) : UiAction

    /** Global system action. Base design §5.1. */
    data class Global(val g: GlobalAction) : UiAction

    /** Opens [uri] through the platform intent dispatch (`launch_link`, agent launch). Base design §5.2. */
    data class OpenUri(val uri: String) : UiAction

    /** Gesture tap at screen coordinates [x], [y]. Base design §5.1. */
    data class GestureTap(val x: Int, val y: Int) : UiAction
}

/** Why an action was not performed. Base design §5.1 (`ActResult.NotPerformed`). */
enum class ActFailure { STALE_NODE, NOT_FOUND, NO_ACTION, GESTURE_REJECTED, BLOCKED }

/** Result of ScreenPort.act. Base design §5.1 (`ActResult`). */
sealed interface ActResult {
    /** Action was performed. Base design §5.1. */
    data object Done : ActResult

    /** Action was refused or failed; [why] is one of the closed failure reasons. Base design §5.1. */
    data class NotPerformed(val why: ActFailure) : ActResult
}

/** Platform screen port: fresh all-window snapshots, fresh-node actions, event-driven waits and verified input. Base design §5.1. */
interface ScreenPort {
    /** Returns a fresh all-window snapshot. Base design §5.1 (`ScreenPort.snapshot`). */
    fun snapshot(ctx: TurnCtx): ScreenSnapshot

    /** Performs [a], re-finding the node first to reject stale keys. Base design §5.1 (`ScreenPort.act`). */
    fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult

    /** Waits for [p] on fresh snapshots up to [timeoutMs], or returns null. Base design §5.1 (`ScreenPort.await`). */
    fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot?

    /** Waits for the screen to settle, ignoring animation nodes. Base design §5.1 (`ScreenPort.settle`). */
    fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot

    /** Types [text] into [field] using [plan] strategies and verifies the result. Base design §5.1, §5.4. */
    fun type(
        field: NodeKey?,
        text: String,
        plan: List<InputStrategy>,
        basis: ScreenSnapshot,
        ctx: TurnCtx,
    ): TypeResult

    /** Captures a screenshot for declared-state vision only, or null. Base design §5.1, §8 PRIV-3. */
    fun screenshot(ctx: TurnCtx): ByteArray?
}
