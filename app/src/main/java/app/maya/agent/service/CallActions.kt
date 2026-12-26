package app.maya.agent.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityNodeInfo
import app.maya.agent.core.CallCommand
import app.maya.agent.core.CallControl

/**
 * Carries out a call command without touching audio routing. Telecom is tried first because it
 * does not depend on what is on screen; then the call notification's own button; then the in-call
 * screen's button, which is the only way to reach the speaker, since the call's audio route belongs
 * to the dialer.
 */
class CallActions(private val service: AccessibilityService) {
    /** Returns the path that worked ("telecom", "notification", "screen") or "none". */
    fun perform(cmd: CallCommand): String = when {
        viaTelecom(cmd) -> "telecom"
        MessageListener.pressCallAction(cmd) -> "notification"
        viaScreen(cmd) -> "screen"
        else -> "none"
    }

    @Suppress("DEPRECATION")
    private fun viaTelecom(cmd: CallCommand): Boolean {
        if (cmd == CallCommand.SPEAKER) return false
        if (service.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        val tm = service.getSystemService(TelecomManager::class.java) ?: return false
        return runCatching {
            when (cmd) {
                CallCommand.ANSWER -> {
                    tm.acceptRingingCall()
                    true
                }
                else -> tm.endCall()
            }
        }.getOrDefault(false)
    }

    private fun viaScreen(cmd: CallCommand): Boolean {
        val roots = service.windows.mapNotNull { it.root } + listOfNotNull(service.rootInActiveWindow)
        for (root in roots) {
            if (root.packageName?.toString() !in CallControl.CALL_UI_PACKAGES) continue
            val node = find(root, cmd, depth = 0) ?: continue
            if (press(node, cmd)) return true
        }
        return false
    }

    private fun find(node: AccessibilityNodeInfo, cmd: CallCommand, depth: Int): AccessibilityNodeInfo? {
        if (depth > MAX_DEPTH) return null
        val label = (node.contentDescription ?: node.text)?.toString()
        if (node.isVisibleToUser && CallControl.isButtonFor(cmd, node.viewIdResourceName, label)) return node
        // Swipe-to-answer screens (AOSP and Google Dialer) expose Answer and Decline as custom actions.
        if (node.actionList.any { a -> a.id != AccessibilityNodeInfo.ACTION_CLICK && CallControl.isButtonFor(cmd, null, a.label?.toString()) }) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, cmd, depth + 1)?.let { return it }
        }
        return null
    }

    private fun press(node: AccessibilityNodeInfo, cmd: CallCommand): Boolean {
        node.actionList.firstOrNull { a -> a.id != AccessibilityNodeInfo.ACTION_CLICK && CallControl.isButtonFor(cmd, null, a.label?.toString()) }
            ?.let { return node.performAction(it.id) }
        var target: AccessibilityNodeInfo? = node
        var hops = 0
        while (target != null && !target.isClickable && hops < 4) {
            target = target.parent
            hops++
        }
        return target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private companion object {
        const val MAX_DEPTH = 30
    }
}
