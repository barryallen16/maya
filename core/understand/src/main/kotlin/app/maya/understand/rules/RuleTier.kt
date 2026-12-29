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

/**
 * Tier-2 rule cascade of base design §4.2 (`RuleParsers`, zero model calls).
 *
 * The families run in the order the design lists them: the SOS and control whole-utterance pre-checks
 * run first, then the frame families — read-vs-write, teach, message/call, alarm/timer, device. The
 * noise floor abstains on an empty or filler-only transcript, and the script check accepts Tamil
 * script even when the STT tag says "ml-IN" (ScriptDetector, never the tag). Every label has
 * `source = LabelSource.RULE` and confidence 1.0; a tier that owns nothing returns
 * [TierResult.Abstain] so the next cascade tier runs.
 */
class RuleTier : UnderstandTier {
    override val source: LabelSource = LabelSource.RULE

    override fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult {
        if (!accepts(u)) return TierResult.Abstain
        val items: List<LabelledIntent> = RuleBook(FAMILIES).label(u, d, ctx)
        return if (items.isEmpty()) TierResult.Abstain else TierResult.Labelled(items)
    }

    /**
     * Noise floor of §4.2: an empty transcript, every token a filler, or a script outside the user's
     * languages abstains. Tamil script is always accepted even tagged "ml-IN"; the STT tag is only a
     * hint and never decides the script class.
     */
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
