package app.maya.platform.noui

import app.maya.contracts.Evidence
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.orchestrator.router.NoUiResult

object NoUiLines {
    val APP_OPENED = PhraseId("NOUI_APP_OPENED")

    val ALARM_SET = PhraseId("NOUI_ALARM_SET")

    val TIMER_SET = PhraseId("NOUI_TIMER_SET")

    val SETTINGS_OPENED = PhraseId("NOUI_SETTINGS_OPENED")

    val TORCH_ON = PhraseId("NOUI_TORCH_ON")

    val TORCH_OFF = PhraseId("NOUI_TORCH_OFF")

    val FAILED = PhraseId("NOUI_FAILED")
}

object NoUiEvidence {
    const val APP_LAUNCH = "noui.apps.launch"
    const val ALARM = "noui.clock.alarm"
    const val TIMER = "noui.clock.timer"
    const val SETTINGS_PAGE = "noui.settings.page"
    const val TORCH = "noui.media.torch"
}

internal fun namedLine(id: PhraseId, name: String): LineSpec = LineSpec(id, mapOf("Name" to LineArg.Name(name)))

internal fun verified(kind: String, line: LineSpec): NoUiResult =
    NoUiResult.Verified(Evidence.ApiReadback(kind), line)

internal fun failed(reason: FailReason, why: String): NoUiResult =
    NoUiResult.Failed(reason, namedLine(NoUiLines.FAILED, why), screenRestored = true)

internal fun unsupported(intent: IntentId): NoUiResult =
    failed(FailReason.PRECONDITION, intent.name.lowercase())
