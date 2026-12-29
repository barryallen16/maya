package app.maya.agent.rebuild

import app.maya.contracts.DialogueState
import app.maya.contracts.TurnCtx
import app.maya.contracts.Understander
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance
import app.maya.understand.cascade.UnderstandCascade
import app.maya.understand.rules.RuleTier

class RuleUnderstander(
    private val cascade: UnderstandCascade = UnderstandCascade(
        rules = RuleTier(),
        router = null,
        labeller = null,
        planCache = null,
    ),
) : Understander {
    override fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding =
        cascade.understand(u, d, ctx)
}
