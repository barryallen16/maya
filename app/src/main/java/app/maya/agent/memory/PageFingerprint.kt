package app.maya.agent.memory

import app.maya.agent.core.ScreenTree

object PageFingerprint {
    const val MAX_RESOURCE_IDS = 8
    const val MAX_CLASS_NAMES = 6

    private val RID_INVALID = Regex("[^a-zA-Z0-9_.-]")
    private val CLS_INVALID = Regex("[^a-zA-Z0-9_$]")
    private val ACT_INVALID = Regex("[^a-zA-Z0-9_.$]")
    private val LONG_DIGIT_RUN = Regex("\\d{4,}")
    private val PURE_DIGITS = Regex("^\\d+$")
    private val HEX_ID = Regex("^[0-9a-f]{12,}$", RegexOption.IGNORE_CASE)
    private val FINGERPRINT_FORMAT = Regex("^act=([^|]*)(?:\\|rid=([^|]*))?(?:\\|cls=([^|]*))?$")

    fun fromScreenTree(tree: ScreenTree, activity: String = ""): String {
        val resourceIds = tree.nodes.mapNotNull { it.viewId }
        val classNames = tree.nodes.map { it.role }
        return build(
            activity = activity.ifBlank { tree.packageName },
            resourceIds = resourceIds,
            classNames = classNames,
        )
    }

    fun build(
        activity: String,
        resourceIds: Iterable<String>,
        classNames: Iterable<String>,
    ): String {
        val cleanAct = normalizeActivity(activity)
        val cleanRids = resourceIds
            .mapNotNull { normalizeResourceId(it) }
            .distinct()
            .sorted()
            .take(MAX_RESOURCE_IDS)
        val cleanClasses = classNames
            .mapNotNull { normalizeClassName(it) }
            .distinct()
            .sorted()
            .take(MAX_CLASS_NAMES)
        val raw = "act=$cleanAct|rid=${cleanRids.joinToString(",")}|cls=${cleanClasses.joinToString(",")}"
        return if (raw.length <= MemoryLimits.MAX_FINGERPRINT_CHARS) {
            raw
        } else {
            val ridTrimmed = cleanRids.take(4).joinToString(",")
            val clsTrimmed = cleanClasses.take(4).joinToString(",")
            "act=$cleanAct|rid=$ridTrimmed|cls=$clsTrimmed".take(MemoryLimits.MAX_FINGERPRINT_CHARS)
        }
    }

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val match = FINGERPRINT_FORMAT.matchEntire(trimmed) ?: return ""
        val act = match.groupValues[1]
        val rids = match.groupValues[2].split(",").filter { it.isNotBlank() }
        val classes = match.groupValues[3].split(",").filter { it.isNotBlank() }
        return build(act, rids, classes)
    }

    fun normalizeActivity(raw: String): String {
        val candidate = raw.trim()
            .substringBefore(' ')
            .substringAfterLast('/')
            .substringAfterLast('.')
        val cleaned = ACT_INVALID.replace(candidate, "").trim('.').take(MemoryLimits.MAX_ACTIVITY_CHARS)
        return cleaned.ifEmpty { "unknown" }
    }

    fun normalizeResourceId(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val suffix = trimmed.substringAfter(":id/", trimmed).substringAfterLast('/')
        if (suffix.isEmpty() || suffix.any { it.isWhitespace() }) return null
        val cleaned = RID_INVALID.replace(suffix, "").trim('.', '-', '_').lowercase()
        if (cleaned.length < 2 || cleaned.length > 48) return null
        if (PURE_DIGITS.matches(cleaned) || LONG_DIGIT_RUN.containsMatchIn(cleaned) || HEX_ID.matches(cleaned)) {
            return null
        }
        return cleaned
    }

    fun normalizeClassName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val shortName = trimmed.substringAfterLast('.')
        val cleaned = CLS_INVALID.replace(shortName, "").trim('$', '_').lowercase()
        if (cleaned.length < 2 || cleaned.length > 40) return null
        if (PURE_DIGITS.matches(cleaned) || LONG_DIGIT_RUN.containsMatchIn(cleaned) || HEX_ID.matches(cleaned)) {
            return null
        }
        return cleaned
    }

    fun activityOf(fingerprint: String): String {
        val match = FINGERPRINT_FORMAT.matchEntire(fingerprint.trim()) ?: return ""
        return normalizeActivity(match.groupValues[1])
    }

    fun matchesStructural(a: String, b: String): Boolean {
        val normA = normalize(a)
        val normB = normalize(b)
        return normA.isNotEmpty() && normA == normB
    }
}
