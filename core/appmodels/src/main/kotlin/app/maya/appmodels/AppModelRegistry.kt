package app.maya.appmodels

import app.maya.contracts.FlowId
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.StateId
import java.io.File
import java.net.JarURLConnection

/**
 * Append-only registry of the compiled app models under `resources/apps/`. Base design §3.2.
 *
 * [fromClasspath] loads every `apps/<id>.json` classpath resource through [AppModelLoader.parse]
 * once at construction. The classpath directory is listed from the file or jar entry when present;
 * a generated `apps/index.txt` (one id per line) is honoured when present. [hasModel] and friends
 * validate a [ModelId], [FlowId], [StateId] or [MilestoneId] against the loaded models.
 */
class AppModelRegistry private constructor(private val list: List<AppModel>) {
    private val byId = list.associateBy { it.id }

    fun models(): List<AppModel> = list

    fun byId(id: String): AppModel? = byId[id]

    fun byPackage(pkg: String): AppModel? = list.firstOrNull { pkg in it.packages }

    fun flow(modelId: String, flowId: String): FlowDef? = byId(modelId)?.flows?.firstOrNull { it.id == flowId }

    fun state(modelId: String, stateId: String): StateDef? = byId(modelId)?.states?.firstOrNull { it.id == stateId }

    fun milestone(modelId: String, flowId: String, milestoneId: String): MilestoneDef? =
        flow(modelId, flowId)?.milestones?.firstOrNull { it.id == milestoneId }

    /** True when [modelId] names a loaded model. */
    fun hasModel(modelId: ModelId): Boolean = byId.containsKey(modelId.v)

    /** True when [flowId] names a flow in the model [modelId]. */
    fun hasFlow(modelId: ModelId, flowId: FlowId): Boolean = flow(modelId.v, flowId.v) != null

    /** True when [stateId] names a state in the model [modelId]. */
    fun hasState(modelId: ModelId, stateId: StateId): Boolean = state(modelId.v, stateId.v) != null

    /** True when [milestoneId] names a milestone in [flowId] of the model [modelId]. */
    fun hasMilestone(modelId: ModelId, flowId: FlowId, milestoneId: MilestoneId): Boolean =
        milestone(modelId.v, flowId.v, milestoneId.v) != null

    companion object {
        /** Loads every `apps/<id>.json` classpath resource into a registry; none is an empty registry. */
        fun fromClasspath(loader: ClassLoader = AppModelRegistry::class.java.classLoader): AppModelRegistry {
            val models = resourceIds(loader).sorted().map { id ->
                val json = loader.getResourceAsStream("apps/$id.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: throw IllegalArgumentException("appmodels: apps/$id.json: unreadable resource")
                AppModelLoader.parse(json, id)
            }
            return AppModelRegistry(models)
        }

        /** Builds a registry from already parsed models; the list order is preserved. */
        fun of(models: List<AppModel>): AppModelRegistry = AppModelRegistry(models)

        private fun resourceIds(loader: ClassLoader): Set<String> {
            val ids = LinkedHashSet<String>()
            loader.getResourceAsStream("apps/index.txt")?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8).lineSequence()
                    .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { ids += it }
            }
            val dir = loader.getResource("apps") ?: return ids
            if (dir.protocol == "file") {
                File(dir.toURI()).listFiles()
                    ?.map { it.name }
                    ?.filter { it.endsWith(".json") }
                    ?.forEach { ids += it.removeSuffix(".json") }
            } else if (dir.protocol == "jar") {
                (dir.openConnection() as JarURLConnection).jarFile.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith("apps/") && it.endsWith(".json") }
                    .forEach { ids += it.removePrefix("apps/").removeSuffix(".json") }
            }
            return ids
        }
    }
}
