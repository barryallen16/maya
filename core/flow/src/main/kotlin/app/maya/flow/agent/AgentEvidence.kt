package app.maya.flow.agent

import app.maya.appmodels.AppModel
import app.maya.appmodels.MilestoneDef
import app.maya.appmodels.Predicate
import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import app.maya.flow.FlowScreen
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.VariantEnvironment

internal object AgentEvidence {
    fun isFresh(snapshot: ScreenSnapshot, afterSeq: Long): Boolean = snapshot.seq > afterSeq

    fun holdsOn(snapshot: ScreenSnapshot, model: AppModel, predicate: Predicate, variantEnv: VariantEnvironment): Boolean {
        val screen = FlowScreen(snapshot, model, variantEnv)
        val nodes = screen.findNodes(predicate.selector)
        if (nodes.size < predicate.minCount) return false
        val max = predicate.maxCount
        if (max != null && nodes.size > max) return false
        return nodes.any { (!predicate.visible || screen.isVisible(it)) && isTextualEvidence(it) }
    }

    fun reached(
        predicates: List<Predicate>,
        snapshot: ScreenSnapshot,
        model: AppModel,
        afterSeq: Long,
        variantEnv: VariantEnvironment,
    ): Boolean = isFresh(snapshot, afterSeq) && predicates.all { holdsOn(snapshot, model, it, variantEnv) }

    fun reachedForMilestone(
        m: MilestoneDef,
        snapshot: ScreenSnapshot,
        model: AppModel,
        afterSeq: Long,
        variantEnv: VariantEnvironment,
    ): Boolean =
        reached(m.reached, snapshot, model, afterSeq, variantEnv) && m.reached.none { optionalStepFor(model, m, it.selector) }

    private fun optionalStepFor(model: AppModel, m: MilestoneDef, selector: String): Boolean {
        val raw = model.selectors[selector] ?: selector
        return model.flows.flatMap { it.steps }
            .filter { it.target == raw || it.id in m.steps }
            .any { !it.skipIfMissingSlot.isNullOrBlank() }
    }

    fun isTextualEvidence(node: Node): Boolean =
        SnapshotNormaliser.normalise(node.text).isNotEmpty() ||
            SnapshotNormaliser.normalise(node.desc).isNotEmpty() ||
            SnapshotNormaliser.normalise(node.label).isNotEmpty()
}
