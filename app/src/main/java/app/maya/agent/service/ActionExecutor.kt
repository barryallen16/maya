package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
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

data class CapturedScreen(
    val tree: ScreenTree,
    val liveNodes: Map<Int, AccessibilityNodeInfo>,
)

class ActionExecutor(
    private val service: AccessibilityService,
    private val isStopped: () -> Boolean,
) {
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
        val root = service.rootInActiveWindow ?: return true
        val pkg = root.packageName?.toString().orEmpty()
        return pkg.isEmpty() || SensitiveApps.isSensitive(pkg, extraSensitiveApps())
    }

    fun captureScreen(): CapturedScreen {
        val root = service.rootInActiveWindow ?: return CapturedScreen(
            tree = ScreenTree(packageName = "", nodes = emptyList(), sensitiveMasked = true),
            liveNodes = emptyMap(),
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || SensitiveApps.isSensitive(pkg, extraSensitiveApps())) {
            return CapturedScreen(
                tree = ScreenTree(packageName = pkg, nodes = emptyList(), sensitiveMasked = true),
                liveNodes = emptyMap(),
            )
        }
        val activeContact = if (pkg == WHATSAPP_PACKAGE) findWhatsAppContact(root) else null
        val nodes = ArrayList<ScreenNode>()
        val live = HashMap<Int, AccessibilityNodeInfo>()
        val totalSeen = walk(root, pkg, activeContact, nodes, live, depth = 0)
        val selection = selectScreenNodes(nodes)
        return CapturedScreen(
            tree = ScreenTree(
                packageName = pkg,
                nodes = selection.nodes,
                hiddenCount = totalSeen - selection.nodes.size,
            ),
            liveNodes = remapByOldToNewId(selection.oldToNewId, live),
        )
    }

    fun execute(
        action: Action,
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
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
            Action.Look, is Action.Done -> true
        }
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        pkg: String,
        activeContact: String?,
        out: MutableList<ScreenNode>,
        live: MutableMap<Int, AccessibilityNodeInfo>,
        depth: Int,
    ): Int {
        if (depth > MAX_DEPTH || !node.isVisibleToUser) return 0
        var seen = 0
        val label = extractLabel(node)
        val interactive = node.isClickable || node.isEditable || node.isScrollable
        if (label.isNotEmpty() || interactive) {
            seen = 1
            if (out.size < MAX_RAW_NODES) {
                val id = out.size + 1
                val snapshot = snapshotOf(id, pkg, node, activeContact)
                out.add(snapshot)
                live[id] = node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            seen += walk(child, pkg, activeContact, out, live, depth + 1)
        }
        return seen
    }

    private fun findWhatsAppContact(root: AccessibilityNodeInfo): String? {
        val matches = root.findAccessibilityNodeInfosByViewId(WHATSAPP_CONTACT_ID)
        return matches.firstOrNull()?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun snapshotOf(
        id: Int,
        pkg: String,
        node: AccessibilityNodeInfo,
        activeContact: String? = null,
    ): ScreenNode {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val role = node.className?.toString()?.substringAfterLast('.').orEmpty()
        return ScreenNode(
            id = id,
            packageName = pkg,
            label = extractLabel(node),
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

    private fun extractLabel(node: AccessibilityNodeInfo): String {
        val direct = node.text?.toString()?.trim().orEmpty()
            .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            .ifEmpty { node.hintText?.toString()?.trim().orEmpty() }
        if (direct.isNotEmpty() || !node.isClickable || node.isEditable) return direct
        val parts = ArrayList<String>(2)
        collectChildLabels(node, depth = 0, out = parts)
        return parts.joinToString(" · ").take(100)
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
            Log.d("Maya", "tap_abort reason=null_target")
            return false
        }
        if (isForegroundSensitive()) {
            Log.d("Maya", "tap_abort reason=sensitive")
            return false
        }
        if (!liveNode.refresh()) {
            Log.d("Maya", "tap_abort reason=refresh_failed")
            return false
        }
        val current = snapshotOf(snapshot.id, snapshot.packageName, liveNode)
        if (!snapshot.matchesSnapshot(current)) {
            Log.d("Maya", "tap_abort reason=mismatch labelChanged=${snapshot.label != current.label} boundsChanged=${snapshot.bounds != current.bounds}")
            return false
        }
        if (snapshot.packageName == WHATSAPP_PACKAGE &&
            snapshot.activeContact != findWhatsAppContact(service.rootInActiveWindow ?: return false)
        ) {
            Log.d("Maya", "tap_abort reason=contact_changed")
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
            Log.d("Maya", "tap_abort reason=empty_bounds")
            return false
        }
        val path = Path().apply { moveTo(current.bounds.centerX.toFloat(), current.bounds.centerY.toFloat()) }
        val duration = if (longPress) 600L else 60L
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val ok = service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        if (!ok) Log.d("Maya", "tap_abort reason=dispatch_false")
        return ok
    }

    private fun tapPoint(
        normX: Int,
        normY: Int,
        snapshot: ScreenNode?,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        if (isForegroundSensitive()) return false
        val px = (normX.coerceIn(0, 1000) * screenWidth) / 1000
        val py = (normY.coerceIn(0, 1000) * screenHeight) / 1000
        if (snapshot != null) {
            val current = captureScreen().tree.findAtPoint(px, py) ?: return false
            if (!snapshot.matchesSnapshot(current)) return false
        }
        val path = Path().apply { moveTo(px.toFloat(), py.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service.dispatchGesture(gesture, null, null)
    }

    private fun typeText(
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        text: String,
    ): Boolean {
        if (isForegroundSensitive()) return false
        if (snapshot?.password == true) return false
        val target = liveNode ?: service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!target.refresh()) return false
        if (target.isPassword) return false
        val pkg = target.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || SensitiveApps.isSensitive(pkg, extraSensitiveApps())) return false
        if (snapshot != null && !snapshot.matchesSnapshot(snapshotOf(snapshot.id, pkg, target))) {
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
        if (isForegroundSensitive()) return false
        val forward = direction == "down" || direction == "right" || direction == "forward"
        val verb = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val target = liveNode ?: findBestScrollable(service.rootInActiveWindow) ?: return false
        if (!target.refresh()) return false
        val pkg = target.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || SensitiveApps.isSensitive(pkg, extraSensitiveApps())) return false
        if (snapshot != null && !snapshot.matchesSnapshot(snapshotOf(snapshot.id, pkg, target))) {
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

    private fun openApp(appName: String): Boolean {
        val query = appName.trim().lowercase()
        if (query.isEmpty()) return false
        val pm = service.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(launcher, 0).filter { info ->
            val pkg = info.activityInfo?.packageName?.lowercase().orEmpty()
            pkg != service.packageName
        }
        val match = candidates.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().trim().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            label == query || pkg == query
        } ?: candidates.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().trim().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            label.contains(query) || pkg.contains(query)
        }
        if (match != null && launchResolveInfo(match)) return true
        val direct = pm.getLaunchIntentForPackage(query) ?: return false
        direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            service.startActivity(direct)
            true
        }.getOrDefault(false)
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
        private const val MAX_RAW_NODES = 300
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_CONTACT_ID = "com.whatsapp:id/conversation_contact_name"
    }
}
