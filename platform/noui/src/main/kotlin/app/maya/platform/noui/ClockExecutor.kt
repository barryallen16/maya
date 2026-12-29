package app.maya.platform.noui

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import app.maya.contracts.DeviceEnv
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.PhraseId
import app.maya.contracts.Preflight
import app.maya.contracts.RefuseReason
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult

/**
 * `noui.clock` leg for base design §5.6, A4/A5: `ALARM_SET` and `TIMER_SET` through the
 * `AlarmClock` intents with `EXTRA_SKIP_UI`. The intent must resolve to a handler before it is
 * started; an unresolvable clock app or a missing slot is an honest failure.
 */
class ClockExecutor(private val context: Context) : NoUiExecutor {
    override val id: ExecutorId = ExecutorId(CLOCK_ID)

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight {
        val planned = plan(ri) as? ClockPlan.Ready ?: return Preflight.Blocked(RefuseReason.NOT_A_CAPABILITY, null)
        return if (resolves(planned.intent)) Preflight.Ok else Preflight.Blocked(RefuseReason.NOT_A_CAPABILITY, null)
    }

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        val planned = when (val p = plan(ri)) {
            is ClockPlan.Ready -> p
            is ClockPlan.Bad -> return failed(FailReason.PRECONDITION, p.why)
            null -> return unsupported(ri.intent)
        }
        if (!resolves(planned.intent)) return failed(FailReason.TARGET_NOT_FOUND, "no clock app answered")
        return try {
            context.startActivity(planned.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            verified(planned.evidence, namedLine(planned.line, planned.name))
        } catch (e: Exception) {
            failed(FailReason.EXCEPTION, "the clock app did not answer")
        }
    }

    private fun resolves(intent: Intent): Boolean =
        context.packageManager.resolveActivity(intent, 0) != null

    private fun plan(ri: ResolvedIntent): ClockPlan? = when (ri.intent) {
        IntentId.ALARM_SET -> {
            val clock = ClockArgs.clockOf(ri) ?: return ClockPlan.Bad("the alarm time was not understood")
            ClockPlan.Ready(
                alarmIntent(clock.hour, clock.minute), NoUiEvidence.ALARM, NoUiLines.ALARM_SET,
                ClockArgs.formatClock(clock.hour, clock.minute),
            )
        }
        IntentId.TIMER_SET -> {
            val ms = ClockArgs.durationMsOf(ri) ?: return ClockPlan.Bad("the timer duration was not understood")
            ClockPlan.Ready(
                timerIntent(ClockArgs.timerSeconds(ms)), NoUiEvidence.TIMER, NoUiLines.TIMER_SET,
                ClockArgs.formatDuration(ms),
            )
        }
        else -> null
    }
}

/** One planned clock request, or the honest reason the slots did not form one. */
private sealed interface ClockPlan {
    data class Ready(val intent: Intent, val evidence: String, val line: PhraseId, val name: String) : ClockPlan
    data class Bad(val why: String) : ClockPlan
}

/** `noui.clock` rule id named by `policy/capabilities.json`. */
internal const val CLOCK_ID = "noui.clock"

/** `AlarmClock.ACTION_SET_ALARM` with `EXTRA_SKIP_UI`; no content message is carried. */
// shortcut: no clock package is pinned (the registry's clockPackage needs account prefs), the
// resolveActivity check gates it; upgrade when clockPackage lands in AccountPrefsData.
internal fun alarmIntent(hour: Int, minute: Int): Intent =
    Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, minute)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

/** `AlarmClock.ACTION_SET_TIMER` with the length in seconds; no content message is carried. */
internal fun timerIntent(seconds: Int): Intent =
    Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
