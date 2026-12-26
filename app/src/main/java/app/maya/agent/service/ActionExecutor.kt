package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import app.maya.agent.MainActivity
import app.maya.agent.core.Action
import app.maya.agent.core.AppEntry
import app.maya.agent.core.Bounds
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.SensitiveApps
import app.maya.agent.core.remapByOldToNewId
import app.maya.agent.core.selectScreenNodes
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class CapturedScreen(
    val tree: ScreenTree,
    val liveNodes: Map<Int, AccessibilityNodeInfo>,
)

class ActionExecutor(
    private val service: AccessibilityService,
    private val isStopped: () -> Boolean,
) {
    @Volatile
    var lastSensitiveAbort: Boolean = false
        private set

    @Volatile
    var lastAbortReason: String? = null
        private set
    fun currentPackageName(): String {
        return service.rootInActiveWindow?.packageName?.toString().orEmpty()
    }

    fun listLaunchableApps(): List<AppEntry> {
        val pm = service.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0).mapNotNull { info ->
            val activity = info.activityInfo ?: return@mapNotNull null
            val pkg = activity.packageName ?: return@mapNotNull null
            if (pkg == service.packageName) return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) return@mapNotNull null
            AppEntry(label = label, packageName = pkg, activityName = activity.name)
        }
    }

    fun openPackageComponent(packageName: String, activityName: String): Boolean {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(packageName, activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            service.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun extraSensitiveApps(): Set<String> {
        val raw = service.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_EXTRA_SENSITIVE_APPS, "").orEmpty()
        return SensitiveApps.parseExtra(raw)
    }

    fun isForegroundSensitive(): Boolean {
        val extra = extraSensitiveApps()
        val windows = runCatching { service.windows }.getOrNull()
        if (!windows.isNullOrEmpty()) {
            for (window in windows) {
                val wRoot = window.root ?: continue
                val wPkg = wRoot.packageName?.toString().orEmpty()
                if (SensitiveApps.isSensitive(wPkg, extra)) {
                    recycleIfNeeded(wRoot)
                    return true
                }
                recycleIfNeeded(wRoot)
            }
        }
        val root = service.rootInActiveWindow ?: return true
        val pkg = root.packageName?.toString().orEmpty()
        return pkg.isEmpty() || SensitiveApps.isSensitive(pkg, extra)
    }

    fun captureScreen(): CapturedScreen {
        val extra = extraSensitiveApps()
        if (isForegroundSensitive()) {
            val pkg = runCatching { service.rootInActiveWindow?.packageName?.toString().orEmpty() }.getOrDefault("")
            return CapturedScreen(
                tree = ScreenTree(packageName = pkg, nodes = emptyList(), sensitiveMasked = true),
                liveNodes = emptyMap(),
            )
        }
        val root = service.rootInActiveWindow ?: return CapturedScreen(
            tree = ScreenTree(packageName = "", nodes = emptyList(), sensitiveMasked = true),
            liveNodes = emptyMap(),
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || SensitiveApps.isSensitive(pkg, extra)) {
            return CapturedScreen(
                tree = ScreenTree(packageName = pkg, nodes = emptyList(), sensitiveMasked = true),
                liveNodes = emptyMap(),
            )
        }
        val activeContact = if (pkg == WHATSAPP_PACKAGE) findWhatsAppContact(root) else null
        val collected = ArrayList<WalkItem>()
        val totalSeen = walk(root, pkg, activeContact, collected, depth = 0)
        val rawNodes = collected.map { it.snapshot }
        val rawLive = collected.associate { it.snapshot.id to it.node }
        val selection = selectScreenNodes(rawNodes, MAX_NODES)
        val keptIds = selection.oldToNewId.keys
        for (item in collected) {
            if (item.snapshot.id !in keptIds) recycleIfNeeded(item.node)
        }
        return CapturedScreen(
            tree = ScreenTree(
                packageName = pkg,
                nodes = selection.nodes,
                hiddenCount = (totalSeen - selection.nodes.size).coerceAtLeast(0),
            ),
            liveNodes = remapByOldToNewId(selection.oldToNewId, rawLive),
        )
    }

    fun recycleLiveNodes(nodes: Collection<AccessibilityNodeInfo>) {
        for (node in nodes) recycleIfNeeded(node)
    }

    fun execute(
        action: Action,
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
        lastSensitiveAbort = false
        lastAbortReason = null
        if (isStopped()) return false
        return when (action) {
            is Action.Tap -> clickWithGuard(snapshot, liveNode, longPress = false)
            is Action.LongPress -> clickWithGuard(snapshot, liveNode, longPress = true)
            is Action.Point -> tapPoint(action.x, action.y, snapshot, screenWidth, screenHeight)
            is Action.Type -> typeText(snapshot, liveNode, action.text)
            is Action.Scroll -> scroll(snapshot, liveNode, action.direction)
            is Action.Open -> openApp(action.appName)
            is Action.Back -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            is Action.Home -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            is Action.Wait -> sleepInterruptible(action.ms)
            is Action.Ask -> false
            Action.Look, is Action.Done -> true
        }
    }

    private class WalkItem(val snapshot: ScreenNode, val node: AccessibilityNodeInfo)

    private fun walk(
        node: AccessibilityNodeInfo,
        pkg: String,
        activeContact: String?,
        out: MutableList<WalkItem>,
        depth: Int,
    ): Int {
        if (depth > MAX_DEPTH || !node.isVisibleToUser) return 0
        if (node.isEditable) runCatching { node.refresh() }
        var seen = 0
        val (label, rolledUp) = extractLabelWithMeta(node)
        val interactive = node.isClickable || node.isEditable || node.isScrollable
        if (label.isNotEmpty() || interactive) {
            seen = 1
            if (out.size < MAX_COLLECT_NODES) {
                val id = out.size + 1
                out.add(WalkItem(snapshotOf(id, pkg, node, activeContact, label), node))
            }
        }
        if (rolledUp && !hasInteractiveChild(node)) return seen
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            seen += walk(child, pkg, activeContact, out, depth + 1)
        }
        return seen
    }

    private fun hasInteractiveChild(node: AccessibilityNodeInfo, depth: Int = 0): Boolean {
        if (depth >= 4) return false
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (!child.isVisibleToUser) continue
            if (child.isClickable || child.isEditable || child.isScrollable || hasInteractiveChild(child, depth + 1)) return true
        }
        return false
    }

    private fun findWhatsAppContact(root: AccessibilityNodeInfo): String? {
        val matches = root.findAccessibilityNodeInfosByViewId(WHATSAPP_CONTACT_ID)
        val first = matches.firstOrNull() ?: return null
        runCatching { first.refresh() }
        return first.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun hasWhatsAppContactChanged(snapshot: ScreenNode): Boolean {
        if (snapshot.packageName != WHATSAPP_PACKAGE) return false
        val root = service.rootInActiveWindow ?: return true
        return snapshot.activeContact != findWhatsAppContact(root)
    }

    private fun snapshotOf(
        id: Int,
        pkg: String,
        node: AccessibilityNodeInfo,
        activeContact: String? = null,
        labelOverride: String? = null,
    ): ScreenNode {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val role = node.className?.toString()?.substringAfterLast('.').orEmpty()
        return ScreenNode(
            id = id,
            packageName = pkg,
            label = labelOverride ?: extractLabel(node),
            role = role,
            viewId = node.viewIdResourceName,
            bounds = Bounds(rect.left, rect.top, rect.right, rect.bottom),
            clickable = node.isClickable,
            editable = node.isEditable,
            scrollable = node.isScrollable,
            enabled = node.isEnabled,
            activeContact = activeContact,
            password = node.isPassword,
        )
    }

    private fun extractLabel(node: AccessibilityNodeInfo): String = extractLabelWithMeta(node).first

    private fun extractLabelWithMeta(node: AccessibilityNodeInfo): Pair<String, Boolean> {
        val direct = node.text?.toString()?.trim().orEmpty()
            .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            .ifEmpty { node.hintText?.toString()?.trim().orEmpty() }
        if (direct.isNotEmpty() || !node.isClickable || node.isEditable) return direct to false
        val parts = ArrayList<String>(2)
        collectChildLabels(node, depth = 0, out = parts)
        return parts.joinToString(" · ").take(100) to parts.isNotEmpty()
    }

    private fun collectChildLabels(node: AccessibilityNodeInfo, depth: Int, out: MutableList<String>) {
        if (depth >= 2 || out.size >= 2) return
        for (i in 0 until node.childCount) {
            if (out.size >= 2) return
            val child = node.getChild(i) ?: continue
            if (!child.isVisibleToUser) continue
            val text = child.text?.toString()?.trim().orEmpty()
                .ifEmpty { child.contentDescription?.toString()?.trim().orEmpty() }
            if (text.isNotEmpty() && text !in out) {
                out.add(text)
            } else if (text.isEmpty()) {
                collectChildLabels(child, depth + 1, out)
            }
        }
    }

    private fun clickWithGuard(
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        longPress: Boolean,
    ): Boolean {
        if (snapshot == null || liveNode == null) {
            lastAbortReason = "NULL_TARGET"
            RawLog.log("tap_abort", "reason=null_target")
            return false
        }
        if (isForegroundSensitive()) {
            lastSensitiveAbort = true
            lastAbortReason = "SENSITIVE"
            RawLog.log("tap_abort", "reason=fg_sensitive")
            return false
        }
        if (!liveNode.refresh()) {
            lastAbortReason = "STALE"
            RawLog.log("tap_abort", "reason=refresh_failed")
            return false
        }
        val pkg = liveNode.packageName?.toString().orEmpty()
        if (pkg.isEmpty()) {
            lastAbortReason = "STALE"
            RawLog.log("tap_abort", "reason=live_pkg_empty")
            return false
        }
        if (SensitiveApps.isSensitive(pkg, extraSensitiveApps())) {
            lastSensitiveAbort = true
            lastAbortReason = "SENSITIVE"
            RawLog.log("tap_abort", "reason=live_pkg_sensitive")
            return false
        }
        val current = snapshotOf(snapshot.id, pkg, liveNode)
        if (!matchesTapTarget(snapshot, current)) {
            lastAbortReason = if (snapshot.label != current.label) "STALE" else "MOVED"
            RawLog.log("tap_abort", "reason=mismatch snap=$snapshot cur=$current")
            return false
        }
        if (hasWhatsAppContactChanged(snapshot)) {
            lastAbortReason = "CONTACT_CHANGED"
            RawLog.log("tap_abort", "reason=contact_changed snapContact=\"${snapshot.activeContact}\" curPkg=$pkg")
            return false
        }
        val verb = if (longPress) {
            AccessibilityNodeInfo.ACTION_LONG_CLICK
        } else {
            AccessibilityNodeInfo.ACTION_CLICK
        }
        val allowed = if (longPress) liveNode.isLongClickable else liveNode.isClickable
        if (allowed && liveNode.performAction(verb)) return true
        if (current.bounds.width <= 0 || current.bounds.height <= 0) {
            lastAbortReason = "EMPTY_BOUNDS"
            RawLog.log("tap_abort", "reason=empty_bounds")
            return false
        }
        val path = Path().apply { moveTo(current.bounds.centerX.toFloat(), current.bounds.centerY.toFloat()) }
        val duration = if (longPress) 600L else 60L
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val ok = dispatchGestureAndWait(GestureDescription.Builder().addStroke(stroke).build())
        if (!ok) {
            lastAbortReason = "DISPATCH_FALSE"
            RawLog.log("tap_abort", "reason=dispatch_false")
        }
        return ok
    }

    private fun matchesTapTarget(snapshot: ScreenNode, current: ScreenNode): Boolean {
        if (snapshot.matchesSnapshot(current)) return true
        if (snapshot.packageName != current.packageName ||
            snapshot.label != current.label ||
            snapshot.role != current.role ||
            snapshot.viewId != current.viewId
        ) {
            return false
        }
        val dx = kotlin.math.abs(snapshot.bounds.centerX - current.bounds.centerX)
        val dy = kotlin.math.abs(snapshot.bounds.centerY - current.bounds.centerY)
        val dw = kotlin.math.abs(snapshot.bounds.width - current.bounds.width)
        val dh = kotlin.math.abs(snapshot.bounds.height - current.bounds.height)
        return dx <= MAX_TAP_DRIFT_PX && dy <= MAX_TAP_DRIFT_PX && dw <= MAX_TAP_DRIFT_PX && dh <= MAX_TAP_DRIFT_PX
    }

    private fun tapPoint(
        normX: Int,
        normY: Int,
        snapshot: ScreenNode?,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        if (isForegroundSensitive()) {
            lastSensitiveAbort = true
            RawLog.log("tap_abort", "reason=fg_sensitive")
            return false
        }
        val px = (normX.coerceIn(0, 1000) * screenWidth) / 1000
        val py = (normY.coerceIn(0, 1000) * screenHeight) / 1000
        if (snapshot != null) {
            val current = captureScreen().tree.findAtPoint(px, py) ?: return false
            if (!snapshot.matchesSnapshot(current)) return false
        }
        val path = Path().apply { moveTo(px.toFloat(), py.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAndWait(gesture)
    }

    private fun dispatchGestureAndWait(gesture: GestureDescription, timeoutMs: Long = 1_500L): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return service.dispatchGesture(gesture, null, null)
        }
        val latch = CountDownLatch(1)
        val completed = AtomicBoolean(false)
        val queued = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    completed.set(true)
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    RawLog.log("gesture_abort", "reason=cancelled")
                    completed.set(false)
                    latch.countDown()
                }
            },
            null,
        )
        if (!queued) {
            RawLog.log("gesture_abort", "reason=queued_false")
            return false
        }
        return try {
            val done = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            if (!done) RawLog.log("gesture_abort", "reason=timeout")
            done && completed.get()
        } catch (_: InterruptedException) {
            false
        }
    }

    private fun typeText(
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        text: String,
    ): Boolean {
        if (isForegroundSensitive()) {
            lastSensitiveAbort = true
            RawLog.log("type_abort", "reason=fg_sensitive")
            return false
        }
        if (snapshot?.password == true) {
            lastSensitiveAbort = true
            RawLog.log("type_abort", "reason=password_snapshot")
            return false
        }
        val target = liveNode ?: service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!target.refresh()) return false
        if (target.isPassword) {
            lastSensitiveAbort = true
            RawLog.log("type_abort", "reason=password_live")
            return false
        }
        val pkg = target.packageName?.toString().orEmpty()
        if (pkg.isEmpty()) {
            RawLog.log("type_abort", "reason=live_pkg_empty")
            return false
        }
        if (SensitiveApps.isSensitive(pkg, extraSensitiveApps())) {
            lastSensitiveAbort = true
            RawLog.log("type_abort", "reason=live_pkg_sensitive")
            return false
        }
        if (snapshot != null && !snapshot.matchesSnapshot(snapshotOf(snapshot.id, pkg, target))) {
            lastAbortReason = "MISMATCH"
            RawLog.log("type_abort", "reason=mismatch snap=$snapshot cur=${snapshotOf(snapshot.id, pkg, target)} text=\"$text\"")
            return false
        }
        if (snapshot != null && hasWhatsAppContactChanged(snapshot)) {
            RawLog.log("type_abort", "reason=contact_changed snapContact=\"${snapshot.activeContact}\" text=\"$text\"")
            return false
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok && isSearchInput(snapshot, target) && sleepInterruptible(120L)) {
            target.refresh()
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    private fun isSearchInput(snapshot: ScreenNode?, target: AccessibilityNodeInfo): Boolean {
        val viewId = snapshot?.viewId ?: target.viewIdResourceName.orEmpty()
        val label = snapshot?.label ?: target.text?.toString().orEmpty()
        val hint = target.hintText?.toString().orEmpty()
        return viewId.contains("search", ignoreCase = true) ||
            label.contains("search", ignoreCase = true) ||
            hint.contains("search", ignoreCase = true)
    }

    private fun scroll(
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        direction: String,
    ): Boolean {
        if (isForegroundSensitive()) {
            lastSensitiveAbort = true
            RawLog.log("scroll_abort", "reason=fg_sensitive")
            return false
        }
        val verb = when (direction) {
            "down", "right", "forward" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            "up", "left", "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> return false
        }
        val target = liveNode ?: findBestScrollable(service.rootInActiveWindow) ?: return false
        if (!target.refresh()) return false
        val pkg = target.packageName?.toString().orEmpty()
        if (pkg.isEmpty()) {
            RawLog.log("scroll_abort", "reason=live_pkg_empty")
            return false
        }
        if (SensitiveApps.isSensitive(pkg, extraSensitiveApps())) {
            lastSensitiveAbort = true
            RawLog.log("scroll_abort", "reason=live_pkg_sensitive")
            return false
        }
        if (snapshot != null && !snapshot.matchesSnapshot(snapshotOf(snapshot.id, pkg, target))) {
            return false
        }
        if (snapshot != null && hasWhatsAppContactChanged(snapshot)) {
            RawLog.log("scroll_abort", "reason=contact_changed snapContact=\"${snapshot.activeContact}\"")
            return false
        }
        return target.performAction(verb)
    }

    private fun findBestScrollable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        var best: AccessibilityNodeInfo? = null
        var bestArea = -1L
        val rect = Rect()

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_DEPTH) return
            if (!node.isVisibleToUser) return
            if (node.isScrollable) {
                node.getBoundsInScreen(rect)
                val area = (rect.width().coerceAtLeast(0)).toLong() * (rect.height().coerceAtLeast(0)).toLong()
                if (area > bestArea) {
                    best = node
                    bestArea = area
                }
            }
            for (i in 0 until node.childCount) {
                visit(node.getChild(i), depth + 1)
            }
        }

        visit(root, 0)
        return best
    }

    fun isSensitiveAppQuery(appName: String): Boolean {
        val query = appName.trim().lowercase()
        if (query.isEmpty()) return false
        val extra = extraSensitiveApps()
        if (SensitiveApps.isSensitive(query, extra)) return true
        val pm = service.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(launcher, 0).filter { info ->
            val pkg = info.activityInfo?.packageName?.lowercase().orEmpty()
            val label = info.loadLabel(pm).toString().trim().lowercase()
            pkg == query || label == query
        }
        if (matches.any { SensitiveApps.isSensitive(it.activityInfo.packageName, extra) }) return true
        val directPkg = pm.getLaunchIntentForPackage(query)?.component?.packageName
        return directPkg != null && SensitiveApps.isSensitive(directPkg, extra)
    }

    private fun openApp(appName: String): Boolean {
        val query = appName.trim().lowercase()
        val extra = extraSensitiveApps()
        if (query.isEmpty() || SensitiveApps.isSensitive(query, extra)) return false
        val pm = service.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(launcher, 0).filter { info ->
            val pkg = info.activityInfo?.packageName?.lowercase().orEmpty()
            pkg != service.packageName && !SensitiveApps.isSensitive(pkg, extra)
        }
        val match = candidates.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().trim().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            label == query || pkg == query
        }
        if (match != null && launchResolveInfo(match)) return true
        val direct = pm.getLaunchIntentForPackage(query) ?: return false
        val resolvedPkg = direct.component?.packageName ?: query
        if (SensitiveApps.isSensitive(resolvedPkg, extra)) return false
        direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            service.startActivity(direct)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun recycleIfNeeded(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    private fun launchResolveInfo(info: ResolveInfo): Boolean {
        val activity = info.activityInfo ?: return false
        return openPackageComponent(activity.packageName, activity.name)
    }

    private fun sleepInterruptible(ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms.coerceIn(100L, 5000L)
        while (System.currentTimeMillis() < end) {
            if (isStopped()) return false
            Thread.sleep(minOf(50L, end - System.currentTimeMillis()).coerceAtLeast(1L))
        }
        return true
    }

    companion object {
        private const val MAX_DEPTH = 24
        private const val MAX_NODES = 120
        private const val MAX_COLLECT_NODES = 360
        private const val MAX_TAP_DRIFT_PX = 24
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_CONTACT_ID = "com.whatsapp:id/conversation_contact_name"
    }
}
