package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayMemoryTest {
    private fun node(
        id: Int,
        label: String,
        role: String = "Button",
        viewId: String? = null,
        clickable: Boolean = true,
        editable: Boolean = false,
    ) = ScreenNode(
        id = id,
        packageName = "com.example.app",
        label = label,
        role = role,
        viewId = viewId,
        bounds = Bounds(0, id * 50, 500, id * 50 + 40),
        clickable = clickable,
        editable = editable,
        scrollable = false,
    )

    @Test
    fun replaysParameterFreeEdgeEvenWhenElementIndexShifts() {
        val recordedNode = node(id = 4, label = "Search", viewId = "com.example.app:id/search_btn")
        val edge = ReplayMemory.recordEdge("tap", recordedNode)
        val shiftedTree = ScreenTree(
            "com.example.app",
            listOf(
                node(id = 1, label = "Banner"),
                node(id = 2, label = "Promo"),
                node(id = 17, label = "Search", viewId = "com.example.app:id/search_btn"),
            ),
        )
        val decision = ReplayMemory.decide(edge, shiftedTree)
        assertEquals(ReplayRoute.REPLAY, decision.route)
        assertEquals(17, decision.targetNode?.id)
        assertNull(decision.oldParameter)
    }

    @Test
    fun adaptsParameterizedEdgeInsteadOfBlindlyReplayingOldValue() {
        val inputNode = node(
            id = 5,
            label = "Destination",
            role = "EditText",
            viewId = "com.example.app:id/drop_input",
            editable = true,
        )
        val edge = ReplayMemory.recordEdge("type", inputNode, parameter = "Koyambedu")
        val tree = ScreenTree(
            "com.example.app",
            listOf(
                node(
                    id = 9,
                    label = "Destination",
                    role = "EditText",
                    viewId = "com.example.app:id/drop_input",
                    editable = true,
                ),
            ),
        )
        val decision = ReplayMemory.decide(edge, tree)
        assertEquals(ReplayRoute.ADAPT, decision.route)
        assertEquals(9, decision.targetNode?.id)
        assertEquals("Koyambedu", decision.oldParameter)
    }

    @Test
    fun fallsBackWhenTargetMissingOrAmbiguous() {
        val edge = ReplayMemory.recordEdge("tap", node(id = 3, label = "Open", viewId = "com.example.app:id/item"))
        val missingTree = ScreenTree("com.example.app", listOf(node(id = 1, label = "Other")))
        assertEquals(ReplayRoute.FALLBACK, ReplayMemory.decide(edge, missingTree).route)

        val ambiguousTree = ScreenTree(
            "com.example.app",
            listOf(
                node(id = 1, label = "Open", viewId = "com.example.app:id/item"),
                node(id = 2, label = "Open", viewId = "com.example.app:id/item"),
            ),
        )
        assertEquals(ReplayRoute.FALLBACK, ReplayMemory.decide(edge, ambiguousTree).route)
    }
}
