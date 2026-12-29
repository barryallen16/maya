package app.maya.platform.flowexec

import app.maya.appmodels.AppModelLoader
import app.maya.appmodels.AppModelRegistry

/**
 * Deterministic loader for the compiled draft models under the apps resources directory. Resource
 * directory listing is not available through `Class.getResourceAsStream`, so the closed model
 * list is explicit and a missing resource fails loudly instead of silently shrinking the registry.
 *
 * Base design §3.2; models are drafts and not every capability flow id maps to one.
 */
object ClasspathModels {
    /** The 12 draft model ids shipped under `core/appmodels/src/main/resources/apps/`. */
    val MODEL_IDS: List<String> = listOf(
        "whatsapp", "youtube", "youtube_music", "google_maps", "clock", "google_tasks",
        "settings", "shade_phone", "rapido", "sms_composer", "swiggy", "instagram",
    )

    /** Loads every [MODEL_IDS] resource; throws [IllegalArgumentException] when one is missing. */
    fun loadClasspathModels(
        loader: ClassLoader = ClasspathModels::class.java.classLoader,
    ): AppModelRegistry = AppModelRegistry.of(MODEL_IDS.map { id ->
        val json = loader.getResourceAsStream("apps/$id.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalArgumentException("flowexec: apps/$id.json: unreadable resource")
        AppModelLoader.parse(json, id)
    })
}
