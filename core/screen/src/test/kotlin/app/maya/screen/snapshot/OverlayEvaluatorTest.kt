package app.maya.screen.snapshot

import app.maya.contracts.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayEvaluatorTest {
    private val clickableFlags = SnapshotFixtures.baseFlags.copy(clickable = true)

    private fun snapshot() = SnapshotFixtures.snapshot(
        listOf(
            SnapshotFixtures.screenNode(),
            SnapshotFixtures.node(
                key = 1,
                drawOrder = 1,
                viewId = "com.example:id/miniplayer",
                bounds = Rect(0, 1800, 1080, 2100),
                flags = clickableFlags,
            ),
            SnapshotFixtures.node(
                key = 2,
                drawOrder = 2,
                viewId = "com.example:id/dock",
                text = "Now playing",
                bounds = Rect(0, 2100, 1080, 2300),
            ),
        ),
    )

    @Test
    fun matchingOverlaysAreReturnedInDeclarationOrder() {
        val overlays = linkedMapOf(
            "sheet_open" to "text:\"no such sheet\"",
            "miniplayer" to "id:miniplayer",
            "controls_visible" to "text:\"Now playing\"",
        )
        assertEquals(
            listOf("miniplayer", "controls_visible"),
            OverlayEvaluator.evaluate(snapshot(), overlays).toList(),
        )
    }

    @Test
    fun nameReferenceIsResolved() {
        val overlays = linkedMapOf("miniplayer" to "@mini")
        val resolved = OverlayEvaluator.evaluate(snapshot(), overlays) { if (it == "mini") "id:miniplayer" else null }
        assertEquals(setOf("miniplayer"), resolved)
    }

    @Test
    fun unresolvedNameMatchesNothing() {
        val overlays = linkedMapOf("miniplayer" to "@missing")
        assertEquals(emptySet<String>(), OverlayEvaluator.evaluate(snapshot(), overlays) { null })
    }

    @Test
    fun noOverlayMatchesReturnsEmptySet() {
        val overlays = linkedMapOf("miniplayer" to "id:none")
        assertEquals(emptySet<String>(), OverlayEvaluator.evaluate(snapshot(), overlays))
    }
}
