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

sealed interface ConfirmOutcome {
    data class Approved(val ri: ResolvedIntent) : ConfirmOutcome

    data class Cancelled(val line: LineSpec) : ConfirmOutcome

    data class Redecided(val decision: Decision) : ConfirmOutcome
}

class ConfirmFlow(
    private val overlay: OverlayPort,
    private val confirm: ConfirmPort,
    private val sos: (ResolvedIntent) -> Boolean,
    private val redecide: (Utterance, DialogueState, TurnCtx) -> Decision,
) {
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
