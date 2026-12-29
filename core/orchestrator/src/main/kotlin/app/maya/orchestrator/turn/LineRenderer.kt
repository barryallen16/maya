package app.maya.orchestrator.turn

import app.maya.contracts.Lang
import app.maya.contracts.LineSpec

/**
 * Speech rendering seam owned by the orchestrator. The phrase table lives in `:core:speech`;
 * the orchestrator never imports it (another worker owns that module) and reads only phrase ids
 * and typed args from the contracts, so a line is rendered here by injection. Base design §6.2.
 */
fun interface LineRenderer {
    /** Renders [line] in [lang]; returns the spoken text and marks a line as spoken. */
    fun render(line: LineSpec, lang: Lang): String
}
