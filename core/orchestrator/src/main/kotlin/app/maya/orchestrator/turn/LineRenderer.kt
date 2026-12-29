package app.maya.orchestrator.turn

import app.maya.contracts.Lang
import app.maya.contracts.LineSpec

fun interface LineRenderer {
    fun render(line: LineSpec, lang: Lang): String
}
