package app.maya.screen.state

import app.maya.screen.state.StateTestFixtures.clickable
import app.maya.screen.state.StateTestFixtures.node
import app.maya.screen.state.StateTestFixtures.snapshot
import app.maya.screen.state.StateTestFixtures.snapshotInWindow
import app.maya.screen.state.StateTestFixtures.window
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemStatesTest {
    private val states = SystemStates.default()
    private val unlocked = KeyguardState { false }
    private val locked = KeyguardState { true }

    @Test
    fun rowsRunInFileOrderAndFirstMatchWins() {
        val ids = states.rows.map { it.stateId }
        assertEquals(
            listOf(
                "keyguard", "permission_dialog", "play_location_accuracy", "chooser", "resolver_open_with",
                "shade_open", "recents", "launcher", "other_app_takeover", "alert_dialog", "popup_menu",
                "bottom_sheet_open", "snackbar_undo", "media_output_dialog", "settings_location_page",
                "documents_ui", "selection_mode", "keyboard_over_target", "clipboard_preview",
                "app_not_responding", "maya_overlay_covering",
            ),
            ids,
        )
    }

    @Test
    fun keyguardIsDecidedByTheInjectedProbeEvenWhenTheShadeMarkersAlsoMatch() {
        val snap = snapshotInWindow(
            pkg = "com.android.systemui",
            nodes = listOf(
                node(1, viewId = "com.android.systemui:id/notification_panel"),
                node(2, viewId = "com.android.systemui:id/quick_settings_background"),
                node(3, viewId = "com.android.systemui:id/lock_icon"),
                node(4, viewId = "com.android.systemui:id/keyguard_status_view"),
            ),
        )
        val match = states.evaluate(snap, locked, emptySet(), "com.example.app")
        assertEquals("keyguard", match?.stateId)
        assertEquals("stopAndAskUnlock", match?.action)
        val shadeSnap = snapshotInWindow(
            pkg = "com.android.systemui",
            nodes = listOf(
                node(1, viewId = "com.android.systemui:id/notification_panel"),
                node(2, viewId = "com.android.systemui:id/quick_settings_background"),
            ),
        )
        val shade = states.evaluate(shadeSnap, unlocked, setOf("com.android.systemui"), "com.android.systemui")
        assertEquals("shade_open", shade?.stateId)
    }

    @Test
    fun fullScreenAppPermissionsPageIsNotPermissionDialog() {
        val snap = snapshotInWindow(
            pkg = "com.android.packageinstaller",
            nodes = listOf(
                node(1, viewId = "com.android.packageinstaller:id/permission_allow_button"),
                node(2, text = "App permissions"),
                node(3, text = "Apps & notifications"),
            ),
        )
        val match = states.evaluate(snap, unlocked, emptySet(), "com.android.settings")
        assertEquals("other_app_takeover", match?.stateId)
        assertFalse(StateMatcher.matches(snap, states.rows.first { it.stateId == "permission_dialog" }.markers))
    }

    @Test
    fun permissionDialogNeedsGrantDialogAllowPrefixAndDenyButton() {
        val snap = snapshotInWindow(
            pkg = "com.android.permissioncontroller",
            nodes = listOf(
                node(1, viewId = "com.android.permissioncontroller:id/grant_dialog"),
                node(2, viewId = "com.android.permissioncontroller:id/permission_allow_foreground_only_button"),
                node(3, viewId = "com.android.permissioncontroller:id/permission_deny_button"),
            ),
        )
        // The foreign permission dialog is never answered: FR-5 makes it NeverDismiss, and the
        // system-state evaluation still reports it (not the foreign takeover row).
        assertEquals("permission_dialog", states.evaluate(snap, unlocked, setOf("com.android.permissioncontroller"), "com.android.permissioncontroller")?.stateId)
        assertEquals("permission_dialog", states.evaluate(snap, unlocked, emptySet(), "com.android.permissioncontroller")?.stateId)
        val trap = TrapSpec(id = "permission_deny", match = "id:permission_deny_button")
        assertEquals(TrapDecision.Fire, TrapGuard.evaluate(snap, trap))
        val withoutDeny = snapshotInWindow(
            pkg = "com.android.permissioncontroller",
            nodes = listOf(
                node(1, viewId = "com.android.permissioncontroller:id/grant_dialog"),
                node(2, viewId = "com.android.permissioncontroller:id/permission_allow_foreground_only_button"),
            ),
        )
        assertEquals(
            null,
            states.evaluate(withoutDeny, unlocked, setOf("com.android.permissioncontroller"), "com.android.permissioncontroller")?.stateId,
        )
    }

    @Test
    fun foreignAppTakeoverOnlyForForeignForegroundPackages() {
        val snap = snapshotInWindow(
            pkg = "com.other.app",
            nodes = listOf(node(1, viewId = "com.other.app:id/page_title", text = "Messages")),
        )
        assertEquals(
            "other_app_takeover",
            states.evaluate(snap, unlocked, emptySet(), "com.other.app")?.stateId,
        )
        val handoff = states.evaluate(snap, unlocked, setOf("com.other.app"), "com.other.app")
        assertEquals(null, handoff)
        val own = snapshotInWindow(pkg = "com.example.app", nodes = listOf(node(1)))
        assertEquals("other_app_takeover", states.evaluate(own, unlocked, emptySet(), "com.example.app")?.stateId)
        val settingsHandoff = snapshotInWindow(
            pkg = "com.android.settings",
            nodes = listOf(node(1, viewId = "com.android.settings:id/location_switch", text = "Location")),
        )
        assertEquals(
            "settings_location_page",
            states.evaluate(settingsHandoff, unlocked, setOf("com.android.settings"), "com.android.settings")?.stateId,
        )
    }

    @Test
    fun playLocationAccuracyMatchesBeforeOtherAppTakeover() {
        val snap = snapshotInWindow(
            pkg = "com.google.android.gms",
            nodes = listOf(
                node(1, pkg = "com.google.android.gms", viewId = "com.google.android.gms:id/button1", text = "Turn on"),
                node(2, pkg = "com.google.android.gms", viewId = "com.google.android.gms:id/button2", desc = "No, thanks"),
                node(3, pkg = "com.google.android.gms", text = "Location Accuracy"),
            ),
        )
        assertEquals("play_location_accuracy", states.evaluate(snap, unlocked, emptySet(), "com.google.android.gms")?.stateId)
    }

    @Test
    fun chooserAndResolverOpenWithAreToldApartByButtonAlways() {
        val chooser = snapshotInWindow(
            pkg = "android",
            nodes = listOf(
                node(1, pkg = "android", viewId = "android:id/resolver_item_name", text = "WhatsApp"),
                node(2, pkg = "android", cls = "android.widget.CheckBox", viewId = "android:id/button_always", text = "Don't Ask Again"),
            ),
        )
        val openWith = snapshotInWindow(
            pkg = "android",
            nodes = listOf(node(1, pkg = "android", viewId = "android:id/resolver_item_name", text = "WhatsApp")),
        )
        assertEquals("resolver_open_with", states.evaluate(chooser, unlocked, emptySet(), "com.example.app")?.stateId)
        assertEquals("chooser", states.evaluate(openWith, unlocked, emptySet(), "com.example.app")?.stateId)
    }

    @Test
    fun escapeCapDefaultsToTwo() {
        assertEquals(2, states.escapeMax)
        val custom = SystemStates.parse("""{"escapeMax": 3, "rows": [{"stateId": "shade_open", "action": "back", "markers": {"id": "shade_open", "allOf": ["id:notification_panel"]}}]}""")
        assertEquals(3, custom.escapeMax)
        assertEquals(SystemStates.DEFAULT_ESCAPE_MAX, SystemStates.parse("""{"rows": []}""").escapeMax)
        assertNull(custom.evaluate(snapshot(listOf(node(1))), unlocked, emptySet(), "com.example.app"))
    }

    private val notificationPanel = node(1, viewId = "com.android.systemui:id/notification_panel")
    private val quickSettings = node(2, viewId = "com.android.systemui:id/quick_settings_background")

    @Test
    fun shadeOpenMatchesThePanelWithQuickSettingsBackground() {
        val snap = snapshot(
            listOf(notificationPanel, quickSettings, node(3, flags = clickable())),
            windows = listOf(window(pkg = "com.android.systemui")),
        )
        assertEquals("shade_open", states.evaluate(snap, unlocked, emptySet(), "com.example.app")?.stateId)
        assertEquals("back", states.evaluate(snap, unlocked, emptySet(), "com.example.app")?.action)
    }

    @Test
    fun systemForegroundIsDetectedFromTheTopmostWindow() {
        val systemSnap = snapshot(listOf(node(1)), windows = listOf(window(pkg = "android"), window(pkg = "com.example.app")))
        assertTrue(states.isSystemForeground(systemSnap))
        val appSnap = snapshotInWindow(pkg = "com.example.app", nodes = listOf(node(1)))
        assertFalse(states.isSystemForeground(appSnap))
    }
}
