package app.maya.platform.noui

import app.maya.contracts.Evidence
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.orchestrator.router.NoUiResult

/**
 * Closed evidence kinds and phrase ids for the no-UI legs. Every id is registered in
 * `phrases/ids.json` with `owner: "platform:noui"`; base design §5.6, §6.2.
 */
object NoUiLines {
    /** `NOUI_APP_OPENED` with a `Name` argument (app label). */
    val APP_OPENED = PhraseId("NOUI_APP_OPENED")

    /** `NOUI_ALARM_SET` with a `Name` argument (formatted clock time). */
    val ALARM_SET = PhraseId("NOUI_ALARM_SET")

    /** `NOUI_TIMER_SET` with a `Name` argument (formatted duration). */
    val TIMER_SET = PhraseId("NOUI_TIMER_SET")

    /** `NOUI_SETTINGS_OPENED` with a `Name` argument (page label). */
    val SETTINGS_OPENED = PhraseId("NOUI_SETTINGS_OPENED")

    /** `NOUI_TORCH_ON` with no arguments. */
    val TORCH_ON = PhraseId("NOUI_TORCH_ON")

    /** `NOUI_TORCH_OFF` with no arguments. */
    val TORCH_OFF = PhraseId("NOUI_TORCH_OFF")

    /** `NOUI_FAILED` with a `Name` argument (why it failed, never user content). */
    val FAILED = PhraseId("NOUI_FAILED")
}

/** Closed [Evidence.ApiReadback] kinds for the no-UI legs; never a user value. */
object NoUiEvidence {
    const val APP_LAUNCH = "noui.apps.launch"
    const val ALARM = "noui.clock.alarm"
    const val TIMER = "noui.clock.timer"
    const val SETTINGS_PAGE = "noui.settings.page"
    const val TORCH = "noui.media.torch"
}

/** Spoken [LineSpec] for a `Name` argument; the phrase ids above are the only literal source. */
internal fun namedLine(id: PhraseId, name: String): LineSpec = LineSpec(id, mapOf("Name" to LineArg.Name(name)))

/** Verified success with closed API readback evidence and one phrase line. */
internal fun verified(kind: String, line: LineSpec): NoUiResult =
    NoUiResult.Verified(Evidence.ApiReadback(kind), line)

/** Honest failure: a no-UI leg never touches UI, so [screenRestored] stays true. */
internal fun failed(reason: FailReason, why: String): NoUiResult =
    NoUiResult.Failed(reason, namedLine(NoUiLines.FAILED, why), screenRestored = true)

/** An intent this leg does not implement, named after the closed intent id (never user content). */
internal fun unsupported(intent: IntentId): NoUiResult =
    failed(FailReason.PRECONDITION, intent.name.lowercase())
