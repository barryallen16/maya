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
            terms(pb).mapNotNull { n ->
                val cleaned = norm(n)
                if (cleaned.isEmpty()) return@mapNotNull null
                val at = text.indexOf(" $cleaned ")
                if (at >= 0) Triple(at, cleaned.length, pb) else null
            }.minWithOrNull(compareBy({ it.first }, { -it.second }))
        }.let { hits ->
            hits.filter { h ->
                hits.none { other ->
                    other.third !== h.third && other.first <= h.first &&
                        other.first + other.second >= h.first + h.second && other.second > h.second
                }
            }
        }.sortedWith(compareBy({ it.first }, { -it.second })).map { it.third }
        val onScreen = foregroundPackage?.let { pkg -> all.firstOrNull { pkg in it.packages } }
        return (mentioned { it.names } + mentioned { it.words } + listOfNotNull(onScreen)).distinct().take(max)
    }

    fun forPrompt(goal: String, foregroundPackage: String?): String? =
        pick(goal, foregroundPackage).let { list ->
            val fg = foregroundPackage
            val isThirdPartyApp = !fg.isNullOrBlank() &&
                !fg.contains("launcher", ignoreCase = true) &&
                !fg.contains("settings", ignoreCase = true)
            val filtered = if (isThirdPartyApp && IN_APP_SETTINGS.containsMatchIn(goal) && !SYSTEM_SETTINGS_CUE.containsMatchIn(goal)) {
                list.filterNot { pb -> "com.android.settings" in pb.packages }
            } else {
                list
            }
            filtered.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.toPrompt() }
        }

    companion object {
        val EMPTY = Playbooks(emptyList())
        private val IN_APP_SETTINGS = Regex("\\b(inside the app|in the app|in-app)\\b", RegexOption.IGNORE_CASE)
        private val SYSTEM_SETTINGS_CUE = Regex("\\b(phone|system|android|device)\\b", RegexOption.IGNORE_CASE)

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

        val BUILT_IN: List<Playbook> = listOfNotNull(
            parse(
                "YouTube Music",
                """
                title: YouTube Music
                names: youtube music, yt music, ytmusic
                words: playlist, album, music
                packages: com.google.android.apps.youtube.music
                - If Home is showing instead of search results, tap Search and type the query.
                - Tap the matching Song or Top result row to play, and dismiss Premium prompts with "Not now".
                - Reply done once playback starts or once the requested screen is open.
                """.trimIndent(),
            ),
            parse(
                "Google Tasks",
                """
                title: Google Tasks
                names: google tasks, tasks, gtasks
                words: packing list, checklist, todo, to do
                packages: com.google.android.apps.tasks
                - Switch to the requested list tab if it is not already selected.
                - Read unchecked items aloud or check off only the item the user confirmed by tapping its circle.
                - Never delete a task or mark unrelated items complete.
                """.trimIndent(),
            ),
            parse(
                "Rapido",
                """
                title: Rapido
                names: rapido, rapido bike, rapido auto
                words: auto, bike taxi, ride
                packages: com.rapido.passenger
                - Tap "Turn on" for a Location Accuracy dialog, and "Skip" on ride rating sheets.
                - Verify the pickup location; if a saved home pin is missing or wrong, search the requested pickup first.
                - Tap "Where do you want to go?", type at least 4 characters, wait for autocomplete, and pick only a matching suggestion.
                - Read available vehicle categories and fares, then stop and confirm with the user before booking.
                """.trimIndent(),
            ),
        )

        fun withDefaults(assetBooks: List<Playbook>): Playbooks =
            Playbooks(assetBooks + BUILT_IN.filter { def -> assetBooks.none { a -> a.packages.any { it in def.packages } } })

        fun load(context: Context): Playbooks = loaded ?: synchronized(this) {
            loaded ?: withDefaults(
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
