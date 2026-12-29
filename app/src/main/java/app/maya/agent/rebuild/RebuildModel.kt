package app.maya.agent.rebuild

import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.UttSource

/**
 * Debug rebuild bridge model. Pure Kotlin (no `android.*`) so the engine and its hook can be
 * unit-tested with fakes on the JVM; the Android adapters live in `AndroidRebuildLegs.kt`.
 */

/** One utterance offered to the rebuild pipeline; [canSpeak] is false when no API key is set. */
data class RebuildRequest(
    val text: String,
    val lang: Lang,
    val epoch: Long,
    val wantsSpeech: Boolean,
    val canSpeak: Boolean,
    val source: UttSource = UttSource.TYPED_DEBUG,
)

/** Outcome of one rebuild turn; the caller maps it to a legacy `Turn`. Null means "fall back to legacy". */
data class RebuildTurnResult(
    val status: String,
    val summary: String,
    val steps: Int,
    val spoken: Boolean,
    val followUp: Boolean,
    val logResult: Boolean,
    val trace: String,
)

/** Metadata-only no-op telemetry sink; the debug rebuild path records nothing with content (PRIV-1). */
object NoOpTelemetry : Telemetry {
    override fun emit(e: TelemetryEvent) = Unit
}

/** Monotonic wall clock for the turn scope; pure `System` calls only. */
class SystemTurnClock : Clock {
    private val startMs = System.nanoTime()

    override fun nowMs(): Long = System.nanoTime() / 1_000_000L

    override fun elapsedMs(): Long = (System.nanoTime() - startMs) / 1_000_000L
}

/** Cancellation token backed by the legacy `stopped` atomic and the conversation epoch. */
class LegacyCancelToken(private val isCancelledNow: () -> Boolean) : CancelToken {
    override val isCancelled: Boolean get() = isCancelledNow()

    override fun throwIfCancelled() {
        if (isCancelled) throw java.util.concurrent.CancellationException("rebuild turn cancelled")
    }
}

/** The closed allowlist of intents the debug rebuild path may handle. */
val REBUILD_ALLOWLIST: Set<IntentId> = setOf(
    IntentId.OPEN_APP,
    IntentId.ALARM_SET,
    IntentId.TIMER_SET,
    IntentId.SETTINGS_PAGE,
    IntentId.TORCH,
)

/** Legacy reply-language code to the contracts [Lang]; anything outside ta/hi is English. */
fun rebuildLangFor(code: String?): Lang = when (code?.trim()?.lowercase()?.substringBefore('-')) {
    "ta" -> Lang.TA
    "hi" -> Lang.HI
    else -> Lang.EN
}
