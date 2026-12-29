package app.maya.testkit

import app.maya.contracts.DialogueState
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.SpanCheck
import app.maya.contracts.SpanVerifier
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.UnderstandTier
import app.maya.contracts.Understander
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance

/** Returns scripted [Understanding] and records calls. */
class FakeUnderstander(
    var result: Understanding = Understanding.Labels(emptyList()),
) : Understander {
    val calls = mutableListOf<Triple<Utterance, DialogueState, TurnCtx>>()

    override fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding {
        calls += Triple(u, d, ctx)
        return result
    }
}

/** Scripted cascade tier with fixed [source]. */
class FakeUnderstandTier(
    override val source: LabelSource = LabelSource.RULE,
    var result: TierResult = TierResult.Abstain,
) : UnderstandTier {
    val calls = mutableListOf<Utterance>()

    override fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult {
        calls += u
        return result
    }
}

/** Scripted span verifier recording each check; defaults to accepting all items. */
class FakeSpanVerifier(
    var result: (List<LabelledIntent>) -> SpanCheck = { SpanCheck.Ok(it) },
) : SpanVerifier {
    val calls = mutableListOf<Pair<Utterance, List<LabelledIntent>>>()

    override fun verify(u: Utterance, d: DialogueState, items: List<LabelledIntent>): SpanCheck {
        calls += u to items
        return result(items)
    }
}
