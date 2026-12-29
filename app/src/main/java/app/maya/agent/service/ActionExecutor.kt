package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PersistableBundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.maya.agent.MainActivity
import app.maya.agent.core.Action
import app.maya.agent.core.AppEntry
import app.maya.agent.core.Bounds
import app.maya.agent.core.ContactResolver
import app.maya.agent.core.SafetyGate
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.SensitiveApps
import app.maya.agent.core.TargetInfo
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
    private val ownUiHidden: (Boolean) -> Unit = {},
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
            .apply {
                if (packageName == SETTINGS_PACKAGE) addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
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
        expectedContact: String? = null,
    ): Boolean {
        lastSensitiveAbort = false
        lastAbortReason = null
        if (isStopped()) return false
        return when (action) {
            is Action.Tap -> clickWithGuard(snapshot, liveNode, longPress = false, expectedContact = expectedContact)
            is Action.LongPress -> clickWithGuard(snapshot, liveNode, longPress = true, expectedContact = expectedContact)
            is Action.Point -> tapPoint(action.x, action.y, snapshot, screenWidth, screenHeight, expectedContact = expectedContact)
            is Action.Type -> typeText(snapshot, liveNode, action.text, expectedContact = expectedContact)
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
        ancestorCovered: Boolean = false,
    ): Int {
        if (depth > MAX_DEPTH) return 0
        var seen = 0
        var childCovered = ancestorCovered
        if (!node.isVisibleToUser) {
            val cls = node.className?.toString().orEmpty()
            if (cls.contains("ViewPager") || cls.contains("WebView")) return 0
        } else {
            if (node.isEditable) runCatching { node.refresh() }
            val (label, rolledUp, truncated) = extractLabelWithMeta(node)
            val isClickableNode = node.isClickable || node.isLongClickable
            val interactive = isClickableNode || node.isEditable || node.isScrollable || node.isCheckable
            val keepText = label.isNotEmpty() && !ancestorCovered
            if (interactive || keepText) {
                seen = 1
                if (out.size < MAX_COLLECT_NODES) {
                    val id = out.size + 1
                    out.add(WalkItem(snapshotOf(id, pkg, node, activeContact, label), node))
                }
            }
            if (rolledUp && !truncated && !hasInteractiveChild(node)) return seen
            childCovered = when {
                isClickableNode -> rolledUp && !truncated && !node.isEditable
                else -> ancestorCovered
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val before = out.size
            seen += walk(child, pkg, activeContact, out, depth + 1, childCovered)
            if (out.size == before) {
                recycleIfNeeded(child)
            }
        }
        return seen
    }

    private fun hasInteractiveChild(node: AccessibilityNodeInfo, depth: Int = 0): Boolean {
        if (depth >= 4) return false
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                if (!child.isVisibleToUser) continue
                if (child.isClickable || child.isEditable || child.isScrollable || hasInteractiveChild(child, depth + 1)) return true
            } finally {
                recycleIfNeeded(child)
            }
        }
        return false
    }

    private fun findWhatsAppContact(root: AccessibilityNodeInfo): String? {
        return readHeaderFromViewId(root, WHATSAPP_CONTACT_ID, checkChildren = false)
            ?: readHeaderFromViewId(root, WHATSAPP_CONTACT_CONTAINER_ID, checkChildren = true)
    }

    private fun readHeaderFromViewId(root: AccessibilityNodeInfo, viewId: String, checkChildren: Boolean): String? {
        val matches = root.findAccessibilityNodeInfosByViewId(viewId)
        if (matches.isEmpty()) return null
        return try {
            var firstTitle: String? = null
            var firstNorm: String? = null
            for (node in matches) {
                runCatching { node.refresh() }
                if (!node.isVisibleToUser) continue
                val direct = node.text?.toString()?.trim().orEmpty().ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
                val raw = direct.ifEmpty { if (checkChildren) firstVisibleChildText(node, 0).orEmpty() else "" }
                val title = SafetyGate.extractWhatsAppHeaderTitle(raw) ?: continue
                val norm = ContactResolver.normalize(title)
                if (firstNorm == null) {
                    firstTitle = title
                    firstNorm = norm
                } else if (firstNorm != norm) return null
            }
            firstTitle
        } finally {
            matches.forEach { recycleIfNeeded(it) }
        }
    }

    private fun firstVisibleChildText(node: AccessibilityNodeInfo, depth: Int): String? {
        if (depth >= 2) return null
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                if (!child.isVisibleToUser) continue
                val text = child.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty()) return text
                firstVisibleChildText(child, depth + 1)?.let { return it }
            } finally {
                recycleIfNeeded(child)
            }
        }
        return null
    }

    private fun hasVisibleWhatsAppChatHeader(): Boolean {
        val root = service.rootInActiveWindow ?: return false
        return try { findWhatsAppContact(root) != null } finally { recycleIfNeeded(root) }
    }

    private fun isWhatsAppCallAction(target: TargetInfo): Boolean {
        if (target.packageName != WHATSAPP_PACKAGE || SafetyGate.isWhatsAppChatRow(target.viewId)) return false
        val vid = target.viewId?.substringAfterLast('/')?.lowercase().orEmpty()
        return vid.contains("call") || WHATSAPP_CALL_LABEL_REGEX.containsMatchIn(target.label.trim())
    }

    private fun checkWhatsAppTarget(
        stage: String, pkg: String, target: TargetInfo?, expectedContact: String?,
        isComposerOrSend: Boolean, isCallAction: Boolean = false,
    ): Boolean {
        if (pkg != WHATSAPP_PACKAGE) return true
        val root = service.rootInActiveWindow
        val liveHeader = if (root == null) null else try { findWhatsAppContact(root) } finally { recycleIfNeeded(root) }
        val reason = when {
            isComposerOrSend && liveHeader == null -> "MISSING_CHAT_HEADER"
            isComposerOrSend && expectedContact != null && !SafetyGate.matchesExpectedRecipient(liveHeader, expectedContact) -> "WRONG_OPEN_CHAT"
            else -> SafetyGate.verifyWhatsAppRecipient(target?.copy(packageName = pkg, activeContact = liveHeader), expectedContact)
                ?: if (isCallAction && expectedContact != null) {
                    if (liveHeader == null) "MISSING_CHAT_HEADER"
                    else if (!SafetyGate.matchesExpectedRecipient(liveHeader, expectedContact)) "WRONG_OPEN_CHAT"
                    else null
                } else null
        }
        if (reason == null) return true
        lastAbortReason = reason
        RawLog.log(stage, "reason=$reason")
        return false
    }

    private fun canPasteInto(target: AccessibilityNodeInfo, snapshot: ScreenNode?, expectedContact: String?, requireWhatsAppHeader: Boolean): Boolean {
        if (isStopped() || isForegroundSensitive() || !target.refresh() || target.isPassword) return false
        if (snapshot != null && hasWhatsAppContactChanged(snapshot)) {
            lastAbortReason = "CONTACT_CHANGED"
            return false
        }
        if (!requireWhatsAppHeader) return true
        val pkg = target.packageName?.toString().orEmpty()
        return checkWhatsAppTarget("type_abort", pkg, snapshotOf(snapshot?.id ?: 0, pkg, target).toTargetInfo(), expectedContact, isComposerOrSend = true)
    }

    private fun hasWhatsAppContactChanged(snapshot: ScreenNode): Boolean {
        if (snapshot.packageName != WHATSAPP_PACKAGE) return false
        val root = service.rootInActiveWindow ?: return true
        return try {
            val live = findWhatsAppContact(root)
            val snapTitle = SafetyGate.extractWhatsAppHeaderTitle(snapshot.activeContact)
            when {
                snapTitle == null && live == null -> false
                snapTitle == null || live == null -> true
                else -> !SafetyGate.matchesExpectedRecipient(live, snapTitle)
            }
        } finally {
            recycleIfNeeded(root)
        }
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
            checkable = node.isCheckable,
            checked = node.isChecked,
        )
    }

    private data class RolledLabel(val text: String, val rolledUp: Boolean, val truncated: Boolean)

    private fun extractLabel(node: AccessibilityNodeInfo): String = extractLabelWithMeta(node).text

    private fun extractLabelWithMeta(node: AccessibilityNodeInfo): RolledLabel {
        val direct = node.text?.toString()?.trim().orEmpty()
            .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            .ifEmpty { node.hintText?.toString()?.trim().orEmpty() }
        if (direct.isNotEmpty() || !node.isClickable || node.isEditable) return RolledLabel(direct, false, false)
        val parts = ArrayList<String>(3)
        val truncated = collectChildLabels(node, depth = 0, out = parts)
        val joined = parts.joinToString(" · ")
        return RolledLabel(joined.take(100), parts.isNotEmpty(), truncated || joined.length > 100)
    }

    private fun collectChildLabels(node: AccessibilityNodeInfo, depth: Int, out: MutableList<String>): Boolean {
        if (depth >= 3) return node.childCount > 0
        var truncated = false
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                if (!child.isVisibleToUser) continue
                val text = child.text?.toString()?.trim().orEmpty()
                    .ifEmpty { child.contentDescription?.toString()?.trim().orEmpty() }
                if (text.isNotEmpty() && text !in out) {
                    if (out.size >= 3) {
                        truncated = true
                    } else {
                        out.add(text)
                    }
                } else if (text.isEmpty()) {
                    if (collectChildLabels(child, depth + 1, out)) truncated = true
                }
            } finally {
                recycleIfNeeded(child)
            }
        }
        return truncated
    }

    private fun clickWithGuard(
        snapshot: ScreenNode?,
        liveNode: AccessibilityNodeInfo?,
        longPress: Boolean,
        expectedContact: String? = null,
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
        var targetSnap = snapshot
        var targetNode = liveNode
        var refoundNode: AccessibilityNodeInfo? = null
        try {
            val refreshed = targetNode.refresh()
            val pkg = if (refreshed) targetNode.packageName?.toString().orEmpty() else ""
            val currentInitial = if (refreshed && pkg.isNotEmpty()) snapshotOf(snapshot.id, pkg, targetNode) else null
            val pureMove = currentInitial != null &&
                snapshot.packageName == currentInitial.packageName &&
                snapshot.label == currentInitial.label &&
                snapshot.role == currentInitial.role &&
                snapshot.viewId == currentInitial.viewId &&
                snapshot.clickable == currentInitial.clickable &&
                snapshot.enabled == currentInitial.enabled &&
                snapshot.checkable == currentInitial.checkable &&
                snapshot.checked == currentInitial.checked &&
                !currentInitial.password
            val needsRefind = !refreshed || (pureMove && !matchesTapTarget(snapshot, currentInitial!!))
            if (needsRefind) {
                val refound = if (!SensitiveApps.isSensitive(snapshot.packageName, extraSensitiveApps())) {
                    refindUnique(snapshot)
                } else {
                    null
                }
                if (refound != null) {
                    refoundNode = refound.second
                    targetNode = refound.second
                    targetSnap = refound.first
                    RawLog.log("tap_refind", "ok role=${targetSnap.role} id=${targetSnap.id}")
                } else if (!refreshed) {
                    lastAbortReason = "STALE"
                    RawLog.log("tap_abort", "reason=refresh_failed")
                    return false
                } else {
                    lastAbortReason = "MOVED"
                    RawLog.log("tap_abort", "reason=mismatch labelChanged=false boundsChanged=true")
                    return false
                }
            } else if (pkg.isEmpty()) {
                lastAbortReason = "STALE"
                RawLog.log("tap_abort", "reason=live_pkg_empty")
                return false
            } else if (currentInitial != null && !matchesTapTarget(snapshot, currentInitial)) {
                lastAbortReason = if (snapshot.label != currentInitial.label) "STALE" else "MOVED"
                RawLog.log("tap_abort", "reason=mismatch labelChanged=${snapshot.label != currentInitial.label} boundsChanged=${snapshot.bounds != currentInitial.bounds}")
                return false
            }
            val livePkg = targetNode.packageName?.toString().orEmpty()
            if (livePkg.isEmpty()) {
                lastAbortReason = "STALE"
                RawLog.log("tap_abort", "reason=live_pkg_empty")
                return false
            }
            if (SensitiveApps.isSensitive(livePkg, extraSensitiveApps())) {
                lastSensitiveAbort = true
                lastAbortReason = "SENSITIVE"
                RawLog.log("tap_abort", "reason=live_pkg_sensitive")
                return false
            }
            val current = snapshotOf(targetSnap.id, livePkg, targetNode)
            if (!matchesTapTarget(targetSnap, current)) {
                lastAbortReason = if (targetSnap.label != current.label) "STALE" else "MOVED"
                RawLog.log("tap_abort", "reason=mismatch labelChanged=${targetSnap.label != current.label} boundsChanged=${targetSnap.bounds != current.bounds}")
                return false
            }
            if (hasWhatsAppContactChanged(targetSnap)) {
                lastAbortReason = "CONTACT_CHANGED"
                RawLog.log("tap_abort", "reason=contact_changed")
                return false
            }
            val liveTarget = current.toTargetInfo()
            val composer = expectedContact != null && SafetyGate.isWhatsAppComposerTarget(liveTarget)
            if (!checkWhatsAppTarget("tap_abort", livePkg, liveTarget, expectedContact, composer, isWhatsAppCallAction(liveTarget))) {
                return false
            }
            val verb = if (longPress) {
                AccessibilityNodeInfo.ACTION_LONG_CLICK
            } else {
                AccessibilityNodeInfo.ACTION_CLICK
            }
            val allowed = if (longPress) targetNode.isLongClickable else targetNode.isClickable
            if (allowed && targetNode.performAction(verb)) return true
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
        } finally {
            recycleIfNeeded(refoundNode)
        }
    }

    private fun matchUnique(tree: ScreenTree, old: ScreenNode): ScreenNode? {
        if (old.password || (old.label.isEmpty() && old.viewId == null)) return null
        if (tree.sensitiveMasked) return null
        val match = tree.nodes.filter {
            it.packageName == old.packageName &&
                it.role == old.role &&
                it.label == old.label &&
                it.viewId == old.viewId &&
                it.clickable == old.clickable &&
                it.enabled == old.enabled &&
                it.checkable == old.checkable &&
                it.checked == old.checked &&
                !it.password &&
                kotlin.math.abs(it.bounds.centerX - old.bounds.centerX) <= MAX_REFIND_DRIFT_PX &&
                kotlin.math.abs(it.bounds.centerY - old.bounds.centerY) <= MAX_REFIND_DRIFT_PX
        }.singleOrNull() ?: return null
        val candidate = match.copy(activeContact = old.activeContact)
        if (hasWhatsAppContactChanged(candidate)) return null
        return candidate
    }

    private fun refindUnique(old: ScreenNode): Pair<ScreenNode, AccessibilityNodeInfo>? {
        if (old.password || (old.label.isEmpty() && old.viewId == null)) return null
        val fresh = captureScreen()
        if (isStopped() || fresh.tree.sensitiveMasked) {
            recycleLiveNodes(fresh.liveNodes.values)
            return null
        }
        val candidate = matchUnique(fresh.tree, old)
        if (candidate == null) {
            recycleLiveNodes(fresh.liveNodes.values)
            return null
        }
        val node = fresh.liveNodes[candidate.id]
        for ((id, live) in fresh.liveNodes) {
            if (id != candidate.id) recycleIfNeeded(live)
        }
        if (node == null) return null
        return candidate to node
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
        normX: Int, normY: Int, snapshot: ScreenNode?, screenWidth: Int, screenHeight: Int, expectedContact: String? = null,
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        if (isForegroundSensitive()) {
            lastSensitiveAbort = true
            lastAbortReason = "SENSITIVE"
            RawLog.log("tap_abort", "reason=fg_sensitive")
            return false
        }
        var tapX = (normX.coerceIn(0, 1000) * screenWidth) / 1000
        var tapY = (normY.coerceIn(0, 1000) * screenHeight) / 1000
        if (snapshot != null || expectedContact != null || currentPackageName() == WHATSAPP_PACKAGE) {
            val captured = captureScreen()
            try {
                if (captured.tree.sensitiveMasked) {
                    lastSensitiveAbort = true
                    lastAbortReason = "SENSITIVE"
                    RawLog.log("tap_abort", "reason=fg_sensitive")
                    return false
                }
                var current = captured.tree.findAtPoint(tapX, tapY)
                if (snapshot != null && (current == null || !matchesTapTarget(snapshot, current))) {
                    val refound = matchUnique(captured.tree, snapshot)
                    if (refound != null) {
                        current = refound
                        tapX = refound.bounds.centerX
                        tapY = refound.bounds.centerY
                        RawLog.log("tap_point_refind", "ok role=${refound.role} id=${refound.id}")
                    } else {
                        lastAbortReason = "MISMATCH"
                        RawLog.log("tap_abort", "reason=point_mismatch")
                        return false
                    }
                }
                if (captured.tree.packageName == WHATSAPP_PACKAGE) {
                    val target = (current ?: snapshot)?.toTargetInfo()
                    val blindInChat = target == null && expectedContact != null && captured.tree.nodes.any { !it.activeContact.isNullOrBlank() }
                    val composer = (target != null && SafetyGate.isWhatsAppComposerTarget(target)) || blindInChat
                    if (!checkWhatsAppTarget("tap_abort", WHATSAPP_PACKAGE, target, expectedContact, composer, target != null && isWhatsAppCallAction(target))) {
                        return false
                    }
                }
            } finally {
                recycleLiveNodes(captured.liveNodes.values)
            }
        }
        val path = Path().apply { moveTo(tapX.toFloat(), tapY.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        return dispatchGestureAndWait(GestureDescription.Builder().addStroke(stroke).build())
    }

    private fun dispatchGestureAndWait(gesture: GestureDescription, timeoutMs: Long = 1_500L): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return service.dispatchGesture(gesture, null, null)
        }
        val latch = CountDownLatch(1)
        val completed = AtomicBoolean(false)
        ownUiHidden(true)
        return try {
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
                false
            } else {
                val done = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                if (!done) RawLog.log("gesture_abort", "reason=timeout")
                done && completed.get()
            }
        } catch (_: InterruptedException) {
            false
        } finally {
            ownUiHidden(false)
        }
    }

    private fun typeText(snapshot: ScreenNode?, liveNode: AccessibilityNodeInfo?, text: String, expectedContact: String? = null): Boolean {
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
            RawLog.log("type_abort", "reason=mismatch")
            return false
        }
        if (snapshot != null && hasWhatsAppContactChanged(snapshot)) {
            lastAbortReason = "CONTACT_CHANGED"
            RawLog.log("type_abort", "reason=contact_changed")
            return false
        }
        val liveTarget = if (pkg == WHATSAPP_PACKAGE) snapshotOf(snapshot?.id ?: 0, pkg, target).toTargetInfo() else null
        val requireWhatsAppHeader = liveTarget != null && !isSearchInput(snapshot, target) &&
            (SafetyGate.isWhatsAppComposerTarget(liveTarget) || expectedContact != null || hasVisibleWhatsAppChatHeader())
        if (requireWhatsAppHeader && !checkWhatsAppTarget("type_abort", pkg, liveTarget, expectedContact, isComposerOrSend = true)) {
            return false
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        val imeOpen = !ok && runCatching { service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)
        if (!ok && (target.isEditable || imeOpen)) {
            ok = pasteViaNodeOrChip(target, snapshot, text, expectedContact, requireWhatsAppHeader)
        }
        if (ok && isSearchInput(snapshot, target) && sleepInterruptible(120L)) {
            target.refresh()
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    private fun pasteViaNodeOrChip(
        target: AccessibilityNodeInfo, snapshot: ScreenNode?, text: String, expectedContact: String? = null, requireWhatsAppHeader: Boolean = false,
    ): Boolean {
        val cm = service.getSystemService(ClipboardManager::class.java) ?: return false
        val clip = ClipData.newPlainText("maya", text).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        cm.setPrimaryClip(clip)
        var pasted = false
        try {
            if (!canPasteInto(target, snapshot, expectedContact, requireWhatsAppHeader)) return false
            if (!target.isFocused) target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (target.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                pasted = verifyPastedText(target, text)
                if (pasted) return true
            }
            val needle = text.trim().lowercase()
            val deadline = System.currentTimeMillis() + 900L
            while (System.currentTimeMillis() < deadline && !isStopped()) {
                if (!canPasteInto(target, snapshot, expectedContact, requireWhatsAppHeader)) return false
                val imeRoot = runCatching {
                    service.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.root
                }.getOrNull()
                if (imeRoot != null) {
                    val toRecycle = ArrayList<AccessibilityNodeInfo>()
                    val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(imeRoot) }
                    toRecycle.add(imeRoot)
                    var visited = 0
                    try {
                        while (queue.isNotEmpty() && visited++ < 200) {
                            val node = queue.removeFirst()
                            val label = (node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty())
                                .trim()
                                .lowercase()
                            val exactNeedle = needle.length >= 2 && label == needle
                            val pasteChip = label == "paste" || PASTE_WORD_REGEX.containsMatchIn(label)
                            if (label.isNotEmpty() && (exactNeedle || pasteChip)) {
                                val bounds = Rect().also(node::getBoundsInScreen)
                                if (node.isVisibleToUser && bounds.width() > 0 && bounds.height() > 0) {
                                    if (!canPasteInto(target, snapshot, expectedContact, requireWhatsAppHeader)) return false
                                    var triggered = node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                                    if (!triggered) {
                                        var parent = node.parent
                                        var hops = 0
                                        while (parent != null && hops++ < 3) {
                                            toRecycle.add(parent)
                                            if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                                                triggered = true
                                                break
                                            }
                                            parent = parent.parent
                                        }
                                    }
                                    if (!triggered) {
                                        val path = Path().apply { moveTo(bounds.centerX().toFloat(), bounds.centerY().toFloat()) }
                                        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
                                        triggered = dispatchGestureAndWait(GestureDescription.Builder().addStroke(stroke).build())
                                    }
                                    if (triggered) {
                                        pasted = verifyPastedText(target, text) || !target.isEditable
                                        return pasted
                                    }
                                }
                            }
                            for (i in 0 until node.childCount) {
                                node.getChild(i)?.let { child ->
                                    toRecycle.add(child)
                                    queue.add(child)
                                }
                            }
                        }
                    } finally {
                        toRecycle.forEach { recycleIfNeeded(it) }
                    }
                }
                if (!sleepInterruptible(100L)) return false
            }
            return false
        } finally {
            if (pasted) sleepInterruptible(120L)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    cm.clearPrimaryClip()
                } else {
                    cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }
    }

    private fun verifyPastedText(target: AccessibilityNodeInfo, expected: String): Boolean {
        val want = expected.trim()
        if (want.isEmpty()) return false
        val deadline = System.currentTimeMillis() + 200L
        do {
            if (target.refresh() && (target.text?.toString()?.contains(want, ignoreCase = true) == true ||
                    target.contentDescription?.toString()?.contains(want, ignoreCase = true) == true)
            ) return true
            if (System.currentTimeMillis() >= deadline) break
        } while (sleepInterruptible(50L))
        return false
    }

    private fun isSearchInput(snapshot: ScreenNode?, target: AccessibilityNodeInfo): Boolean {
        val viewId = snapshot?.viewId ?: target.viewIdResourceName.orEmpty()
        if (viewId.endsWith(":id/entry", ignoreCase = true) || viewId.endsWith(":id/compose", ignoreCase = true)) return false
        val label = snapshot?.label ?: target.text?.toString().orEmpty()
        val hint = target.hintText?.toString().orEmpty()
        return viewId.contains("search", ignoreCase = true) || label.contains("search", ignoreCase = true) || hint.contains("search", ignoreCase = true)
    }

    private fun scroll(snapshot: ScreenNode?, liveNode: AccessibilityNodeInfo?, direction: String): Boolean {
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
        if (snapshot != null && !snapshot.matchesSnapshot(snapshotOf(snapshot.id, pkg, target))) return false
        if (snapshot != null && hasWhatsAppContactChanged(snapshot)) {
            RawLog.log("scroll_abort", "reason=contact_changed")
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
            if (node == null || depth > MAX_DEPTH || !node.isVisibleToUser) return
            if (node.isScrollable) {
                node.getBoundsInScreen(rect)
                val area = rect.width().coerceAtLeast(0).toLong() * rect.height().coerceAtLeast(0).toLong()
                if (area > bestArea) {
                    best = node
                    bestArea = area
                }
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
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
            pkg == query || info.loadLabel(pm).toString().trim().lowercase() == query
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
            info.loadLabel(pm).toString().trim().lowercase() == query || info.activityInfo.packageName.lowercase() == query
        }
        if (match != null && launchResolveInfo(match)) return true
        val entries = candidates.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            app.maya.agent.core.AppEntry(info.loadLabel(pm).toString(), pkg, info.activityInfo?.name.orEmpty())
        }
        val aliasMatch = app.maya.agent.core.DeepLinks.matchInstalledApp(appName, entries)
        if (aliasMatch != null) {
            val info = candidates.firstOrNull { it.activityInfo?.packageName == aliasMatch.packageName }
            if (info != null && launchResolveInfo(info)) return true
        }
        val direct = pm.getLaunchIntentForPackage(query) ?: return false
        val resolvedPkg = direct.component?.packageName ?: query
        if (SensitiveApps.isSensitive(resolvedPkg, extra)) return false
        direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (resolvedPkg == SETTINGS_PACKAGE) direct.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return runCatching { service.startActivity(direct); true }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun recycleIfNeeded(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) runCatching { node.recycle() }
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
        private const val MAX_REFIND_DRIFT_PX = 320
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_CONTACT_ID = "com.whatsapp:id/conversation_contact_name"
        private const val WHATSAPP_CONTACT_CONTAINER_ID = "com.whatsapp:id/conversation_contact"
        private val WHATSAPP_CALL_LABEL_REGEX = Regex("(^|[^\\p{L}\\p{M}])(voice call|video call|call)([^\\p{L}\\p{M}]|$)", RegexOption.IGNORE_CASE)
        private val PASTE_WORD_REGEX = Regex("\\bpaste\\b")
    }
}
