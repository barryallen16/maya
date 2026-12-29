package app.maya.agent.rebuild

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.AudioState
import app.maya.contracts.ConfirmCard
import app.maya.contracts.DeviceEnv
import app.maya.contracts.Evidence
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.OverlayPort
import app.maya.contracts.PhraseId
import app.maya.contracts.Preflight
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.contracts.TimeSpec
import app.maya.contracts.TurnCtx
import app.maya.contracts.Value
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult
import java.util.Locale

/**
 * Thin legacy side-effect seam behind the debug rebuild's no-UI executors. Each method calls the
 * existing legacy Android behavior and returns whether the legacy side effect actually succeeded;
 * an executor reports Verified only on true. Pure interface so JVM tests fake it.
 */
interface RebuildLegacyActions {
    fun openApp(pkg: String): Boolean
    fun setAlarm(hour: Int, minute: Int): Boolean
    fun setAlarmIn(seconds: Int): Boolean
    fun setTimer(seconds: Int): Boolean
    fun openSettings(page: SettingsPage): Boolean
    fun setTorch(on: Boolean): Boolean
}

/** In-memory account prefs for the debug slice; no new storage file is written. */
class InMemoryAccountPrefs(initial: AccountPrefsData = AccountPrefsData()) : AccountPrefsPort {
    private var current: AccountPrefsData = initial

    override fun get(): AccountPrefsData = current

    override fun update(f: (AccountPrefsData) -> AccountPrefsData) {
        current = f(current)
    }
}

/** Safe no-op overlay: the confirm adapter already shows the legacy card, so cards/pills stay single. */
object NoOpOverlayPort : OverlayPort {
    override fun showCard(c: ConfirmCard) = Unit
    override fun hideCard() = Unit
    override fun pill(state: AudioState) = Unit
    override fun hideForAction(ms: Int) = Unit
}

/** Executor legs for the debug allowlist, all backed by [RebuildLegacyActions]. */
object LegacyNoUiExecutors {
    val APPS = ExecutorId("noui.apps")
    val CLOCK = ExecutorId("noui.clock")
    val SETTINGS = ExecutorId("noui.settings")
    val MEDIA = ExecutorId("noui.media")

    /** The four allowlisted executor legs keyed by their closed executor ids. */
    fun legs(actions: RebuildLegacyActions): Map<ExecutorId, NoUiExecutor> = mapOf(
        APPS to AppOpenExecutor(actions),
        CLOCK to ClockExecutor(actions),
        SETTINGS to SettingsExecutor(actions),
        MEDIA to TorchExecutor(actions),
    )
}

private abstract class SimpleLeg : NoUiExecutor {
    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight = Preflight.Ok

    protected fun verified(kind: String, phrase: PhraseId, name: String? = null): NoUiResult =
        NoUiResult.Verified(
            evidence = Evidence.ApiReadback(kind),
            line = LineSpec(
                phrase,
                if (name == null) emptyMap<String, LineArg>() else mapOf("Name" to LineArg.Name(name)),
            ),
            readValues = emptyList(),
        )

    protected fun failed(name: String): NoUiResult = NoUiResult.Failed(
        reason = FailReason.PRECONDITION,
        line = LineSpec(PhraseId("NOUI_FAILED"), mapOf("Name" to LineArg.Name(name))),
        screenRestored = true,
    )
}

/** `noui.apps`: OPEN_APP opens [Value.App] through legacy `performDeviceStep(PlanStep.OpenApp)`. */
private class AppOpenExecutor(private val actions: RebuildLegacyActions) : SimpleLeg() {
    override val id: ExecutorId = LegacyNoUiExecutors.APPS

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        val ref = (ri.args[Slot.APP]?.value as? Value.App)?.ref ?: return failed("app")
        return if (actions.openApp(ref.pkg)) {
            verified("app_open", PhraseId("NOUI_APP_OPENED"), ref.label)
        } else {
            failed(ref.label)
        }
    }
}

/** `noui.clock`: ALARM_SET and TIMER_SET go through legacy `executeQuickIntent` alarm/timer logic. */
private class ClockExecutor(private val actions: RebuildLegacyActions) : SimpleLeg() {
    override val id: ExecutorId = LegacyNoUiExecutors.CLOCK

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult = when (ri.intent) {
        IntentId.TIMER_SET -> timer(ri)
        else -> alarm(ri)
    }

    private fun alarm(ri: ResolvedIntent): NoUiResult {
        val spec = (ri.args[Slot.TIME]?.value as? Value.Time)?.t ?: return failed("alarm")
        return when (spec) {
            is TimeSpec.AtClock -> alarmAt(spec.hour, spec.minute)
            is TimeSpec.InDuration -> {
                val seconds = (spec.ms / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val label = formatDuration(spec.ms)
                if (actions.setAlarmIn(seconds)) {
                    verified("alarm", PhraseId("NOUI_ALARM_SET"), label)
                } else {
                    failed(label)
                }
            }
        }
    }

    private fun alarmAt(hour: Int, minute: Int): NoUiResult {
        val label = String.format(Locale.US, "%02d:%02d", hour, minute)
        return if (actions.setAlarm(hour, minute)) {
            verified("alarm", PhraseId("NOUI_ALARM_SET"), label)
        } else {
            failed(label)
        }
    }

    private fun timer(ri: ResolvedIntent): NoUiResult {
        val spec = (ri.args[Slot.DURATION]?.value as? Value.Time)?.t ?: return failed("timer")
        if (spec !is TimeSpec.InDuration) return failed("timer")
        val seconds = (spec.ms / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val label = formatDuration(spec.ms)
        return if (actions.setTimer(seconds)) {
            verified("timer", PhraseId("NOUI_TIMER_SET"), label)
        } else {
            failed(label)
        }
    }
}

/** `noui.settings`: SETTINGS_PAGE opens the closed [SettingsPage] through legacy settings intent logic. */
private class SettingsExecutor(private val actions: RebuildLegacyActions) : SimpleLeg() {
    override val id: ExecutorId = LegacyNoUiExecutors.SETTINGS

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        val page = settingsPageOf(ri.args[Slot.PAGE]?.value)
            ?: return failed("settings")
        val label = settingsLabel(page)
        return if (actions.openSettings(page)) {
            verified("settings", PhraseId("NOUI_SETTINGS_OPENED"), label)
        } else {
            failed(label)
        }
    }
}

/** `noui.media`: TORCH toggles the torch through legacy `performDeviceStep(PlanStep.Torch)`. */
private class TorchExecutor(private val actions: RebuildLegacyActions) : SimpleLeg() {
    override val id: ExecutorId = LegacyNoUiExecutors.MEDIA

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        val on = torchOn(ri.args[Slot.DIRECTION]?.value)
        return if (actions.setTorch(on)) {
            verified("torch", PhraseId(if (on) "NOUI_TORCH_ON" else "NOUI_TORCH_OFF"))
        } else {
            failed("torch")
        }
    }
}

/** `Duration` label consistent with the legacy timer/alarm summary format. */
internal fun formatDuration(ms: Long): String =
    if (ms % 60_000L == 0L) "${ms / 60_000L} min" else "${ms / 1000L} s"

/** Resolver stores PAGE as `Value.Text(heard)`; map the closed page aliases back to [SettingsPage]. */
internal fun settingsPageOf(value: Value?): SettingsPage? = when (value) {
    is Value.Page -> value.p
    is Value.Text -> PAGE_ALIASES[value.s.trim().lowercase()]
    else -> null
}

/** Direction words the rule tier may put in the DIRECTION span for TORCH. */
private val ON_WORDS = setOf("on", "eettu", "ethu", "start")

internal fun torchOn(value: Value?): Boolean {
    val heard = (value as? Value.Text)?.s?.trim()?.lowercase() ?: return false
    return heard in ON_WORDS
}

/** Closed Android settings action for [page], matching `policy/settings_pages.json`. */
internal fun settingsAction(page: SettingsPage): String = when (page) {
    SettingsPage.BATTERY_SAVER -> "android.settings.BATTERY_SAVER_SETTINGS"
    SettingsPage.LOCATION -> "android.settings.LOCATION_SOURCE_SETTINGS"
    SettingsPage.APPS -> "android.settings.APPLICATION_SETTINGS"
    SettingsPage.WIFI -> "android.settings.WIFI_SETTINGS"
    SettingsPage.BLUETOOTH -> "android.settings.BLUETOOTH_SETTINGS"
    SettingsPage.DISPLAY -> "android.settings.DISPLAY_SETTINGS"
    SettingsPage.LANGUAGE -> "android.settings.LOCALE_SETTINGS"
    SettingsPage.SECURITY -> "android.settings.SECURITY_SETTINGS"
    SettingsPage.HOTSPOT -> "android.settings.TETHER_SETTINGS"
    SettingsPage.SOUND -> "android.settings.SOUND_SETTINGS"
    SettingsPage.DATE -> "android.settings.DATE_SETTINGS"
    SettingsPage.ACCESSIBILITY -> "android.settings.ACCESSIBILITY_SETTINGS"
}

internal fun settingsLabel(page: SettingsPage): String = when (page) {
    SettingsPage.BATTERY_SAVER -> "Battery Saver"
    SettingsPage.LOCATION -> "Location"
    SettingsPage.APPS -> "Apps"
    SettingsPage.WIFI -> "Wi-Fi"
    SettingsPage.BLUETOOTH -> "Bluetooth"
    SettingsPage.DISPLAY -> "Display"
    SettingsPage.LANGUAGE -> "Language"
    SettingsPage.SECURITY -> "Security"
    SettingsPage.HOTSPOT -> "Hotspot"
    SettingsPage.SOUND -> "Sound"
    SettingsPage.DATE -> "Date"
    SettingsPage.ACCESSIBILITY -> "Accessibility"
}

/** Page word aliases (mirrors the closed aliases the rule tier uses; an unknown word is never guessed). */
private val PAGE_ALIASES: Map<String, SettingsPage> = mapOf(
    "battery" to SettingsPage.BATTERY_SAVER, "saver" to SettingsPage.BATTERY_SAVER,
    "location" to SettingsPage.LOCATION, "gps" to SettingsPage.LOCATION,
    "apps" to SettingsPage.APPS, "wifi" to SettingsPage.WIFI, "vaifai" to SettingsPage.WIFI,
    "bluetooth" to SettingsPage.BLUETOOTH, "display" to SettingsPage.DISPLAY,
    "screen" to SettingsPage.DISPLAY, "language" to SettingsPage.LANGUAGE,
    "security" to SettingsPage.SECURITY, "hotspot" to SettingsPage.HOTSPOT,
    "sound" to SettingsPage.SOUND, "date" to SettingsPage.DATE,
    "accessibility" to SettingsPage.ACCESSIBILITY,
)
