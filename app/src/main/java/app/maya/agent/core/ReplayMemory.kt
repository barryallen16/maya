package app.maya.agent.core

enum class ReplayRoute {
    REPLAY,
    ADAPT,
    FALLBACK,
}

data class RecordedTarget(
    val role: String,
    val viewId: String?,
    val label: String?,
    val clickable: Boolean,
    val editable: Boolean,
)

data class RecordedEdge(
    val operation: String,
    val target: RecordedTarget,
    val parameter: String? = null,
)

data class ReplayDecision(
    val route: ReplayRoute,
    val targetNode: ScreenNode?,
    val oldParameter: String? = null,
)

object ReplayMemory {
    fun recordEdge(operation: String, node: ScreenNode, parameter: String? = null): RecordedEdge =
        RecordedEdge(
            operation = operation.trim().lowercase(),
            target = RecordedTarget(
                role = node.role,
                viewId = node.viewId?.takeIf { it.isNotBlank() },
                label = node.label.trim().takeIf { it.isNotEmpty() },
                clickable = node.clickable,
                editable = node.editable,
            ),
            parameter = parameter?.trim()?.takeIf { it.isNotEmpty() },
        )

    fun mapTarget(target: RecordedTarget, tree: ScreenTree): ScreenNode? {
        if (!target.viewId.isNullOrBlank()) {
            val byId = tree.nodes.filter {
                it.viewId == target.viewId && it.role.equals(target.role, ignoreCase = true)
            }
            if (byId.size == 1) return byId[0]
            if (byId.size > 1 && !target.label.isNullOrBlank()) {
                val narrowed = byId.filter { it.label.equals(target.label, ignoreCase = true) }
                if (narrowed.size == 1) return narrowed[0]
            }
        }
        if (!target.label.isNullOrBlank()) {
            val byLabel = tree.nodes.filter {
                it.role.equals(target.role, ignoreCase = true) &&
                    it.label.equals(target.label, ignoreCase = true) &&
                    it.clickable == target.clickable &&
                    it.editable == target.editable
            }
            if (byLabel.size == 1) return byLabel[0]
        }
        return null
    }

    fun decide(edge: RecordedEdge, tree: ScreenTree): ReplayDecision {
        val node = mapTarget(edge.target, tree)
            ?: return ReplayDecision(ReplayRoute.FALLBACK, null, edge.parameter)
        return if (edge.parameter != null) {
            ReplayDecision(ReplayRoute.ADAPT, node, edge.parameter)
        } else {
            ReplayDecision(ReplayRoute.REPLAY, node, null)
        }
    }
}
