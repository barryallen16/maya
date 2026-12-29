package app.maya.agent.rebuild

import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.UttSource


data class RebuildRequest(
    val text: String,
    val lang: Lang,
    val epoch: Long,
    val wantsSpeech: Boolean,
    val canSpeak: Boolean,
    val source: UttSource = UttSource.TYPED_DEBUG,
)

data class RebuildTurnResult(
    val status: String,
    val summary: String,
    val steps: Int,
    val spoken: Boolean,
    val followUp: Boolean,
    val logResult: Boolean,
    val trace: String,
)

object NoOpTelemetry : Telemetry {
    override fun emit(e: TelemetryEvent) = Unit
}

class SystemTurnClock : Clock {
    private val startMs = System.nanoTime()

    override fun nowMs(): Long = System.nanoTime() / 1_000_000L

    override fun elapsedMs(): Long = (System.nanoTime() - startMs) / 1_000_000L
}

class LegacyCancelToken(private val isCancelledNow: () -> Boolean) : CancelToken {
    override val isCancelled: Boolean get() = isCancelledNow()

    override fun throwIfCancelled() {
        if (isCancelled) throw java.util.concurrent.CancellationException("rebuild turn cancelled")
    }
}

val REBUILD_ALLOWLIST: Set<IntentId> = setOf(
    IntentId.OPEN_APP,
    IntentId.ALARM_SET,
    IntentId.TIMER_SET,
    IntentId.SETTINGS_PAGE,
    IntentId.TORCH,
)

fun rebuildLangFor(code: String?): Lang = when (code?.trim()?.lowercase()?.substringBefore('-')) {
    "ta" -> Lang.TA
    "hi" -> Lang.HI
    else -> Lang.EN
}
