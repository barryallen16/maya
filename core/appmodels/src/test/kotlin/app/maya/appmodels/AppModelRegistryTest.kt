package app.maya.appmodels

import app.maya.contracts.FlowId
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.StateId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppModelRegistryTest {
    private val model = """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "selectors": { "home_bar": "id:home_bar", "fare_row": "id:fare_row" },
          "states": [
            { "id": "home", "allOf": [{ "selector": "@home_bar" }] },
            { "id": "fare", "allOf": [{ "selector": "@fare_row" }] }
          ],
          "fixtures": ["home", "fare"],
          "flows": [
            {
              "id": "read_fares",
              "description": "Read fares.",
              "steps": [{ "id": "open", "op": "open_app", "expectState": "home" }],
              "milestones": [{ "id": "at_home", "reached": [{ "selector": "@home_bar" }] }],
              "postconditions": [{ "id": "fare_shown", "allOf": [{ "selector": "@fare_row" }], "evidence": "screen" }]
            }
          ]
        }
    """.trimIndent()

    private val registry = AppModelRegistry.of(listOf(AppModelLoader.parse(model)))

    @Test
    fun looksUpByModelId() {
        assertEquals("demo_app", registry.models().single().id)
        assertNotNull(registry.byId("demo_app"))
        assertNull(registry.byId("other_app"))
    }

    @Test
    fun looksUpByPackage() {
        assertNotNull(registry.byPackage("com.demo.app"))
        assertNull(registry.byPackage("com.other.app"))
    }

    @Test
    fun looksUpFlowAndStateAndMilestone() {
        assertEquals("read_fares", registry.flow("demo_app", "read_fares")?.id)
        assertNull(registry.flow("demo_app", "missing_flow"))
        assertEquals("fare", registry.state("demo_app", "fare")?.id)
        assertNull(registry.state("demo_app", "missing_state"))
        assertEquals("at_home", registry.milestone("demo_app", "read_fares", "at_home")?.id)
    }

    @Test
    fun validatesIdsAgainstRegistry() {
        assertTrue(registry.hasModel(ModelId("demo_app")))
        assertFalse(registry.hasModel(ModelId("other_app")))
        assertTrue(registry.hasFlow(ModelId("demo_app"), FlowId("read_fares")))
        assertFalse(registry.hasFlow(ModelId("demo_app"), FlowId("nope")))
        assertTrue(registry.hasState(ModelId("demo_app"), StateId("fare")))
        assertFalse(registry.hasState(ModelId("demo_app"), StateId("nope")))
        assertTrue(registry.hasMilestone(ModelId("demo_app"), FlowId("read_fares"), MilestoneId("at_home")))
        assertFalse(registry.hasMilestone(ModelId("demo_app"), FlowId("read_fares"), MilestoneId("nope")))
    }

    @Test
    fun loadsModelsFromClasspathResources() {
        val loaded = AppModelRegistry.fromClasspath()
        assertEquals(listOf("demo_app"), loaded.models().map { it.id })
        assertTrue(loaded.hasModel(ModelId("demo_app")))
        assertTrue(loaded.hasFlow(ModelId("demo_app"), FlowId("open_home")))
        assertTrue(loaded.hasState(ModelId("demo_app"), StateId("home")))
        assertFalse(loaded.hasState(ModelId("demo_app"), StateId("nope")))
    }
}
