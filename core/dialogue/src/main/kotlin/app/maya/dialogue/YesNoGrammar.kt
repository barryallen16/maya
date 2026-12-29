package app.maya.dialogue

import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.text.Fillers

sealed interface YesNoResult {
    data object Yes : YesNoResult

    data object No : YesNoResult

    data class Edit(val raw: String) : YesNoResult

    data object Unclear : YesNoResult
}

object DialogueLines {
    val ANSWER_REASK = LineSpec(PhraseId("DIALOGUE_ANSWER_REASK"))
    val CANCELLED = LineSpec(PhraseId("DIALOGUE_CANCELLED"))

    fun limit(slotWord: String): LineSpec =
        LineSpec(PhraseId("DIALOGUE_ASK_LIMIT"), mapOf("Name" to LineArg.Name(slotWord)))
}

class YesNoGrammar {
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

    private fun isRisingQuestion(text: String, stripped: List<String>): Boolean =
        text.contains('?') && stripped.any {
            it in DialogueVocabulary.RISING_WORDS || it.startsWith("enna") || it.startsWith("what")
        }
}
