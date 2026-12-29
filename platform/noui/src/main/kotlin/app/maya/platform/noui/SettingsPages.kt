package app.maya.platform.noui

import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.contracts.Value

/**
 * Closed settings page mapping for the `noui.settings` leg. Actions mirror
 * `policy/settings_pages.json`; the page aliases mirror the `DeviceRules` PAGE_ALIASES vocabulary,
 * so the resolver's `Value.Text` span maps back to the closed [SettingsPage] enum. Base design §5.7.
 */
object SettingsPages {
    const val SETTINGS_PACKAGE = "com.android.settings"

    private val ACTIONS: Map<SettingsPage, String> = mapOf(
        SettingsPage.BATTERY_SAVER to "android.settings.BATTERY_SAVER_SETTINGS",
        SettingsPage.LOCATION to "android.settings.LOCATION_SOURCE_SETTINGS",
        SettingsPage.APPS to "android.settings.APPLICATION_SETTINGS",
        SettingsPage.WIFI to "android.settings.WIFI_SETTINGS",
        SettingsPage.BLUETOOTH to "android.settings.BLUETOOTH_SETTINGS",
        SettingsPage.DISPLAY to "android.settings.DISPLAY_SETTINGS",
        SettingsPage.LANGUAGE to "android.settings.LOCALE_SETTINGS",
        SettingsPage.SECURITY to "android.settings.SECURITY_SETTINGS",
        SettingsPage.HOTSPOT to "android.settings.TETHER_SETTINGS",
        SettingsPage.SOUND to "android.settings.SOUND_SETTINGS",
        SettingsPage.DATE to "android.settings.DATE_SETTINGS",
        SettingsPage.ACCESSIBILITY to "android.settings.ACCESSIBILITY_SETTINGS",
    )

    private val ALIASES: Map<String, SettingsPage> = mapOf(
        "battery" to SettingsPage.BATTERY_SAVER, "saver" to SettingsPage.BATTERY_SAVER,
        "location" to SettingsPage.LOCATION, "gps" to SettingsPage.LOCATION,
        "apps" to SettingsPage.APPS, "wifi" to SettingsPage.WIFI, "vaifai" to SettingsPage.WIFI,
        "bluetooth" to SettingsPage.BLUETOOTH, "display" to SettingsPage.DISPLAY,
        "screen" to SettingsPage.DISPLAY, "language" to SettingsPage.LANGUAGE,
        "security" to SettingsPage.SECURITY, "hotspot" to SettingsPage.HOTSPOT,
        "sound" to SettingsPage.SOUND, "date" to SettingsPage.DATE,
        "accessibility" to SettingsPage.ACCESSIBILITY,
    )

    /** Page from `Slot.PAGE`: a typed [Value.Page] or a spoken alias [Value.Text]; null unrecognised. */
    fun pageOf(value: Value?): SettingsPage? = when (value) {
        is Value.Page -> value.p
        is Value.Text -> ALIASES[value.s.trim().lowercase()]
        else -> null
    }

    /** Android settings action for [page]; the closed set from `policy/settings_pages.json`. */
    fun action(page: SettingsPage): String = ACTIONS.getValue(page)

    /** Human page label for `NOUI_SETTINGS_OPENED`, e.g. `BATTERY_SAVER` -> `battery saver`. */
    fun label(page: SettingsPage): String = page.name.lowercase().replace('_', ' ')
}

/** The settings page named by [app.maya.contracts.ResolvedIntent]'s `Slot.PAGE`; null unrecognised. */
internal fun settingsPageOf(ri: app.maya.contracts.ResolvedIntent): SettingsPage? =
    SettingsPages.pageOf(ri.args[Slot.PAGE]?.value)
