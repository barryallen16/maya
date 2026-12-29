package app.maya.flow.agent

import app.maya.appmodels.AppModel
import app.maya.appmodels.MilestoneDef
import app.maya.appmodels.Predicate
import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import app.maya.flow.FlowScreen
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.VariantEnvironment

/**
 * Evidence rules for a milestone agent. Base design §5.3: a milestone counts as reached only when
 * its `reached` predicate holds on a snapshot captured after the last action; a merely-matching
 * selector with empty or absent text is not proof, and an optional step never is either.
 */
internal object AgentEvidence {
    /** True when [snapshot] was captured strictly after [afterSeq], the seq of the previous action. */
    fun isFresh(snapshot: ScreenSnapshot, afterSeq: Long): Boolean = snapshot.seq > afterSeq

    /** True when any matched node carries non-empty evidence text and passes the visibility gate. */
    fun holdsOn(snapshot: ScreenSnapshot, model: AppModel, predicate: Predicate, variantEnv: VariantEnvironment): Boolean {
        val screen = FlowScreen(snapshot, model, variantEnv)
        val nodes = screen.findNodes(predicate.selector)
        if (nodes.size < predicate.minCount) return false
        val max = predicate.maxCount
        if (max != null && nodes.size > max) return false
        return nodes.any { (!predicate.visible || screen.isVisible(it)) && isTextualEvidence(it) }
    }

    /** True when the predicate holds on a fresh snapshot captured after [afterSeq]. */
    fun reached(
        predicates: List<Predicate>,
        snapshot: ScreenSnapshot,
        model: AppModel,
        afterSeq: Long,
        variantEnv: VariantEnvironment,
    ): Boolean = isFresh(snapshot, afterSeq) && predicates.all { holdsOn(snapshot, model, it, variantEnv) }

    /** True when all predicates hold and no predicate is only an optional (skipIfMissingSlot) step. */
    fun reachedForMilestone(
        m: MilestoneDef,
        snapshot: ScreenSnapshot,
        model: AppModel,
        afterSeq: Long,
        variantEnv: VariantEnvironment,
    ): Boolean =
        reached(m.reached, snapshot, model, afterSeq, variantEnv) && m.reached.none { optionalStepFor(model, m, it.selector) }

    /** True when [selector] names a step that is skipped when its slot is absent, so never proof. */
    private fun optionalStepFor(model: AppModel, m: MilestoneDef, selector: String): Boolean {
        val raw = model.selectors[selector] ?: selector
        return model.flows.flatMap { it.steps }
            .filter { it.target == raw || it.id in m.steps }
            .any { !it.skipIfMissingSlot.isNullOrBlank() }
    }

    /** True when [node] carries non-empty normalised text, desc or label. */
    fun isTextualEvidence(node: Node): Boolean =
        SnapshotNormaliser.normalise(node.text).isNotEmpty() ||
            SnapshotNormaliser.normalise(node.desc).isNotEmpty() ||
            SnapshotNormaliser.normalise(node.label).isNotEmpty()
}
