package app.maya.testkit

import app.maya.contracts.Decision
import app.maya.contracts.DeviceEnv
import app.maya.contracts.DialogueManager
import app.maya.contracts.DialogueState
import app.maya.contracts.DialogueStep
import app.maya.contracts.Grounding
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.PolicyEngine
import app.maya.contracts.RefuseReason
import app.maya.contracts.Resolution
import app.maya.contracts.TurnCtx
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance

/** Scripted policy engine returning [result] and recording each decision request. */
class FakePolicyEngine(
    var result: Decision = Decision.Refuse(RefuseReason.UNGROUNDED, LineSpec(PhraseId("test.refused"))),
) : PolicyEngine {
    val calls = mutableListOf<Resolution>()

    override fun decide(r: Resolution, g: Grounding?, u: Utterance, d: DialogueState, env: DeviceEnv): Decision {
        calls += r
        return result
    }
}

/** Scripted dialogue manager delegating to the three scripted transitions and recording inputs. */
class FakeDialogueManager(
    var understandingStep: (DialogueState, Utterance, Understanding) -> DialogueStep = { d, _, x ->
        DialogueStep.Continue(d, (x as? Understanding.Labels)?.items ?: emptyList())
    },
    var decisionState: (DialogueState, Decision) -> DialogueState = { d, _ -> d },
    var outcomeState: (DialogueState, Outcome) -> DialogueState = { d, _ -> d },
) : DialogueManager {
    val understandingCalls = mutableListOf<Understanding>()
    val decisionCalls = mutableListOf<Decision>()
    val outcomeCalls = mutableListOf<Outcome>()

    override fun onUnderstanding(d: DialogueState, u: Utterance, x: Understanding): DialogueStep {
        understandingCalls += x
        return understandingStep(d, u, x)
    }

    override fun onDecision(d: DialogueState, dec: Decision): DialogueState {
        decisionCalls += dec
        return decisionState(d, dec)
    }

    override fun onOutcome(d: DialogueState, o: Outcome): DialogueState {
        outcomeCalls += o
        return outcomeState(d, o)
    }
}
