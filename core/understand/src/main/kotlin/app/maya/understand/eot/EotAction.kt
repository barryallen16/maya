package app.maya.understand.eot

import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

sealed interface EotAction {
    data class Wait(val waitMs: Int) : EotAction

    data class Complete(val forcedFinal: String) : EotAction

    data object Resumed : EotAction

    data class Cap(val line: LineSpec) : EotAction

    data object KeepListening : EotAction

    companion object {
        val LISTEN_CAP: LineSpec = LineSpec(PhraseId("LISTEN_CAP"))
    }
}
