package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.screen.state.VariantEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowHazardsTest {
    private fun model(): AppModel = Models.build(
        variants = """[{
          "key": "oneplus",
          "oem": "OnePlus",
          "selectorsOverride": { "home_bar": "id:oneplus_home_bar", "danger_button": "id:oneplus_danger" }
        }]""".trimIndent(),
        extraFixtures = listOf("oneplus"),
        confirmBefore = listOf("@danger_button"),
        flows = """[{
          "id": "do_it",
          "description": "Do the thing",
          "steps": [{"id": "tap_danger", "op": "tap", "target": "@danger_button"}],
          "postconditions": [{"id": "p", "allOf": [{"selector": "@danger_button"}], "evidence": "screen"}]
        }]""".trimIndent(),
    )

    private val snap = Snapshots.snapshot(
        listOf(Snapshots.node(0, viewId = "oneplus_home_bar"), Snapshots.node(1, viewId = "oneplus_danger")),
    )

    private fun verdict(env: VariantEnvironment): HazardVerdict {
        val screen = FlowScreen(snap, model(), env)
        return FlowHazards(snap, model(), screen).verdictFor(screen.findByKey(snap.nodes[1].key)!!)
    }

    @Test
    fun oemVariantOverrideDrivesHazardVerdict() {
        assertEquals(HazardVerdict.CONFIRM, verdict(VariantEnvironment(oem = "OnePlus")))
        assertEquals(HazardVerdict.SAFE, verdict(VariantEnvironment(oem = "Pixel")))
    }

    @Test
    fun hazardNodesFollowTheVariantOverride() {
        val matched = FlowScreen(snap, model(), VariantEnvironment(oem = "OnePlus"))
        assertEquals(
            listOf(snap.nodes[1].key),
            FlowHazards(snap, model(), matched).hazardNodes().map { it.key },
        )
        val unmatched = FlowScreen(snap, model(), VariantEnvironment(oem = "Pixel"))
        assertTrue(FlowHazards(snap, model(), unmatched).hazardNodes().isEmpty())
    }
}
