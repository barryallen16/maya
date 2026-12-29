package app.maya.orchestrator.turn

import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

object OrchestratorLines {
    fun answer(text: String): LineSpec =
        LineSpec(PhraseId("ANSWER"), mapOf("Verbatim" to LineArg.Verbatim(text)))

    val LISTEN_CAP: LineSpec = LineSpec(PhraseId("LISTEN_CAP"))
}
