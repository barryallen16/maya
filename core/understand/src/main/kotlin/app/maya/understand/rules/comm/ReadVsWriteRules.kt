package app.maya.understand.rules.comm

import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.TurnCtx
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens

/**
 * Read-vs-write frame of base design §4.2 tier 2 (`ReadVsWrite`): "what did I send", "who did I call",
 * "read my new messages", "my call log" become MESSAGE_READ and never a write.
 *
 * A past-tense phrasing ("what did I send", "who did I call") is a read only when it is a question;
 * a write verb with no question never becomes a read. The family runs before the send/call frames so
 * the rules tier can never turn a past-tense read into a send.
 */
internal object ReadVsWriteRules : RuleFamily {
    private val READ_VERBS = setOf("read", "show", "tell", "padu", "padikka", "padichi", "padichu", "batao")
    private val WRITE_VERBS = setOf(
        "send", "text", "call", "reply", "message", "anuppu", "anuppunga", "pannu", "bhejo", "pannunga", "sent",
    )
    private val PAST = setOf("did", "sent", "sended", "called", "anuppinen", "already", "done")
    private val QUESTION_WORDS = setOf("what", "which", "who", "when", "how", "enna", "kya", "kaun")
    private val MESSAGE_NOUNS = setOf("message", "messages", "msg", "sms", "text", "whatsapp", "chat")
    private val CALL_NOUNS = setOf("call", "calls", "calllog", "call-log", "log", "history")

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.latin.isEmpty()) return emptyList()
        val question = t.u.text.contains('?') || t.latin.any { it in QUESTION_WORDS }
        val pastWrite = t.latin.any { it in PAST } && t.latin.any { it in WRITE_VERBS }
        val readVerb = t.latin.any { it in READ_VERBS }
        val messageNoun = t.latin.any { it in MESSAGE_NOUNS }
        val callLog = t.latin.any { it in setOf("calllog", "call-log", "log", "history") }

        val readsMessages = (readVerb && messageNoun) || (pastWrite && question)
        val readsCalls = callLog || (readVerb && t.latin.any { it in CALL_NOUNS })
        if (readsMessages || readsCalls) return listOf(RuleLabel.intent(IntentId.MESSAGE_READ))
        return emptyList()
    }
}
