package app.maya.agent.memory

object MemoryPromptBuilder {
    fun buildFromStore(
        store: MayaMemoryStore,
        query: String,
        appPkg: String = "",
        activity: String = "",
        pageFingerprint: String = "",
        contextId: String? = null,
        maxChars: Int = MemoryLimits.MAX_PROMPT_CHARS,
        includeSummary: Boolean = false,
    ): String? {
        val snapshot = store.retrieve(
            query = query,
            appPkg = appPkg,
            activity = activity,
            pageFingerprint = pageFingerprint,
            contextId = contextId,
        )
        return build(snapshot, maxChars, includeSummary = includeSummary)
    }

    fun build(
        snapshot: MemorySnapshot,
        maxChars: Int = MemoryLimits.MAX_PROMPT_CHARS,
        includeSummary: Boolean = false,
    ): String? {
        if (snapshot.isEmpty || maxChars <= 0) return null
        val sections = ArrayList<String>()

        snapshot.skill?.let { skill ->
            val goal = MemoryText.clean(skill.goalPattern, 100)
            if (goal.isNotEmpty()) {
                sections.add("Verified skill (ok=${skill.successCount}): $goal")
            }
        }

        if (snapshot.notes.isNotEmpty()) {
            val lines = snapshot.notes.mapNotNull { note ->
                val text = MemoryText.clean(note.note, 140)
                if (text.isEmpty()) return@mapNotNull null
                val recovery = MemoryText.clean(note.recoveryHint, 100)
                val suffix = if (recovery.isNotEmpty()) " -> $recovery" else ""
                "- [${note.scope.value}] $text$suffix"
            }
            if (lines.isNotEmpty()) {
                sections.add("App notes:\n" + lines.joinToString("\n"))
            }
        }

        if (snapshot.userFacts.isNotEmpty()) {
            val lines = snapshot.userFacts.mapNotNull { fact ->
                val value = MemoryText.clean(fact.value, 120)
                if (value.isEmpty()) return@mapNotNull null
                "- ${fact.key}: $value"
            }
            if (lines.isNotEmpty()) {
                sections.add("User facts:\n" + lines.joinToString("\n"))
            }
        }

        val ctxLines = ArrayList<String>()
        for (entry in snapshot.activeContext) {
            if (entry.key == MemoryLimits.KEY_COMPANIONS || entry.key == MemoryLimits.KEY_MESSAGED_COMPANIONS) {
                continue
            }
            val value = MemoryText.clean(entry.value, 140)
            if (value.isNotEmpty()) {
                ctxLines.add("- ${entry.key}: $value")
            }
        }
        if (snapshot.unmessagedCompanions.isNotEmpty()) {
            val names = snapshot.unmessagedCompanions.joinToString(", ") { MemoryText.clean(it, 40) }
            if (names.isNotEmpty()) {
                ctxLines.add("- unmessaged_companions: $names")
            }
        }
        if (ctxLines.isNotEmpty()) {
            sections.add("Active context:\n" + ctxLines.joinToString("\n"))
        }

        if (includeSummary) {
            snapshot.latestSummary?.let { summary ->
                val text = MemoryText.clean(summary.summary, 180)
                if (text.isNotEmpty()) {
                    val outcome = if (summary.outcome.isNotEmpty()) " (${summary.outcome})" else ""
                    sections.add("Last session$outcome: $text")
                }
            }
        }

        if (sections.isEmpty()) return null
        val header = "Memory (local, verify live screen before acting):"
        val out = StringBuilder()
        if (header.length > maxChars) return header.take(maxChars)
        out.append(header)
        for (section in sections) {
            val candidate = "\n$section"
            if (out.length + candidate.length <= maxChars) {
                out.append(candidate)
            } else {
                val remaining = maxChars - out.length - 1
                if (remaining > 16) {
                    out.append('\n').append(section.take(remaining).trimEnd())
                }
                break
            }
        }
        return out.toString()
    }
}
