package app.maya.understand.labeller

import app.maya.contracts.AnswerType
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.Slot
import app.maya.contracts.Utterance
import java.security.MessageDigest

/** The two parts of a labeller request: [prefix] is byte-stable across turns, [turn] varies. */
data class PromptParts(val prefix: String, val turn: String)

/** Per-turn context the labeller cannot read from the contracts dialogue state. */
data class LabellerContext(
    /** Labels of installed apps; all of them go into the prefix (never truncated). */
    val installedApps: List<String> = emptyList(),
    /** Candidate contact names; the turn part carries at most [LabellerPrompt.MAX_CONTACTS]. */
    val contactCandidates: List<String> = emptyList(),
    /** Taught personal facts; truncated to [LabellerPrompt.MAX_FACTS] × [LabellerPrompt.MAX_FACT_CHARS]. */
    val personalFacts: List<String> = emptyList(),
    /** Foreground package or label; "unknown" when absent. */
    val foregroundApp: String = "unknown",
)

/**
 * Builds the labeller request of base design §4.3.
 *
 * The prefix holds the rules, examples, the closed intent list (generated [IntentId]), every installed
 * app label and the taught facts (≤ [MAX_FACTS] × [MAX_FACT_CHARS] characters); it is built from
 * [LabellerContext] and never from the utterance, so two turns with the same context send the same
 * bytes. The turn part holds the utterance with character indices, at most [MAX_CONTACTS] candidate
 * contact names, the pending-question enum plus slot when one is pending, and the mock env markers
 * `Installed apps:` and `Foreground app:` that the Sarvam mock and the eval cassettes key on.
 */
object LabellerPrompt {
    const val MAX_FACTS: Int = 20
    const val MAX_FACT_CHARS: Int = 60
    const val MAX_CONTACTS: Int = 6

    /** `null` pending: the turn carries the "none" marker so the bytes stay deterministic. */
    fun build(u: Utterance, d: DialogueState, ctx: LabellerContext = LabellerContext()): PromptParts =
        PromptParts(prefix(ctx), turn(u, d, ctx))

    /** The byte-stable prefix: rules, examples, closed intents, installed apps, facts. */
    fun prefix(ctx: LabellerContext): String = buildString {
        append(RULES).append('\n')
        append(EXAMPLES).append('\n')
        append("Intents: ").append(intentList()).append('\n')
        append("Installed apps:\n").append(appLines(ctx.installedApps)).append('\n')
        append("Facts:\n").append(factLines(ctx.personalFacts)).append('\n')
    }

    /** The turn part: indexed utterance, contact candidates, pending question, env markers. */
    fun turn(u: Utterance, d: DialogueState, ctx: LabellerContext): String = buildString {
        append("Utterance: ").append(indexed(u.text)).append('\n')
        append("Contacts:\n").append(contactLines(ctx.contactCandidates)).append('\n')
        append("Pending question: ").append(pending(d)).append('\n')
        append("Foreground app: ").append(ctx.foregroundApp.ifBlank { "unknown" }).append('\n')
        append("Installed apps:\n").append(appLines(ctx.installedApps))
    }

    /** SHA-256 hex of the canonical prefix+turn text; identifies an eval record. */
    fun promptHash(parts: PromptParts): String =
        hex(MessageDigest.getInstance("SHA-256").digest((parts.prefix + "\n" + parts.turn).toByteArray()))

    /** The closed intent list as the generated [IntentId] order, plus the escape hatch. */
    fun intentList(): String = IntentId.entries.joinToString(", ") { it.name } + ", UNSUPPORTED"

    private fun indexed(text: String): String =
        text.mapIndexed { i, c -> "$i:$c" }.joinToString(" ")

    private fun appLines(labels: List<String>): String =
        if (labels.isEmpty()) "-" else labels.joinToString("\n") { "- $it" }

    private fun factLines(facts: List<String>): String {
        val kept = facts.take(MAX_FACTS).map { it.take(MAX_FACT_CHARS) }
        return if (kept.isEmpty()) "-" else kept.joinToString("\n") { "- $it" }
    }

    private fun contactLines(names: List<String>): String {
        val kept = names.take(MAX_CONTACTS)
        return if (kept.isEmpty()) "-" else kept.joinToString("\n") { "- $it" }
    }

    private fun pending(d: DialogueState): String {
        val p = d.pending ?: return "none"
        val expected = when (val t = p.expected) {
            AnswerType.YesNo -> "YesNo"
            AnswerType.ContactAns -> "ContactAns"
            AnswerType.TextAns -> "TextAns"
            is AnswerType.ChoiceAns -> "ChoiceAns(${t.n})"
            is AnswerType.SlotAns -> "SlotAns(${t.slot.name})"
        }
        return "${p.forIntent.name}/${p.slot?.name ?: "-"}/$expected"
    }

    private fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) out.append("%02x".format(b))
        return out.toString()
    }

    /** Slot ids the schema allows, so a `spans` key is a closed [Slot]. */
    internal val SLOT_NAMES: String = Slot.entries.joinToString(", ") { "\"${it.name}\"" }

    private val RULES: String = """
        You label one spoken command for an Android assistant. Reply with JSON only.
        Rules:
        - Each intent must be one of the closed intent ids below, or UNSUPPORTED.
        - Return one intent per asked action, in verb order; "order" is unique and in verb order.
        - "spans" maps a slot to [start,end) character indices into the utterance; copy the words
          exactly, never add a word the user did not say.
        - CONTENT is VERBATIM (the span is sent byte-exact) or INDIRECT (the span is a paraphrase
          and "rephrase" carries the sentence to send). INDIRECT always needs a non-empty
          "rephrase" in the same script class as the utterance; otherwise use VERBATIM.
        - A negated verb sets "negated": true.
        - "answerOnly": true means the user asked for information and no executor runs.
        - "named" maps a slot to a name code resolves (APP, PLACE_FROM, PLACE_TO).
        - "confidence" is 0..1 per intent.
        - Never invent a slot value; a missing slot is omitted.
    """.trimIndent()

    private val EXAMPLES: String = """
        Examples:
        Utterance: "0:R 1:a 2:v 3:i 4:  5:k 6:i 7:t 8:t 9:a 10:  11:s 12:a 13:a 14:p 15:a 16:d 17:u 18:  19:r 20:e 21:a 22:d 23:y 24:  25:n 26:u"
        {"intents":[{"intent":"MESSAGE_SEND","negated":false,"order":0,"spans":{"RECIPIENT":[0,4],"CONTENT":[11,24]},"contentMode":"VERBATIM","rephrase":null,"named":{},"confidence":0.9}],"answerOnly":false}
        Utterance: "0:w 1:e 2:a 3:t 4:h 5:e 6:r 7:  8:t 9:o 10:d 11:a 12:y"
        {"intents":[],"answerOnly":true}
        Utterance: "0:o 1:r 2:d 3:e 4:r 5:  6:a 7:  8:p 9:i 10:z 11:z 12:a"
        {"intents":[{"intent":"UNSUPPORTED","negated":false,"order":0,"spans":{},"contentMode":"NONE","rephrase":null,"named":{},"confidence":0.8}],"answerOnly":false}
    """.trimIndent()
}
