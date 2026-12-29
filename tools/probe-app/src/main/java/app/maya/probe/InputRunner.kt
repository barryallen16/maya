package app.maya.probe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Input probes: gestures, global actions, node lookup and text entry through the probe a11y service. */
internal object InputRunner {

    /** Outcome of an input-only probe: booleans plus an error name, never text. */
    data class Result(val performed: Boolean, val error: String? = null)

    private const val GESTURE_TIMEOUT_MS = 2000L

    private fun waitForGesture(service: AccessibilityService, path: Path, durationMs: Long): Result {
        val latch = CountDownLatch(1)
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { latch.countDown() }
            override fun onCancelled(gestureDescription: GestureDescription?) { latch.countDown() }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(1L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = try {
            service.dispatchGesture(gesture, callback, null)
        } catch (t: Throwable) {
            return Result(false, t.javaClass.simpleName)
        }
        if (!dispatched) return Result(false, "GESTURE_REJECTED")
        val completed = latch.await(GESTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return if (completed) Result(true) else Result(false, "GESTURE_TIMEOUT")
    }

    fun tap(service: AccessibilityService, x: Int, y: Int): Result {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return waitForGesture(service, path, 1L)
    }

    fun longTap(service: AccessibilityService, x: Int, y: Int, durationMs: Long): Result =
        waitForGesture(service, Path().apply { moveTo(x.toFloat(), y.toFloat()) }, durationMs)

    fun swipe(service: AccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Result {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        return waitForGesture(service, path, durationMs)
    }

    fun global(service: AccessibilityService, name: String): Result {
        val action = when (name) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            else -> return Result(false, "UNKNOWN_GLOBAL")
        }
        return Result(service.performGlobalAction(action))
    }

    /** First node matching viewId and/or desc; traverses every window root, never only rootInActiveWindow. */
    fun findNode(service: AccessibilityService, viewId: String?, desc: String?): AccessibilityNodeInfo? {
        val wantId = viewId?.takeIf { it.isNotBlank() }
        val wantDesc = desc?.takeIf { it.isNotBlank() }
        if (wantId == null && wantDesc == null) return null
        val roots = service.windows.mapNotNull { it.root }
        for (root in roots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                if (matches(node, wantId, wantDesc)) return node
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child)
                }
            }
        }
        return null
    }

    private fun matches(node: AccessibilityNodeInfo, wantId: String?, wantDesc: String?): Boolean {
        if (wantId != null && node.viewIdResourceName != wantId) return false
        if (wantDesc != null && node.contentDescription?.toString() != wantDesc) return false
        return true
    }

    private fun setTextBundle(text: String): Bundle =
        Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }

    /** Text entry by action, focus+action, or clipboard paste; the text never appears in the result. */
    fun setText(
        service: AccessibilityService,
        ctx: Context,
        viewId: String?,
        desc: String?,
        text: String,
        strategy: String,
    ): Result {
        val node = findNode(service, viewId, desc) ?: return Result(false, "NOT_FOUND")
        return when (strategy) {
            "action" -> Result(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setTextBundle(text)))
            "focusAction" -> {
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                Result(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setTextBundle(text)))
            }
            "paste" -> {
                try {
                    val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("probe", text))
                    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    Result(node.performAction(AccessibilityNodeInfo.ACTION_PASTE))
                } catch (e: SecurityException) {
                    Result(false, "PERMISSION")
                }
            }
            else -> Result(false, "UNKNOWN_STRATEGY")
        }
    }

    /** Click a node's action, or gesture-tap the centre of its bounds. */
    fun tapNode(service: AccessibilityService, viewId: String?, desc: String?, mode: String): Result {
        val node = findNode(service, viewId, desc) ?: return Result(false, "NOT_FOUND")
        return when (mode) {
            "click" -> Result(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            "gesture" -> {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.width() <= 0 || bounds.height() <= 0) return Result(false, "ZERO_BOUNDS")
                tap(service, bounds.centerX(), bounds.centerY())
            }
            else -> Result(false, "UNKNOWN_MODE")
        }
    }
}
