package app.maya.orchestrator.confirm

import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.Decision
import app.maya.contracts.DialogueState
import app.maya.contracts.LineSpec
import app.maya.contracts.OverlayPort
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx
import app.maya.contracts.Utterance
import app.maya.dialogue.DialogueLines

/** What one confirm produced after the card, prompt, handOff and yes/no grammar. Base design §6.3. */
sealed interface ConfirmOutcome {
    /** Spoken YES in this turn and epoch; only this licenses the executor call. Base design §6.3 SAFE-1. */
    data class Approved(val ri: ResolvedIntent) : ConfirmOutcome

    /** NO, silence, unclear twice, or a cancel word; the turn ends with [line], no executor call. */
    data class Cancelled(val line: LineSpec) : ConfirmOutcome

    /** An edit frame re-Decided to a non-Proceed [decision]; the orchestrator applies it. */
    data class Redecided(val decision: Decision) : ConfirmOutcome
}

/**
 * §6.3 confirm flow: card → prompt → handOff → listen → grammar. The card is shown before the
 * prompt and hidden at the end of every path. YES is the only result that licenses execution;
 * NO, silence and a twice-unclear answer are NO; Unclear re-asks once and a second re-ask is
 * allowed only for SOS. An edit frame re-Decides and re-confirms without a pre-approval.
 *
 * Prompt, handOff and the YES_NO listen are encapsulated by [ConfirmPort]; the orchestrator only
 * shows and hides the card around it. Each target and queued step gets its own confirm call.
 */
class ConfirmFlow(
    private val overlay: OverlayPort,
    private val confirm: ConfirmPort,
    private val sos: (ResolvedIntent) -> Boolean,
    private val redecide: (Utterance, DialogueState, TurnCtx) -> Decision,
) {
    /**
     * Runs one confirm for [ri]/[spec]. Unclear re-asks once (a second re-ask is allowed only
     * when [sos] reports true); NO, silence and Unclear twice end in a cancel line.
     */
    fun confirm(
        ri: ResolvedIntent,
        spec: ConfirmSpec,
        d: DialogueState,
        ctx: TurnCtx,
    ): ConfirmOutcome {
        var currentRi = ri
        var currentSpec = spec
        var asks = 0
        while (true) {
            if (ctx.cancel.isCancelled) return ConfirmOutcome.Cancelled(DialogueLines.CANCELLED)
            overlay.showCard(currentSpec.card)
            try {
                when (val r = confirm.confirm(currentSpec, d.lang, ctx)) {
                    ConfirmResult.Yes -> return ConfirmOutcome.Approved(currentRi)
                    ConfirmResult.No, ConfirmResult.Silence ->
                        return ConfirmOutcome.Cancelled(DialogueLines.CANCELLED)
                    is ConfirmResult.Edit -> {
                        val next = redecide(r.u, d, ctx)
                        if (next !is Decision.Proceed) return ConfirmOutcome.Redecided(next)
                        currentRi = next.ri
                        currentSpec = next.confirm ?: return ConfirmOutcome.Approved(next.ri)
                    }
                    ConfirmResult.Unclear -> {
                        asks += 1
                        if (asks >= 2 && !sos(currentRi)) return ConfirmOutcome.Cancelled(DialogueLines.CANCELLED)
                        if (asks >= 3) return ConfirmOutcome.Cancelled(DialogueLines.CANCELLED)
                    }
                }
            } finally {
                overlay.hideCard()
            }
        }
    }
}
