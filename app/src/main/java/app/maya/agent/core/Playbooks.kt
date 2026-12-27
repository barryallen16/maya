package app.maya.agent.core

import android.content.Context

class Playbooks(val all: List<Playbook>) {
    data class Playbook(
        val title: String,
        val names: List<String>,
        val packages: List<String>,
        val notes: List<String>,
        val words: List<String> = emptyList(),
    ) {
        fun toPrompt(): String = "$title (${packages.firstOrNull().orEmpty()}):\n" + notes.joinToString("\n") { "- $it" }
    }

    fun pick(goal: String, foregroundPackage: String?, max: Int = 2): List<Playbook> {
        val text = " " + norm(goal) + " "
        fun mentioned(terms: (Playbook) -> List<String>) = all.mapNotNull { pb ->
            terms(pb).mapNotNull { n -> text.indexOf(" ${norm(n)} ").takeIf { it >= 0 } }.minOrNull()?.let { it to pb }
        }.sortedBy { it.first }.map { it.second }
        val onScreen = foregroundPackage?.let { pkg -> all.firstOrNull { pkg in it.packages } }
        return (mentioned { it.names } + mentioned { it.words } + listOfNotNull(onScreen)).distinct().take(max)
    }

    fun forPrompt(goal: String, foregroundPackage: String?): String? =
        pick(goal, foregroundPackage).takeIf { it.isNotEmpty() }?.joinToString("\n") { it.toPrompt() }

    companion object {
        val EMPTY = Playbooks(emptyList())

        fun norm(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

        fun parse(title: String, text: String): Playbook? {
            var names = emptyList<String>()
            var packages = emptyList<String>()
            var words = emptyList<String>()
            val notes = ArrayList<String>()
            fun list(line: String) = line.substringAfter(':').split(',').map { it.trim() }.filter { it.isNotEmpty() }
            for (raw in text.lines()) {
                val line = raw.trim()
                when {
                    line.startsWith("title:") -> Unit
                    line.startsWith("names:") -> names = list(line)
                    line.startsWith("words:") -> words = list(line)
                    line.startsWith("packages:") -> packages = list(line)
                    line.startsWith("- ") -> notes += line.removePrefix("- ").trim()
                    line.isNotEmpty() && !line.startsWith("#") && notes.isNotEmpty() -> notes[notes.lastIndex] += " $line"
                }
            }
            if (notes.isEmpty() || (names.isEmpty() && packages.isEmpty())) return null
            return Playbook(title, names, packages, notes, words)
        }

        @Volatile
        private var loaded: Playbooks? = null

        fun load(context: Context): Playbooks = loaded ?: synchronized(this) {
            loaded ?: Playbooks(
                runCatching {
                    context.assets.list("playbooks").orEmpty().sorted().mapNotNull { file ->
                        val text = context.assets.open("playbooks/$file").bufferedReader().use { it.readText() }
                        parse(titleOf(file, text), text)
                    }
                }.getOrDefault(emptyList()),
            ).also { loaded = it }
        }

        private fun titleOf(file: String, text: String): String =
            text.lines().firstOrNull { it.startsWith("title:") }?.removePrefix("title:")?.trim()
                ?: file.substringBeforeLast('.').replace('_', ' ')
    }
}
