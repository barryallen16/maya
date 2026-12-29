package app.maya.understand.rules

import app.maya.contracts.DialogueState
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.Script
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.UnderstandTier
import app.maya.contracts.Utterance
import app.maya.text.ScriptDetector
import app.maya.understand.rules.comm.CallMessageRules
import app.maya.understand.rules.comm.ReadVsWriteRules
import app.maya.understand.rules.comm.TeachRules
import app.maya.understand.rules.control.ControlRules
import app.maya.understand.rules.control.SosRules
import app.maya.understand.rules.device.DeviceRules
import app.maya.understand.rules.time.AlarmTimerRules

class RuleTier : UnderstandTier {
    override val source: LabelSource = LabelSource.RULE

    override fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult {
        if (!accepts(u)) return TierResult.Abstain
        val items: List<LabelledIntent> = RuleBook(FAMILIES).label(u, d, ctx)
        return if (items.isEmpty()) TierResult.Abstain else TierResult.Labelled(items)
    }

    private fun accepts(u: Utterance): Boolean {
        val text = u.text.trim()
        if (text.isEmpty()) return false
        val detected = ScriptDetector.detect(text)
        if (detected == Script.OTHER) return false
        if (detected == Script.TAMIL) return true
        return when (u.lang) {
            Lang.TA -> detected == Script.LATIN || detected == Script.MIXED
            Lang.EN -> detected == Script.LATIN || detected == Script.MIXED
            Lang.HI -> detected == Script.DEVANAGARI || detected == Script.LATIN || detected == Script.MIXED
        }
    }

    private companion object {
        val FAMILIES: List<RuleFamily> = listOf(
            SosRules,
            ControlRules,
            ReadVsWriteRules,
            TeachRules,
            CallMessageRules,
            AlarmTimerRules,
            DeviceRules,
        )
    }
}
