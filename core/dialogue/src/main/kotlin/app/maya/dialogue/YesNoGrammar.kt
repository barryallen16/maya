package app.maya.dialogue

import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.text.Fillers

/** One confirmation answer after filler strip. Base design §6.3. */
sealed interface YesNoResult {
    /** Explicit yes; the only result that licenses execution. Base design §6.3 SAFE-1. */
    data object Yes : YesNoResult

    /** Any no-word or negation token. Base design §6.3. */
    data object No : YesNoResult

    /** Edit frame; the caller re-Decides and re-confirms from [raw]. Base design §6.3. */
    data class Edit(val raw: String) : YesNoResult

    /** Rising question or an answer outside the grammar; re-ask once. Base design §6.3. */
    data object Unclear : YesNoResult
}

/** Lines raised by the dialogue packet. Base design §6.3, §7 DLG-7. */
object DialogueLines {
    val ANSWER_REASK = LineSpec(PhraseId("DIALOGUE_ANSWER_REASK"))
    val CANCELLED = LineSpec(PhraseId("DIALOGUE_CANCELLED"))

    /** Honest limit line when an Ask repeats with `askCount >= 1`. Base design §7 DLG-7. */
    fun limit(slotWord: String): LineSpec =
        LineSpec(PhraseId("DIALOGUE_ASK_LIMIT"), mapOf("Name" to LineArg.Name(slotWord)))
}

/**
 * Yes/no grammar of base design §6.3. Strip fillers; an edit frame answers `Edit`; any no-word or
 * negation answers `No`; `Yes` only when every remaining token is a yes-word; a rising question or
 * anything else is `Unclear`. The vocabulary is shared across ta, Tanglish, en and hi.
 */
class YesNoGrammar {
    /** Classifies one answer in [lang]. */
    fun classify(text: String, lang: Lang): YesNoResult {
        val tokens = DialogueVocabulary.tokens(text)
        if (tokens.isEmpty()) return YesNoResult.Unclear
        val stripped = Fillers.stripFillers(tokens).map { DialogueVocabulary.collapse(it) }
        if (stripped.isEmpty()) return YesNoResult.Unclear
        EditGrammar.detect(text)?.let { return YesNoResult.Edit(text) }
        if (isRisingQuestion(text, stripped)) return YesNoResult.Unclear
        if (DialogueVocabulary.containsNoWord(stripped)) return YesNoResult.No
        if (DialogueVocabulary.allYes(stripped)) return YesNoResult.Yes
        return YesNoResult.Unclear
    }

    /** `haan?`, `enna?`, `what?`: the text carries a question mark and a rising word. */
    private fun isRisingQuestion(text: String, stripped: List<String>): Boolean =
        text.contains('?') && stripped.any {
            it in DialogueVocabulary.RISING_WORDS || it.startsWith("enna") || it.startsWith("what")
        }
}
