package app.maya.orchestrator.turn

import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

/** Phrase ids owned by `core:orchestrator` in `phrases/ids.json`; never inline literals. Base design §6.2. */
object OrchestratorLines {
    /** Answer-only line; the only text the orchestrator itself speaks verbatim. */
    fun answer(text: String): LineSpec =
        LineSpec(PhraseId("ANSWER"), mapOf("Verbatim" to LineArg.Verbatim(text)))

    /** Hard 15 s listen cap line. Base design §6.2. */
    val LISTEN_CAP: LineSpec = LineSpec(PhraseId("LISTEN_CAP"))
}
