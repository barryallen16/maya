package app.maya.agent.task

data class AppTask(
    val kind: TaskKind,
    val app: String?,
    val slots: Map<String, String>,
) {
    fun slot(name: String): String? =
        slots[name]?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

enum class TaskKind(val wire: String) {
    RIDE("ride"),
    METRO("metro"),
    ;

    companion object {
        fun of(name: String?): TaskKind? = entries.firstOrNull { it.wire == name?.trim()?.lowercase() }
    }
}

object TaskApps {
    const val RAPIDO = "com.rapido.passenger"
    const val UBER = "com.ubercab"
    const val OLA = "com.olacabs.customer"
    const val NAMMA_YATRI = "in.juspay.nammayatri"
    const val CHENNAI_ONE = "in.mobility.cumta"

    val forKind: Map<TaskKind, List<String>> = mapOf(
        TaskKind.RIDE to listOf(RAPIDO, UBER, OLA, NAMMA_YATRI),
        TaskKind.METRO to listOf(CHENNAI_ONE),
    )

    val names: Map<String, String> = mapOf(
        RAPIDO to "Rapido",
        UBER to "Uber",
        OLA to "Ola",
        NAMMA_YATRI to "Namma Yatri",
        CHENNAI_ONE to "Chennai One",
    )
}
