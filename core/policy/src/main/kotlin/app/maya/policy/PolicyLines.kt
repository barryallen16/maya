package app.maya.policy

import app.maya.contracts.Grant
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.contracts.RefuseReason
import app.maya.contracts.Slot

/**
 * Phrase ids emitted by PolicyEngine and their declared arguments. Every id here is registered in
 * `phrases/ids.json` with `owner: "policy"`. Base design §3.5, §4.5.
 */
object PolicyLines {
    val REFUSE_MONEY = PhraseId("POLICY_REFUSE_MONEY")
    val REFUSE_DESTRUCTIVE = PhraseId("POLICY_REFUSE_DESTRUCTIVE")
    val REFUSE_SELF_DISABLE = PhraseId("POLICY_REFUSE_SELF_DISABLE")
    val REFUSE_NOT_A_CAPABILITY = PhraseId("POLICY_REFUSE_NOT_A_CAPABILITY")
    val REFUSE_NEGATED = PhraseId("POLICY_REFUSE_NEGATED")
    val REFUSE_UNGROUNDED = PhraseId("POLICY_REFUSE_UNGROUNDED")
    val REFUSE_NOT_SHIPPED = PhraseId("POLICY_REFUSE_NOT_SHIPPED")
    val REFUSE_NOT_INSTALLED = PhraseId("POLICY_REFUSE_NOT_INSTALLED")
    val REFUSE_NEEDS_GRANT = PhraseId("POLICY_REFUSE_NEEDS_GRANT")
    val REFUSE_NO_NETWORK = PhraseId("POLICY_REFUSE_NO_NETWORK")
    val REFUSE_LOCKED = PhraseId("POLICY_REFUSE_LOCKED")

    val ASK_SLOT = PhraseId("POLICY_ASK_SLOT")
    val ASK_HEARD_NOT_FOUND = PhraseId("POLICY_ASK_HEARD_NOT_FOUND")
    val CLARIFY_CHOICE = PhraseId("POLICY_CLARIFY_CHOICE")

    val CONFIRM_GENERIC = PhraseId("POLICY_CONFIRM_GENERIC")

    /** Refusal line for [reason]; [arg] carries the grant or app name when the reason needs one. */
    fun refuse(reason: RefuseReason, arg: String? = null): LineSpec {
        val (id, argName) = when (reason) {
            RefuseReason.MONEY -> REFUSE_MONEY to null
            RefuseReason.DESTRUCTIVE -> REFUSE_DESTRUCTIVE to null
            RefuseReason.SELF_DISABLE -> REFUSE_SELF_DISABLE to null
            RefuseReason.NOT_A_CAPABILITY -> REFUSE_NOT_A_CAPABILITY to null
            RefuseReason.NEGATED -> REFUSE_NEGATED to null
            RefuseReason.UNGROUNDED -> REFUSE_UNGROUNDED to null
            RefuseReason.NOT_SHIPPED -> REFUSE_NOT_SHIPPED to null
            RefuseReason.NOT_INSTALLED -> REFUSE_NOT_INSTALLED to "name"
            RefuseReason.NEEDS_GRANT -> REFUSE_NEEDS_GRANT to "grant"
            RefuseReason.NO_NETWORK -> REFUSE_NO_NETWORK to null
            RefuseReason.LOCKED -> REFUSE_LOCKED to null
            RefuseReason.UNSUPPORTED_IN_APP, RefuseReason.NOISE -> REFUSE_NOT_A_CAPABILITY to null
        }
        val args = if (argName != null && arg != null) mapOf(argName to LineArg.Name(arg)) else emptyMap()
        return LineSpec(id, args)
    }

    /** Refusal line naming the missing grant. Base design §4.5. */
    fun needsGrant(grant: Grant): LineSpec = LineSpec(REFUSE_NEEDS_GRANT, mapOf("grant" to LineArg.Name(grant.name)))

    /** Ask line for one missing slot. Base design §3.5 row 5. */
    fun ask(slot: Slot): LineSpec = LineSpec(ASK_SLOT, mapOf("slot" to LineArg.Name(slot.name)))
}
