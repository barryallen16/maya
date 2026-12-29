package app.maya.policy.engine

import app.maya.contracts.AnswerType
import app.maya.contracts.Capability
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.Decision
import app.maya.contracts.DeviceEnv
import app.maya.contracts.DialogueState
import app.maya.contracts.Grant
import app.maya.contracts.Grounding
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.MessageChannel
import app.maya.contracts.PolicyEngine
import app.maya.contracts.RefuseReason
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Risk
import app.maya.contracts.RiskRule
import app.maya.contracts.Slot
import app.maya.contracts.Utterance
import app.maya.contracts.Value
import app.maya.policy.PolicyLines
import app.maya.policy.registry.CapabilityRegistry

/** Default PolicyEngine: §3.5 precedence rows in order, first match wins, plus §4.5 feasibility. */
class DefaultPolicyEngine(private val registry: CapabilityRegistry) : PolicyEngine {
    override fun decide(
        r: Resolution,
        g: Grounding?,
        u: Utterance,
        d: DialogueState,
        env: DeviceEnv,
    ): Decision = when (r) {
        // (1) The label is negated before the resolution is used.
        is Resolution.Resolved -> decideResolved(r.ri, g, env)
        is Resolution.Missing, is Resolution.NotFound, is Resolution.Ambiguous, is Resolution.NotInstalled ->
            decideUnresolved(r, u, env)
    }

    private fun decideResolved(ri: ResolvedIntent, g: Grounding?, env: DeviceEnv): Decision {
        // (1) negated → Refuse(NEGATED)
        if (ri.label.negated) return Decision.Refuse(RefuseReason.NEGATED, PolicyLines.refuse(RefuseReason.NEGATED))
        // (2) unknown intent → Refuse(NOT_A_CAPABILITY)
        val cap = registry.capabilityOrNull(ri.intent)
            ?: return Decision.Refuse(RefuseReason.NOT_A_CAPABILITY, PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY))
        // (2) risk REFUSE or unknown intent → Refuse(MONEY|DESTRUCTIVE|SELF_DISABLE|NOT_A_CAPABILITY)
        refuseForRisk(cap, ri.intent)?.let { return it }
        // (3) grounding violation → Refuse(UNGROUNDED)
        if (g is Grounding.Violation) return Decision.Refuse(RefuseReason.UNGROUNDED, PolicyLines.refuse(RefuseReason.UNGROUNDED))
        // (4) unshipped / NotInstalled → Refuse(NOT_SHIPPED|NOT_INSTALLED)
        if (!registry.isShipped(ri.intent)) return Decision.Refuse(RefuseReason.NOT_SHIPPED, PolicyLines.refuse(RefuseReason.NOT_SHIPPED))
        // (7) feasibility failure → Refuse(NEEDS_GRANT|NO_NETWORK|LOCKED|NOT_INSTALLED)
        feasibility(cap, ri, env)?.let { return it }
        // (8) Proceed, confirm per riskRule on env.speakerOn
        val risk = confirmRisk(cap, env)
        val confirm = if (risk == Risk.CONFIRM_EACH) confirmSpec(cap, ri) else null
        return Decision.Proceed(ri, confirm)
    }

    private fun decideUnresolved(r: Resolution, u: Utterance, env: DeviceEnv): Decision {
        val label: LabelledIntent = when (r) {
            is Resolution.Missing -> r.label
            is Resolution.NotFound -> r.label
            is Resolution.Ambiguous -> r.label
            is Resolution.NotInstalled -> r.label
            is Resolution.Resolved -> error("handled by decideResolved")
        }
        // (2) unknown intent → Refuse(NOT_A_CAPABILITY)
        val cap = registry.capabilityOrNull(label.intent)
            ?: return Decision.Refuse(RefuseReason.NOT_A_CAPABILITY, PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY))
        // (2) a REFUSE row never asks or clarifies.
        refuseForRisk(cap, label.intent)?.let { return it }
        // (4) an unshipped capability refuses rather than asking.
        if (!registry.isShipped(label.intent)) {
            return Decision.Refuse(RefuseReason.NOT_SHIPPED, PolicyLines.refuse(RefuseReason.NOT_SHIPPED))
        }
        return when (r) {
            is Resolution.Missing -> Decision.Ask(r.slot, PolicyLines.ask(r.slot), expectedFor(r.slot))
            is Resolution.NotFound -> {
                val heard = if (r.heard.inRange(u.text.length)) r.heard.substringOf(u.text) else ""
                val line = LineSpec(
                    PolicyLines.ASK_HEARD_NOT_FOUND,
                    mapOf("slot" to LineArg.Name(r.slot.name), "heard" to LineArg.Verbatim(heard)),
                )
                Decision.Ask(r.slot, line, expectedFor(r.slot))
            }
            // (6) Ambiguous → Clarify (≤ 3 candidates)
            is Resolution.Ambiguous -> {
                val candidates = r.candidates.sortedByDescending { it.score }.take(3)
                val line = LineSpec(
                    PolicyLines.CLARIFY_CHOICE,
                    mapOf("slot" to LineArg.Name(r.slot.name), "n" to LineArg.Num(candidates.size)),
                )
                Decision.Clarify(r.slot, candidates, line)
            }
            is Resolution.NotInstalled -> Decision.Refuse(
                RefuseReason.NOT_INSTALLED,
                LineSpec(PolicyLines.REFUSE_NOT_INSTALLED, mapOf("name" to LineArg.Name(r.appName))),
            )
            is Resolution.Resolved -> error("handled by decideResolved")
        }
    }

    /** Row 2: REFUSE capabilities map to their refusal reason. */
    private fun refuseForRisk(cap: Capability, intent: IntentId): Decision.Refuse? {
        val refused = when (val rule = cap.riskRule) {
            is RiskRule.Always -> rule.risk == Risk.REFUSE
            is RiskRule.WhenSpeakerOn -> false
        }
        if (!refused) return null
        val reason = when (intent) {
            IntentId.PAYMENT -> RefuseReason.MONEY
            IntentId.SELF_DISABLE -> RefuseReason.SELF_DISABLE
            else -> RefuseReason.DESTRUCTIVE
        }
        return Decision.Refuse(reason, PolicyLines.refuse(reason))
    }

    /** §4.5 feasibility in order: shipped → installed → grants → network → unlock → location. */
    private fun feasibility(cap: Capability, ri: ResolvedIntent, env: DeviceEnv): Decision.Refuse? {
        if (!registry.isShipped(ri.intent)) return Decision.Refuse(RefuseReason.NOT_SHIPPED, PolicyLines.refuse(RefuseReason.NOT_SHIPPED))
        val app = (ri.args[Slot.APP]?.value as? Value.App)?.ref
        if (app != null && env.installed.launchable().none { it.pkg == app.pkg } && !env.installed.isEnabled(app.pkg)) {
            return Decision.Refuse(RefuseReason.NOT_INSTALLED, PolicyLines.refuse(RefuseReason.NOT_INSTALLED, app.label))
        }
        for (grant in cap.grants) {
            if (grant !in env.grants) return Decision.Refuse(RefuseReason.NEEDS_GRANT, PolicyLines.needsGrant(grant))
        }
        if (ri.needsGps) {
            for (grant in cap.gpsGrants) {
                if (grant !in env.grants) return Decision.Refuse(RefuseReason.NEEDS_GRANT, PolicyLines.needsGrant(grant))
            }
        }
        if (cap.needsNetwork && !env.online) return Decision.Refuse(RefuseReason.NO_NETWORK, PolicyLines.refuse(RefuseReason.NO_NETWORK))
        if (cap.needsUnlock && env.locked) return Decision.Refuse(RefuseReason.LOCKED, PolicyLines.refuse(RefuseReason.LOCKED))
        if (ri.needsGps && !env.locationOn) {
            return Decision.Refuse(RefuseReason.NEEDS_GRANT, PolicyLines.needsGrant(Grant.LOCATION))
        }
        return null
    }

    /** Confirm risk per capability rule on `env.speakerOn`; WhenSpeakerOn resolves both arms. */
    private fun confirmRisk(cap: Capability, env: DeviceEnv): Risk = when (val rule = cap.riskRule) {
        is RiskRule.Always -> rule.risk
        is RiskRule.WhenSpeakerOn -> if (env.speakerOn) rule.onSpeaker else rule.base
    }

    /** §4.5 ConfirmSpec: reads back the args and the policy defaults, per target. */
    private fun confirmSpec(cap: Capability, ri: ResolvedIntent): ConfirmSpec {
        val readBack = ri.args.keys.toList() + cap.policyDefaults.keys.filter { it !in ri.args }
        val card = ConfirmCard(
            appName = appDisplayName(ri),
            channel = (ri.args[Slot.CHANNEL]?.value as? Value.Channel)?.c,
            recipient = recipient(ri),
            content = (ri.args[Slot.CONTENT]?.value as? Value.Text)?.s,
            items = listOfNotNull((ri.args[Slot.RIDE_CATEGORY]?.value as? Value.Text)?.s),
            total = null,
            payment = (ri.args[Slot.PAYMENT]?.value as? Value.Text)?.s
                ?: (cap.policyDefaults[Slot.PAYMENT] as? Value.Text)?.s,
        )
        val line = LineSpec(
            PolicyLines.CONFIRM_GENERIC,
            mapOf("summary" to LineArg.Name(card.recipient ?: card.appName)),
        )
        return ConfirmSpec(line, card, perTarget = true, readBack = readBack, windowMs = CONFIRM_WINDOW_MS)
    }

    private fun recipient(ri: ResolvedIntent): String? {
        (ri.args[Slot.RECIPIENT]?.value as? Value.Contact)?.ref?.let { return it.displayName }
        return (ri.args[Slot.NUMBER]?.value as? Value.Number)?.n?.e164
    }

    /**
     * PRIV-5: the card shows a real app display name, never an internal IntentId name. The resolved
     * app label wins; a message channel names its app; the rest come from the capability's app.
     */
    private fun appDisplayName(ri: ResolvedIntent): String {
        (ri.args[Slot.APP]?.value as? Value.App)?.ref?.label?.let { return it }
        (ri.args[Slot.CHANNEL]?.value as? Value.Channel)?.let { return channelApp(it.c) }
        return appDisplayFor(ri.intent)
    }

    private fun channelApp(channel: MessageChannel): String = when (channel) {
        MessageChannel.WHATSAPP -> "WhatsApp"
        MessageChannel.SMS -> "SMS"
    }

    private fun appDisplayFor(intent: IntentId): String = when (intent) {
        IntentId.CALL, IntentId.CALL_ANSWER, IntentId.CALL_DECLINE, IntentId.CALL_END, IntentId.CALL_SPEAKER -> "Phone"
        IntentId.MESSAGE_SEND, IntentId.MESSAGE_READ, IntentId.MESSAGE_REPLY -> "Messages"
        IntentId.WHATSAPP_CALL, IntentId.WA_MEDIA_SEND -> "WhatsApp"
        IntentId.ALARM_SET, IntentId.TIMER_SET, IntentId.REMINDER_SET, IntentId.ALARM_DISMISS,
        IntentId.ALARM_SNOOZE, IntentId.TIMER_CANCEL, IntentId.ALARM_CANCEL -> "Clock"
        IntentId.MEDIA_TRANSPORT, IntentId.MEDIA_PLAY_QUERY -> "Media"
        IntentId.NAV_ETA, IntentId.NAV_DIRECTIONS, IntentId.NAV_HOME, IntentId.MAPS_START -> "Maps"
        IntentId.RIDE_FARES, IntentId.RIDE_BOOK -> "Rapido"
        IntentId.FOOD_CART -> "Swiggy"
        IntentId.IG_DM -> "Instagram"
        IntentId.METRO_TICKET -> "Metro"
        IntentId.TASKS_CHECK, IntentId.TASKS_READ -> "Tasks"
        IntentId.SETTINGS_PAGE, IntentId.VOLUME, IntentId.TORCH, IntentId.CONNECTIVITY_TOGGLE -> "Settings"
        IntentId.OPEN_APP, IntentId.CLOSE_APP -> "Apps"
        IntentId.SCREEN_READ, IntentId.SCREEN_NUMBERS, IntentId.SCREEN_TAP_NUMBER -> "Screen"
        else -> "Maya"
    }

    private fun expectedFor(slot: Slot): AnswerType = when (slot) {
        Slot.CONTENT -> AnswerType.TextAns
        Slot.RECIPIENT, Slot.NUMBER -> AnswerType.ContactAns
        Slot.CHOICE -> AnswerType.ChoiceAns(3)
        else -> AnswerType.SlotAns(slot)
    }

    companion object {
        /** Confirmation window for a CONFIRM_EACH capability. Base design §6.3. */
        const val CONFIRM_WINDOW_MS = 8000
    }
}
