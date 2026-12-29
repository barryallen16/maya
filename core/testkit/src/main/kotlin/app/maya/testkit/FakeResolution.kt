package app.maya.testkit

import app.maya.contracts.ContactRef
import app.maya.contracts.DialogueState
import app.maya.contracts.EntityResolver
import app.maya.contracts.Grounding
import app.maya.contracts.GroundingGate
import app.maya.contracts.HeaderMatch
import app.maya.contracts.LabelledIntent
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.TurnCtx
import app.maya.contracts.Utterance

/** Scripted resolver returning [resolution] and [headerMatch], recording each call. */
class FakeEntityResolver(
    var resolution: (LabelledIntent) -> Resolution = { Resolution.Missing(it, Slot.RECIPIENT) },
    var headerMatch: HeaderMatch = HeaderMatch.MATCH,
) : EntityResolver {
    val resolved = mutableListOf<LabelledIntent>()
    val headerChecks = mutableListOf<Triple<ContactRef, String, PhoneNumber?>>()

    override fun resolve(li: LabelledIntent, u: Utterance, d: DialogueState, ctx: TurnCtx): Resolution {
        resolved += li
        return resolution(li)
    }

    override fun matchHeader(
        expected: ContactRef,
        headerText: String,
        resolvedNumber: PhoneNumber?,
    ): HeaderMatch {
        headerChecks += Triple(expected, headerText, resolvedNumber)
        return headerMatch
    }
}

/** Scripted grounding gate recording each check. */
class FakeGroundingGate(var result: Grounding = Grounding.Ok) : GroundingGate {
    val calls = mutableListOf<ResolvedIntent>()

    override fun check(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding {
        calls += ri
        return result
    }
}
