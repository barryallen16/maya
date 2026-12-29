package app.maya.appmodels

import org.junit.Assert.assertTrue
import org.junit.Test

/** Draft priority app models load and pass the full AppModelLoader validation. */
class PriorityModelsTest {
    private val ids = listOf(
        "whatsapp",
        "youtube",
        "youtube_music",
        "google_maps",
        "clock",
        "google_tasks",
        "settings",
        "shade_phone",
        "rapido",
        "sms_composer",
        "swiggy",
        "instagram",
    )

    @Test
    fun everyPriorityModelLoads() {
        for (id in ids) {
            val json = javaClass.getResourceAsStream("/apps/$id.json")?.bufferedReader()?.use { it.readText() }
                ?: error("missing resource /apps/$id.json")
            val model = AppModelLoader.parse(json, id)
            assertTrue(model.id == id)
            assertTrue(model.selectors.isNotEmpty())
            assertTrue(model.states.isNotEmpty())
            assertTrue(model.flows.isNotEmpty())
            assertTrue(model.fixtures.isNotEmpty())
            assertTrue(model.modelHash.length == 64)
        }
    }
}
