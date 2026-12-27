package app.maya.agent.memory

import app.maya.agent.core.promptSafeLabel
import org.json.JSONArray
import java.security.MessageDigest

object MemoryLimits {
    const val MAX_KEY_CHARS = 80
    const val MAX_VALUE_CHARS = 240
    const val MAX_GOAL_CHARS = 200
    const val MAX_PLAN_JSON_CHARS = 4000
    const val MAX_NOTE_CHARS = 320
    const val MAX_SUMMARY_CHARS = 320
    const val MAX_PKG_CHARS = 128
    const val MAX_ACTIVITY_CHARS = 64
    const val MAX_FINGERPRINT_CHARS = 360
    const val MAX_CATEGORY_CHARS = 48
    const val MAX_OUTCOME_CHARS = 48
    const val MAX_SESSION_ID_CHARS = 64
    const val MAX_TOKENS_CHARS = 400
    const val MAX_FACTS = 64
    const val MAX_CONTEXT_ENTRIES = 64
    const val MAX_SKILLS = 120
    const val MAX_NOTES = 200
    const val MAX_SUMMARIES = 40
    const val MAX_LIST_ITEMS = 32
    const val MAX_PROMPT_CHARS = 1400
    const val SKILL_FAILURE_COOLDOWN_MS = 60L * 60L * 1000L
    const val DEFAULT_TRIP_CONTEXT_ID = "active_trip"
    const val KEY_COMPANIONS = "companions"
    const val KEY_MESSAGED_COMPANIONS = "messaged_companions"
    const val KEY_PACKING_ITEMS = "packing_items"
    const val PREFIX_CONTACT_HABIT = "contact_habit:"
}

data class UserFact(
    val key: String,
    val value: String,
    val category: String = "profile",
    val tokens: String = "",
    val updatedAt: Long = 0L,
)

data class ActiveContext(
    val key: String,
    val value: String,
    val contextId: String = "",
    val expiresAt: Long? = null,
    val updatedAt: Long = 0L,
)

data class AppSkill(
    val id: String,
    val appPkg: String,
    val goalPattern: String,
    val planJson: String,
    val tokens: String = "",
    val successCount: Int = 1,
    val failureCount: Int = 0,
    val lastUsedAt: Long = 0L,
    val lastFailedAt: Long? = null,
    val updatedAt: Long = 0L,
) {
    fun isCoolingDown(nowMs: Long, cooldownMs: Long = MemoryLimits.SKILL_FAILURE_COOLDOWN_MS): Boolean {
        val failedAt = lastFailedAt ?: return false
        return cooldownMs > 0L && nowMs - failedAt in 0L until cooldownMs
    }
}

enum class NoteScope(val value: String) {
    PAGE("page"),
    ACTIVITY("activity"),
    APP("app");

    companion object {
        fun fromValue(raw: String?): NoteScope =
            entries.firstOrNull { it.value.equals(raw?.trim(), ignoreCase = true) } ?: APP
    }
}

data class AppNote(
    val id: String,
    val appPkg: String,
    val activity: String = "",
    val pageFingerprint: String = "",
    val scope: NoteScope = NoteScope.APP,
    val note: String,
    val recoveryHint: String = "",
    val tokens: String = "",
    val hitCount: Int = 1,
    val updatedAt: Long = 0L,
)

data class SessionSummary(
    val id: String,
    val sessionId: String,
    val summary: String,
    val outcome: String = "",
    val appPkg: String = "",
    val createdAt: Long = 0L,
)

data class MemorySnapshot(
    val skill: AppSkill? = null,
    val notes: List<AppNote> = emptyList(),
    val userFacts: List<UserFact> = emptyList(),
    val activeContext: List<ActiveContext> = emptyList(),
    val unmessagedCompanions: List<String> = emptyList(),
    val latestSummary: SessionSummary? = null,
) {
    val isEmpty: Boolean
        get() = skill == null &&
            notes.isEmpty() &&
            userFacts.isEmpty() &&
            activeContext.isEmpty() &&
            unmessagedCompanions.isEmpty() &&
            latestSummary == null
}

fun interface MemoryLogger {
    fun log(event: String, detail: String)
}

object MemoryText {
    private val CONTROL_CHARS = Regex("[\\u0000-\\u001F\\u007F]")
    private val WHITESPACE = Regex("\\s+")
    private val TOKEN_SPLIT = Regex("[^\\p{L}\\p{N}]+")
    private val KEY_INVALID = Regex("[^a-z0-9_.:-]")
    private val PKG_INVALID = Regex("[^a-zA-Z0-9_.-]")
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "into", "your", "are",
        "was", "were", "has", "have", "had", "not", "but", "can", "will", "just",
        "to", "of", "in", "on", "at", "by", "or", "as", "is", "it", "be", "my", "me",
    )

    fun clean(raw: String, maxChars: Int): String {
        if (maxChars <= 0) return ""
        val sanitized = promptSafeLabel(raw)
            .replace(CONTROL_CHARS, " ")
            .replace(WHITESPACE, " ")
            .trim()
        return if (sanitized.length <= maxChars) sanitized else sanitized.take(maxChars).trimEnd()
    }

    fun cleanKey(raw: String, maxChars: Int = MemoryLimits.MAX_KEY_CHARS): String {
        val cleaned = clean(raw, maxChars).lowercase().replace(WHITESPACE, "_")
        return KEY_INVALID.replace(cleaned, "").trim('_', '.', ':', '-').take(maxChars)
    }

    fun cleanPackage(raw: String): String {
        val cleaned = clean(raw, MemoryLimits.MAX_PKG_CHARS).lowercase()
        return PKG_INVALID.replace(cleaned, "").take(MemoryLimits.MAX_PKG_CHARS)
    }

    fun cleanJson(raw: String, maxChars: Int = MemoryLimits.MAX_PLAN_JSON_CHARS): String? {
        val trimmed = raw.replace(CONTROL_CHARS, "").trim()
        if (trimmed.isEmpty() || trimmed.length > maxChars) return null
        val first = trimmed.first()
        val last = trimmed.last()
        val looksLikeJson = (first == '{' && last == '}') || (first == '[' && last == ']')
        return if (looksLikeJson) trimmed else null
    }

    fun tokenize(raw: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (part in clean(raw, MemoryLimits.MAX_TOKENS_CHARS).lowercase().split(TOKEN_SPLIT)) {
            if (part.length >= 2 && part !in STOP_WORDS) {
                out.add(part)
            }
        }
        return out
    }

    fun tokenString(raw: String): String {
        return tokenize(raw).sorted().joinToString(" ").take(MemoryLimits.MAX_TOKENS_CHARS).trimEnd()
    }

    fun tokenOverlapScore(queryTokens: Set<String>, targetTokens: Set<String>): Double {
        if (queryTokens.isEmpty() || targetTokens.isEmpty()) return 0.0
        val overlap = queryTokens.count { it in targetTokens }.toDouble()
        if (overlap == 0.0) return 0.0
        val coverage = overlap / queryTokens.size.toDouble()
        val jaccard = overlap / (queryTokens.size + targetTokens.size - overlap)
        return (coverage * 0.7) + (jaccard * 0.3)
    }

    fun parseList(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val candidates = if (trimmed.startsWith("[")) {
            runCatching {
                val arr = JSONArray(trimmed)
                buildList {
                    for (i in 0 until arr.length()) {
                        add(arr.optString(i))
                    }
                }
            }.getOrElse { emptyList() }
        } else {
            trimmed.split(",")
        }
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (item in candidates) {
            val cleaned = clean(item, MemoryLimits.MAX_KEY_CHARS)
            if (cleaned.isEmpty()) continue
            val norm = cleaned.lowercase()
            if (seen.add(norm)) {
                result.add(cleaned)
                if (result.size >= MemoryLimits.MAX_LIST_ITEMS) break
            }
        }
        return result
    }

    fun encodeList(items: List<String>): String {
        val seen = LinkedHashSet<String>()
        val arr = JSONArray()
        for (item in items) {
            val cleaned = clean(item, MemoryLimits.MAX_KEY_CHARS)
            if (cleaned.isEmpty()) continue
            if (seen.add(cleaned.lowercase())) {
                arr.put(cleaned)
                if (arr.length() >= MemoryLimits.MAX_LIST_ITEMS) break
            }
        }
        return arr.toString()
    }

    fun stableHash(raw: String, length: Int = 24): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(length)
    }
}
