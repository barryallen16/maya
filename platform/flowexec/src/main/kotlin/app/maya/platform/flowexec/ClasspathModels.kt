package app.maya.platform.flowexec

import app.maya.appmodels.AppModelLoader
import app.maya.appmodels.AppModelRegistry

object ClasspathModels {
    val MODEL_IDS: List<String> = listOf(
        "whatsapp", "youtube", "youtube_music", "google_maps", "clock", "google_tasks",
        "settings", "shade_phone", "rapido", "sms_composer", "swiggy", "instagram",
    )

    fun loadClasspathModels(
        loader: ClassLoader = ClasspathModels::class.java.classLoader,
    ): AppModelRegistry = AppModelRegistry.of(MODEL_IDS.map { id ->
        val json = loader.getResourceAsStream("apps/$id.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalArgumentException("flowexec: apps/$id.json: unreadable resource")
        AppModelLoader.parse(json, id)
    })
}
