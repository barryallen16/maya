package app.maya.agent.core

object ToggleCheck {
    private val OFF = Regex("""\b(?:off|disable|deactivate|stop|band|bandh)\b""")
    private val ON = Regex("""\b(?:on|enable|activate|start|chalu|chaalu)\b""")
    private val FILLER = setOf(
        "turn", "switch", "toggle", "the", "please", "mode", "setting", "settings",
        "enable", "disable", "activate", "deactivate", "and", "for", "phone",
        "kar", "karo", "kardo", "do",
    )
    private val MORE = Regex("""[,;]|\b(?:and|then|after|also|aur|phir)\b""")

    fun simple(goal: String): Boolean = wanted(goal) != null && !MORE.containsMatchIn(goal.lowercase())

    fun wanted(goal: String): Boolean? {
        val g = goal.lowercase()
        val off = OFF.containsMatchIn(g)
        val on = ON.containsMatchIn(g)
        return if (off == on) null else on
    }

    fun words(goal: String): List<String> = goal.lowercase()
        .split(Regex("""[^\p{L}\p{N}-]+"""))
        .map { it.replace("-", "") }
        .filter { it.length >= 3 && it !in FILLER && !OFF.matches(it) && !ON.matches(it) }

    fun names(goal: String, rowText: String): Boolean {
        val row = rowText.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), "")
        return words(goal).any { w -> row.contains(w) || (w.length >= 5 && row.contains(w.dropLast(1))) }
    }

    fun confirms(goal: String, wasOn: Boolean, isOn: Boolean, rowText: String): Boolean {
        val want = wanted(goal) ?: return false
        return wasOn != isOn && isOn == want && names(goal, rowText)
    }
}
