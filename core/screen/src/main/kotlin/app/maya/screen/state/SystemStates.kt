package app.maya.screen.state

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowType

class SystemStates(
    val rows: List<SystemStateRow>,
    val escapeMax: Int,
) {
    fun evaluate(
        snapshot: ScreenSnapshot,
        keyguard: KeyguardState,
        allowedHandoffPackages: Set<String>,
        foregroundPkg: String?,
    ): SystemStateMatch? {
        if (keyguard.isKeyguardLocked()) return SystemStateMatch(KEYGUARD, actionOf(KEYGUARD))
        for (row in rows) {
            if (row.stateId == OTHER_APP_TAKEOVER) {
                val pkg = foregroundPkg ?: snapshot.fingerprint.pkg
                val expectedHandoff = allowedHandoffPackages.isNotEmpty() && pkg in allowedHandoffPackages
                if (pkg.isNotBlank() && !expectedHandoff && pkg !in SYSTEM_PACKAGES) {
                    return SystemStateMatch(row.stateId, row.action)
                }
                continue
            }
            if (StateMatcher.matches(snapshot, row.markers)) return SystemStateMatch(row.stateId, row.action)
        }
        return null
    }

    fun isSystemForeground(snapshot: ScreenSnapshot): Boolean {
        val top = snapshot.windows.maxByOrNull { it.layer } ?: return false
        return top.pkg in SYSTEM_PACKAGES || top.type == WindowType.SYSTEM
    }

    private fun actionOf(stateId: String): String = rows.firstOrNull { it.stateId == stateId }?.action ?: ""

    companion object {
        const val KEYGUARD = "keyguard"
        const val PERMISSION_DIALOG = "permission_dialog"
        const val PLAY_LOCATION_ACCURACY = "play_location_accuracy"
        const val CHOOSER = "chooser"
        const val RESOLVER_OPEN_WITH = "resolver_open_with"
        const val SHADE_OPEN = "shade_open"
        const val RECENTS = "recents"
        const val LAUNCHER = "launcher"
        const val OTHER_APP_TAKEOVER = "other_app_takeover"
        const val ALERT_DIALOG = "alert_dialog"
        const val POPUP_MENU = "popup_menu"
        const val BOTTOM_SHEET_OPEN = "bottom_sheet_open"
        const val SNACKBAR_UNDO = "snackbar_undo"
        const val MEDIA_OUTPUT_DIALOG = "media_output_dialog"
        const val SETTINGS_LOCATION_PAGE = "settings_location_page"
        const val DOCUMENTS_UI = "documents_ui"
        const val SELECTION_MODE = "selection_mode"
        const val KEYBOARD_OVER_TARGET = "keyboard_over_target"
        const val CLIPBOARD_PREVIEW = "clipboard_preview"
        const val APP_NOT_RESPONDING = "app_not_responding"
        const val MAYA_OVERLAY_COVERING = "maya_overlay_covering"
        const val DEFAULT_ESCAPE_MAX = 2

        private val SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.intentresolver",
            "com.google.android.gms",
        )

        private val loaded: SystemStates by lazy { load() }

        fun default(): SystemStates = loaded

        fun parse(json: String): SystemStates {
            val root = Json.parse(json) as? JsonValue.Obj
                ?: throw IllegalArgumentException("system_states: root must be an object")
            val rows = (root.entries["rows"] as? JsonValue.Arr)?.items.orEmpty().mapIndexed { index, item ->
                val obj = item as? JsonValue.Obj
                    ?: throw IllegalArgumentException("system_states: rows[$index] must be an object")
                val stateId = obj.string("stateId")
                val markers = obj.entries["markers"] as? JsonValue.Obj
                    ?: throw IllegalArgumentException("system_states: rows[$index].markers missing")
                SystemStateRow(
                    stateId = stateId,
                    markers = StateSpec(
                        id = markers.string("id", stateId),
                        allOf = markers.strings("allOf"),
                        anyOf = markers.nestedStrings("anyOf"),
                        noneOf = markers.strings("noneOf"),
                    ),
                    action = obj.string("action"),
                )
            }
            val escapeMax = (root.entries["escapeMax"] as? JsonValue.IntNum)?.value?.toInt() ?: DEFAULT_ESCAPE_MAX
            return SystemStates(rows, escapeMax)
        }

        private fun load(): SystemStates {
            val resource = "/system_states.json"
            val text = SystemStates::class.java.getResourceAsStream(resource)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: throw IllegalStateException("system_states: missing resource $resource")
            return parse(text)
        }

        private fun JsonValue.Obj.string(key: String, fallback: String? = null): String =
            (entries[key] as? JsonValue.Str)?.value ?: fallback ?: throw IllegalArgumentException("system_states: missing $key")

        private fun JsonValue.Obj.strings(key: String): List<String> =
            (entries[key] as? JsonValue.Arr)?.items.orEmpty().map { (it as JsonValue.Str).value }

        private fun JsonValue.Obj.nestedStrings(key: String): List<List<String>> =
            (entries[key] as? JsonValue.Arr)?.items.orEmpty().map { set ->
                (set as JsonValue.Arr).items.map { (it as JsonValue.Str).value }
            }
    }
}
