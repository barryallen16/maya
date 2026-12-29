package app.maya.platform.screen

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect as AndroidRect
import android.net.Uri
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.maya.contracts.A11yAction
import app.maya.contracts.ActFailure
import app.maya.contracts.ActResult
import app.maya.contracts.Fingerprint
import app.maya.contracts.GlobalAction
import app.maya.contracts.InputStrategy
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenPredicate
import app.maya.contracts.ScreenPort
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.contracts.WindowType
import app.maya.screen.snapshot.ScreenInsets
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.FingerprintHasher
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Android `ScreenPort` over an `AccessibilityService`. Base design §5.1: fresh all-window snapshots
 * with SCR7 helpers applied, fresh-node actions through the tap chain, verified text input and a
 * declared-state screenshot. Unverified platform work: device probes for the tap chain, masking
 * list and screenshot path are still needed.
 */
class AndroidScreenPort(
    private val context: Context,
    private val serviceProvider: () -> AccessibilityService?,
) : ScreenPort {
    private val seq = AtomicLong(0)
    private val screenshotExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "maya-screen-screenshot").apply { isDaemon = true }
    }

    // shortcut: there is no window-change listener yet, so eventSeq mirrors seq and waits poll;
    // upgrade when the AccessibilityService event hooks are wired.
    override fun snapshot(ctx: TurnCtx): ScreenSnapshot = capture(ctx).snapshot

    override fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult {
        if (ctx.cancel.isCancelled) return ActResult.NotPerformed(ActFailure.BLOCKED)
        return when (a) {
            is UiAction.Global -> {
                val service = serviceProvider() ?: return ActResult.NotPerformed(ActFailure.BLOCKED)
                global(service, a.g)
            }
            is UiAction.OpenUri -> openUri(a.uri)
            is UiAction.GestureTap -> {
                val capture = capture(ctx)
                val service = capture.service ?: return ActResult.NotPerformed(ActFailure.BLOCKED)
                if (GesturePolicy.rejects(capture.snapshot, a.x, a.y)) {
                    return ActResult.NotPerformed(ActFailure.GESTURE_REJECTED)
                }
                if (dispatchGesture(service, a.x, a.y, ActionPlanner.TAP_DURATION_MS)) ActResult.Done
                else ActResult.NotPerformed(ActFailure.GESTURE_REJECTED)
            }
            is UiAction.Tap -> nodeAction(basis, ctx, a.node) { snapshot, key, insets ->
                if (key == null) ActionPlan.NotActionable else ActionPlanner.tap(snapshot, key, insets)
            }
            is UiAction.LongPress -> nodeAction(basis, ctx, a.node) { snapshot, key, _ ->
                if (key == null) ActionPlan.NotActionable else ActionPlanner.longPress(snapshot, key, a.ms)
            }
            is UiAction.Scroll -> nodeAction(basis, ctx, a.node) { snapshot, key, insets ->
                ActionPlanner.scroll(snapshot, key, a.forward, insets)
            }
        }
    }

    override fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot? {
        val deadline = ctx.clock.elapsedMs() + timeoutMs.coerceAtLeast(0)
        while (true) {
            if (ctx.cancel.isCancelled) return null
            val snap = snapshot(ctx)
            if (p.test(snap)) return snap
            if (ctx.clock.elapsedMs() >= deadline) return null
            sleep(POLL_INTERVAL_MS)
        }
    }

    override fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot {
        val deadline = ctx.clock.elapsedMs() + maxMs.coerceAtLeast(0)
        var last = snapshot(ctx)
        var lastHash = last.fingerprint.hash
        var stableSince = ctx.clock.elapsedMs()
        while (true) {
            if (ctx.cancel.isCancelled) return last
            if (ctx.clock.elapsedMs() >= deadline) return last
            sleep(POLL_INTERVAL_MS)
            val fresh = snapshot(ctx)
            val hash = fresh.fingerprint.hash
            if (hash != lastHash) {
                lastHash = hash
                stableSince = ctx.clock.elapsedMs()
            }
            last = fresh
            if (ctx.clock.elapsedMs() - stableSince >= quietMs.coerceAtLeast(0)) return last
        }
    }

    override fun type(
        field: NodeKey?,
        text: String,
        plan: List<InputStrategy>,
        basis: ScreenSnapshot,
        ctx: TurnCtx,
    ): TypeResult {
        val tried = ArrayList<InputStrategy>()
        if (ctx.cancel.isCancelled) return TypeResult.Failed(tried)
        val capture = capture(ctx)
        if (capture.snapshot.masked) return TypeResult.Failed(tried)
        val target = resolveField(basis, capture, field) ?: return TypeResult.Failed(tried)
        for (strategy in plan) {
            if (strategy == InputStrategy.SET_TEXT || strategy == InputStrategy.FOCUS_SET_TEXT) {
                tried += strategy
                val focusFirst = strategy == InputStrategy.FOCUS_SET_TEXT
                if (setText(capture, target, text, focusFirst)) return TypeResult.Typed(strategy)
            }
            // shortcut: A11Y_IME (33+ editor), PASTE, IME_WINDOW_KEYS and MAYA_IME stay unimplemented
            // until their device probes pass; upgrade when PR-2 reports the mechanisms.
        }
        return TypeResult.Failed(tried)
    }

    override fun screenshot(ctx: TurnCtx): ByteArray? {
        if (ctx.cancel.isCancelled) return null
        if (snapshot(ctx).masked) return null
        val service = serviceProvider() ?: return null
        return captureScreenshot(service, ctx)
    }

    private fun nodeAction(
        basis: ScreenSnapshot,
        ctx: TurnCtx,
        key: NodeKey?,
        plan: (ScreenSnapshot, NodeKey?, ScreenInsets) -> ActionPlan,
    ): ActResult {
        val basisNode = if (key != null) {
            basis.nodes.firstOrNull { it.key == key } ?: return ActResult.NotPerformed(ActFailure.NOT_FOUND)
        } else {
            null
        }
        val capture = capture(ctx)
        if (capture.snapshot.masked) return ActResult.NotPerformed(ActFailure.BLOCKED)
        val service = capture.service ?: return ActResult.NotPerformed(ActFailure.BLOCKED)
        val freshKey: NodeKey? = if (basisNode != null) {
            NodeRefinder.find(basis, basisNode, capture.snapshot)?.key
                ?: return ActResult.NotPerformed(ActFailure.STALE_NODE)
        } else {
            null
        }
        return execute(plan(capture.snapshot, freshKey, insets()), capture, service)
    }

    private fun execute(plan: ActionPlan, capture: Capture, service: AccessibilityService): ActResult {
        when (plan) {
            is ActionPlan.NotActionable -> return ActResult.NotPerformed(ActFailure.NO_ACTION)
            is ActionPlan.NodeAction -> {
                val live = capture.live[plan.key] ?: return ActResult.NotPerformed(ActFailure.STALE_NODE)
                if (live.performAction(actionId(plan.action))) return ActResult.Done
                // The node refused a press action (e.g. PR-1 clickable=false rows); fall back to a gesture.
                if (plan.action != A11yAction.CLICK && plan.action != A11yAction.LONG_CLICK) {
                    return ActResult.NotPerformed(ActFailure.NO_ACTION)
                }
                val node = capture.snapshot.nodes.firstOrNull { it.key == plan.key }
                    ?: return ActResult.NotPerformed(ActFailure.NO_ACTION)
                val point = GesturePolicy.tapPoint(capture.snapshot, node)
                    ?: return ActResult.NotPerformed(ActFailure.NO_ACTION)
                return if (dispatchGesture(service, point.x, point.y, plan.durationMs)) ActResult.Done
                else ActResult.NotPerformed(ActFailure.NO_ACTION)
            }
            is ActionPlan.Gesture ->
                return if (dispatchGesture(service, plan.x, plan.y, plan.durationMs)) ActResult.Done
                else ActResult.NotPerformed(ActFailure.NO_ACTION)
        }
    }

    private fun global(service: AccessibilityService, g: GlobalAction): ActResult {
        val ok = service.performGlobalAction(ActionPlanner.globalConstant(g))
        return if (ok) ActResult.Done else ActResult.NotPerformed(ActFailure.NO_ACTION)
    }

    private fun openUri(uri: String): ActResult {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            ActResult.Done
        } catch (e: ActivityNotFoundException) {
            ActResult.NotPerformed(ActFailure.NO_ACTION)
        } catch (e: SecurityException) {
            ActResult.NotPerformed(ActFailure.BLOCKED)
        }
    }

    private fun dispatchGesture(service: AccessibilityService, x: Int, y: Int, durationMs: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.toLong().coerceAtLeast(1L))
        return service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun resolveField(basis: ScreenSnapshot, capture: Capture, field: NodeKey?): Node? {
        val fresh = capture.snapshot.nodes
        if (field != null) {
            val old = basis.nodes.firstOrNull { it.key == field } ?: return null
            val node = NodeRefinder.find(basis, old, capture.snapshot) ?: return null
            return node.takeIf { it.flags.editable && it.key in capture.live }
        }
        val editable = fresh.filter { it.flags.editable && it.key in capture.live }
        return editable.firstOrNull { it.flags.focused } ?: editable.singleOrNull()
    }

    private fun setText(capture: Capture, node: Node, text: String, focusFirst: Boolean): Boolean {
        val live = capture.live[node.key] ?: return false
        if (focusFirst) live.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (!live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        live.refresh()
        val readBack = live.text?.toString().orEmpty()
        return SnapshotNormaliser.normalise(readBack) == SnapshotNormaliser.normalise(text)
    }

    private fun captureScreenshot(service: AccessibilityService, ctx: TurnCtx): ByteArray? {
        val result = AtomicReference<ByteArray?>(null)
        val latch = CountDownLatch(1)
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                var hardware: Bitmap? = null
                var software: Bitmap? = null
                try {
                    val buffer = screenshot.hardwareBuffer
                    hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                    software = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                    val out = ByteArrayOutputStream()
                    if (software != null && software.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                        result.set(out.toByteArray())
                    }
                    buffer.close()
                } finally {
                    software?.recycle()
                    hardware?.recycle()
                    latch.countDown()
                }
            }

            override fun onFailure(errorCode: Int) {
                latch.countDown()
            }
        }
        service.takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, callback)
        val deadline = ctx.clock.elapsedMs() + SCREENSHOT_TIMEOUT_MS
        while (ctx.clock.elapsedMs() < deadline) {
            if (ctx.cancel.isCancelled) return null
            if (latch.await(POLL_INTERVAL_MS, TimeUnit.MILLISECONDS)) break
        }
        return if (ctx.cancel.isCancelled) null else result.get()
    }

    private fun insets(): ScreenInsets {
        val res = context.resources
        // shortcut: system-bar insets come from the framework dimen resources until a real
        // WindowInsets source is available; upgrade when the window-insets probe lands.
        return ScreenInsets(
            left = 0,
            top = dimenPx(res, "status_bar_height"),
            right = 0,
            bottom = dimenPx(res, "navigation_bar_height"),
            density = res.displayMetrics.density,
        )
    }

    private fun dimenPx(res: android.content.res.Resources, name: String): Int {
        val id = res.getIdentifier(name, "dimen", "android")
        return if (id > 0) res.getDimensionPixelSize(id) else 0
    }

    private fun actionId(action: A11yAction): Int = when (action) {
        A11yAction.CLICK -> AccessibilityNodeInfo.ACTION_CLICK
        A11yAction.LONG_CLICK -> AccessibilityNodeInfo.ACTION_LONG_CLICK
        A11yAction.SET_TEXT -> AccessibilityNodeInfo.ACTION_SET_TEXT
        A11yAction.PASTE -> AccessibilityNodeInfo.ACTION_PASTE
        A11yAction.SCROLL_FORWARD -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        A11yAction.SCROLL_BACKWARD -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        A11yAction.FOCUS -> AccessibilityNodeInfo.ACTION_FOCUS
        A11yAction.EXPAND -> AccessibilityNodeInfo.ACTION_EXPAND
        A11yAction.COLLAPSE -> AccessibilityNodeInfo.ACTION_COLLAPSE
        A11yAction.IME_ENTER -> AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
    }

    private class Capture(
        val snapshot: ScreenSnapshot,
        val live: Map<NodeKey, AccessibilityNodeInfo>,
        val service: AccessibilityService?,
    )

    private fun capture(ctx: TurnCtx): Capture {
        val service = serviceProvider()
        val seqNumber = seq.incrementAndGet()
        val capturedAtMs = ctx.clock.nowMs()
        if (service == null) return Capture(emptySnapshot(seqNumber, capturedAtMs), emptyMap(), null)
        val rawWindows = ArrayList<RawWindow>()
        val rawNodes = ArrayList<RawNode>()
        val live = ArrayList<AccessibilityNodeInfo>()
        for (window in runCatching { service.windows }.getOrNull().orEmpty()) {
            val root = window.root ?: continue
            rawWindows += RawWindow(
                id = window.id,
                type = windowType(window.type),
                pkg = root.packageName?.toString(),
                title = window.title?.toString(),
                layer = window.layer,
                active = window.isActive,
                focused = window.isFocused,
            )
            visit(root, window.id, null, 0, rawNodes, live)
        }
        if (rawWindows.isEmpty()) {
            val root = service.rootInActiveWindow
            if (root != null) {
                rawWindows += RawWindow(
                    id = root.windowId,
                    type = WindowType.APPLICATION,
                    pkg = root.packageName?.toString(),
                    title = null,
                    layer = 0,
                    active = true,
                    focused = true,
                )
                visit(root, root.windowId, null, 0, rawNodes, live)
            }
        }
        return buildCapture(seqNumber, capturedAtMs, rawWindows, rawNodes, live, service)
    }

    private fun buildCapture(
        seqNumber: Long,
        capturedAtMs: Long,
        rawWindows: List<RawWindow>,
        rawNodes: List<RawNode>,
        live: List<AccessibilityNodeInfo>,
        service: AccessibilityService,
    ): Capture {
        val mapped = NodeMapper.map(rawWindows, rawNodes)
        val liveByKey = HashMap<NodeKey, AccessibilityNodeInfo>(mapped.ordinalByKey.size)
        for ((key, ordinal) in mapped.ordinalByKey) live.getOrNull(ordinal)?.let { liveByKey[key] = it }
        val initial = ScreenSnapshot(
            seq = seqNumber,
            eventSeq = seqNumber,
            capturedAtMs = capturedAtMs,
            windows = mapped.windows,
            nodes = mapped.nodes,
            fingerprint = Fingerprint(mapped.fingerprintPkg, null, emptyList(), 0L),
            masked = mapped.masked,
        )
        return Capture(Scr7Pipeline.apply(initial), liveByKey, service)
    }

    private fun emptySnapshot(seqNumber: Long, capturedAtMs: Long): ScreenSnapshot = ScreenSnapshot(
        seq = seqNumber,
        eventSeq = seqNumber,
        capturedAtMs = capturedAtMs,
        windows = emptyList(),
        nodes = emptyList(),
        fingerprint = Fingerprint("", null, emptyList(), FingerprintHasher.hash("", null, emptyList())),
        masked = false,
    )

    private fun visit(
        node: AccessibilityNodeInfo,
        windowId: Int,
        parentOrdinal: Int?,
        depth: Int,
        rawNodes: MutableList<RawNode>,
        live: MutableList<AccessibilityNodeInfo>,
    ) {
        if (depth > MAX_TREE_DEPTH) return
        val ordinal = live.size
        live += node
        rawNodes += node.toRawNode(ordinal, windowId, parentOrdinal, depth)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            visit(child, windowId, ordinal, depth + 1, rawNodes, live)
        }
    }

    private fun AccessibilityNodeInfo.toRawNode(
        ordinal: Int,
        windowId: Int,
        parentOrdinal: Int?,
        depth: Int,
    ): RawNode {
        val rect = AndroidRect()
        getBoundsInScreen(rect)
        return RawNode(
            ordinal = ordinal,
            windowId = windowId,
            parentOrdinal = parentOrdinal,
            depth = depth,
            pkg = packageName?.toString().orEmpty(),
            cls = className?.toString().orEmpty(),
            viewId = viewIdResourceName,
            text = text?.toString().orEmpty(),
            desc = contentDescription?.toString().orEmpty(),
            hint = hintText?.toString().orEmpty(),
            stateDesc = stateDescription?.toString().orEmpty(),
            bounds = Rect(rect.left, rect.top, rect.right, rect.bottom),
            flags = NodeFlags(
                clickable = isClickable,
                longClickable = isLongClickable,
                editable = isEditable,
                scrollable = isScrollable,
                checkable = isCheckable,
                checked = isChecked,
                enabled = isEnabled,
                selected = isSelected,
                focused = isFocused,
                focusable = isFocusable,
                password = isPassword,
                visibleToUser = isVisibleToUser,
                showingHintText = isShowingHintText,
            ),
            actions = actionsOf(this),
        )
    }

    private fun actionsOf(node: AccessibilityNodeInfo): Set<A11yAction> {
        val ids = node.actionList.map { it.id }.toSet()
        val out = LinkedHashSet<A11yAction>()
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id in ids) out += A11yAction.CLICK
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK.id in ids) out += A11yAction.LONG_CLICK
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id in ids) out += A11yAction.SET_TEXT
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_PASTE.id in ids) out += A11yAction.PASTE
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.id in ids) out += A11yAction.SCROLL_FORWARD
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.id in ids) out += A11yAction.SCROLL_BACKWARD
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_FOCUS.id in ids) out += A11yAction.FOCUS
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND.id in ids) out += A11yAction.EXPAND
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE.id in ids) out += A11yAction.COLLAPSE
        if (AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id in ids) out += A11yAction.IME_ENTER
        return out
    }

    private fun windowType(type: Int): WindowType = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> WindowType.APPLICATION
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowType.INPUT_METHOD
        AccessibilityWindowInfo.TYPE_SYSTEM -> WindowType.SYSTEM
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> WindowType.ACCESSIBILITY_OVERLAY
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> WindowType.SPLIT_DIVIDER
        else -> WindowType.UNKNOWN
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 50L
        const val MAX_TREE_DEPTH = 64
        const val SCREENSHOT_TIMEOUT_MS = 5_000L
        const val JPEG_QUALITY = 80
    }
}
