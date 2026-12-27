package app.maya.agent.memory

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

interface MemoryBackend {
    fun upsertFact(fact: UserFact)
    fun getFact(key: String): UserFact?
    fun listFacts(): List<UserFact>
    fun deleteFact(key: String): Boolean
    fun clearFacts()

    fun upsertContext(entry: ActiveContext)
    fun getContext(key: String): ActiveContext?
    fun listContext(contextId: String? = null): List<ActiveContext>
    fun deleteContext(key: String): Boolean
    fun deleteContextGroup(contextId: String): Int
    fun pruneExpiredContext(nowMs: Long): Int
    fun clearContext()

    fun upsertSkill(skill: AppSkill)
    fun getSkill(id: String): AppSkill?
    fun listSkills(appPkg: String? = null): List<AppSkill>
    fun deleteSkill(id: String): Boolean
    fun clearSkills()

    fun upsertNote(note: AppNote)
    fun listNotes(appPkg: String? = null): List<AppNote>
    fun deleteNote(id: String): Boolean
    fun clearNotes()

    fun insertSummary(summary: SessionSummary)
    fun listSummaries(limit: Int): List<SessionSummary>
    fun deleteSummary(id: String): Boolean
    fun clearSummaries()

    fun close()
}

class InMemoryMemoryBackend : MemoryBackend {
    private val lock = Any()
    private val facts = LinkedHashMap<String, UserFact>()
    private val context = LinkedHashMap<String, ActiveContext>()
    private val skills = LinkedHashMap<String, AppSkill>()
    private val notes = LinkedHashMap<String, AppNote>()
    private val summaries = ArrayList<SessionSummary>()

    override fun upsertFact(fact: UserFact) = synchronized(lock) { facts[fact.key] = fact }
    override fun getFact(key: String): UserFact? = synchronized(lock) { facts[key] }
    override fun listFacts(): List<UserFact> = synchronized(lock) { facts.values.sortedByDescending { it.updatedAt } }
    override fun deleteFact(key: String): Boolean = synchronized(lock) { facts.remove(key) != null }
    override fun clearFacts() = synchronized(lock) { facts.clear() }

    override fun upsertContext(entry: ActiveContext) = synchronized(lock) { context[entry.key] = entry }
    override fun getContext(key: String): ActiveContext? = synchronized(lock) { context[key] }
    override fun listContext(contextId: String?): List<ActiveContext> = synchronized(lock) {
        val values = if (contextId == null) context.values else context.values.filter { it.contextId == contextId }
        values.sortedByDescending { it.updatedAt }
    }
    override fun deleteContext(key: String): Boolean = synchronized(lock) { context.remove(key) != null }
    override fun deleteContextGroup(contextId: String): Int = synchronized(lock) {
        val before = context.size
        context.entries.removeAll { it.value.contextId == contextId }
        before - context.size
    }
    override fun pruneExpiredContext(nowMs: Long): Int = synchronized(lock) {
        val before = context.size
        context.entries.removeAll { it.value.expiresAt != null && it.value.expiresAt!! <= nowMs }
        before - context.size
    }
    override fun clearContext() = synchronized(lock) { context.clear() }

    override fun upsertSkill(skill: AppSkill) = synchronized(lock) { skills[skill.id] = skill }
    override fun getSkill(id: String): AppSkill? = synchronized(lock) { skills[id] }
    override fun listSkills(appPkg: String?): List<AppSkill> = synchronized(lock) {
        val values = if (appPkg.isNullOrBlank()) skills.values else skills.values.filter { it.appPkg == appPkg }
        values.sortedWith(compareByDescending<AppSkill> { it.successCount }.thenByDescending { it.updatedAt })
    }
    override fun deleteSkill(id: String): Boolean = synchronized(lock) { skills.remove(id) != null }
    override fun clearSkills() = synchronized(lock) { skills.clear() }

    override fun upsertNote(note: AppNote) = synchronized(lock) { notes[note.id] = note }
    override fun listNotes(appPkg: String?): List<AppNote> = synchronized(lock) {
        val values = if (appPkg.isNullOrBlank()) notes.values else notes.values.filter { it.appPkg == appPkg }
        values.sortedWith(compareByDescending<AppNote> { it.hitCount }.thenByDescending { it.updatedAt })
    }
    override fun deleteNote(id: String): Boolean = synchronized(lock) { notes.remove(id) != null }
    override fun clearNotes() = synchronized(lock) { notes.clear() }

    override fun insertSummary(summary: SessionSummary) {
        synchronized(lock) {
            summaries.removeAll { it.id == summary.id }
            summaries.add(summary)
        }
    }
    override fun listSummaries(limit: Int): List<SessionSummary> = synchronized(lock) {
        if (limit <= 0) emptyList() else summaries.sortedByDescending { it.createdAt }.take(limit)
    }
    override fun deleteSummary(id: String): Boolean = synchronized(lock) { summaries.removeAll { it.id == id } }
    override fun clearSummaries() = synchronized(lock) { summaries.clear() }

    override fun close() = Unit
}

class SqliteMemoryBackend(
    context: Context,
    dbName: String = DEFAULT_DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION), MemoryBackend {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS user_facts (key TEXT PRIMARY KEY, value TEXT NOT NULL, category TEXT NOT NULL, tokens TEXT NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS active_context (key TEXT PRIMARY KEY, value TEXT NOT NULL, context_id TEXT NOT NULL, expires_at INTEGER, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS app_skills (id TEXT PRIMARY KEY, app_pkg TEXT NOT NULL, goal_pattern TEXT NOT NULL, plan_json TEXT NOT NULL, tokens TEXT NOT NULL, success_count INTEGER NOT NULL, failure_count INTEGER NOT NULL, last_used_at INTEGER NOT NULL, last_failed_at INTEGER, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS app_notes (id TEXT PRIMARY KEY, app_pkg TEXT NOT NULL, activity TEXT NOT NULL, page_fingerprint TEXT NOT NULL, scope TEXT NOT NULL, note TEXT NOT NULL, recovery_hint TEXT NOT NULL, tokens TEXT NOT NULL, hit_count INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS session_summaries (id TEXT PRIMARY KEY, session_id TEXT NOT NULL, summary TEXT NOT NULL, outcome TEXT NOT NULL, app_pkg TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_active_context_ctx ON active_context(context_id, expires_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_skills_pkg ON app_skills(app_pkg, updated_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_notes_scope ON app_notes(app_pkg, scope, activity, page_fingerprint)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_session_summaries_created ON session_summaries(created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = onCreate(db)

    override fun upsertFact(fact: UserFact) = replace("user_facts") {
        put("key", fact.key); put("value", fact.value); put("category", fact.category)
        put("tokens", fact.tokens); put("updated_at", fact.updatedAt)
    }

    override fun getFact(key: String): UserFact? =
        queryOne("user_facts", "key = ?", arrayOf(key)) { it.toFact() }

    override fun listFacts(): List<UserFact> =
        queryList("user_facts", null, null, "updated_at DESC", null) { it.toFact() }

    override fun deleteFact(key: String): Boolean = writableDatabase.delete("user_facts", "key = ?", arrayOf(key)) > 0
    override fun clearFacts() { writableDatabase.delete("user_facts", null, null) }

    override fun upsertContext(entry: ActiveContext) = replace("active_context") {
        put("key", entry.key); put("value", entry.value); put("context_id", entry.contextId)
        if (entry.expiresAt == null) putNull("expires_at") else put("expires_at", entry.expiresAt)
        put("updated_at", entry.updatedAt)
    }

    override fun getContext(key: String): ActiveContext? =
        queryOne("active_context", "key = ?", arrayOf(key)) { it.toContext() }

    override fun listContext(contextId: String?): List<ActiveContext> =
        queryList("active_context", contextId?.let { "context_id = ?" }, contextId?.let { arrayOf(it) }, "updated_at DESC", null) { it.toContext() }

    override fun deleteContext(key: String): Boolean = writableDatabase.delete("active_context", "key = ?", arrayOf(key)) > 0
    override fun deleteContextGroup(contextId: String): Int = writableDatabase.delete("active_context", "context_id = ?", arrayOf(contextId))
    override fun pruneExpiredContext(nowMs: Long): Int = writableDatabase.delete("active_context", "expires_at IS NOT NULL AND expires_at <= ?", arrayOf(nowMs.toString()))
    override fun clearContext() { writableDatabase.delete("active_context", null, null) }

    override fun upsertSkill(skill: AppSkill) = replace("app_skills") {
        put("id", skill.id); put("app_pkg", skill.appPkg); put("goal_pattern", skill.goalPattern)
        put("plan_json", skill.planJson); put("tokens", skill.tokens)
        put("success_count", skill.successCount); put("failure_count", skill.failureCount)
        put("last_used_at", skill.lastUsedAt)
        if (skill.lastFailedAt == null) putNull("last_failed_at") else put("last_failed_at", skill.lastFailedAt)
        put("updated_at", skill.updatedAt)
    }

    override fun getSkill(id: String): AppSkill? =
        queryOne("app_skills", "id = ?", arrayOf(id)) { it.toSkill() }

    override fun listSkills(appPkg: String?): List<AppSkill> {
        val filter = appPkg?.takeIf { it.isNotBlank() }
        return queryList("app_skills", filter?.let { "app_pkg = ?" }, filter?.let { arrayOf(it) }, "success_count DESC, updated_at DESC", null) { it.toSkill() }
    }

    override fun deleteSkill(id: String): Boolean = writableDatabase.delete("app_skills", "id = ?", arrayOf(id)) > 0
    override fun clearSkills() { writableDatabase.delete("app_skills", null, null) }

    override fun upsertNote(note: AppNote) = replace("app_notes") {
        put("id", note.id); put("app_pkg", note.appPkg); put("activity", note.activity)
        put("page_fingerprint", note.pageFingerprint); put("scope", note.scope.value)
        put("note", note.note); put("recovery_hint", note.recoveryHint)
        put("tokens", note.tokens); put("hit_count", note.hitCount); put("updated_at", note.updatedAt)
    }

    override fun listNotes(appPkg: String?): List<AppNote> {
        val filter = appPkg?.takeIf { it.isNotBlank() }
        return queryList("app_notes", filter?.let { "app_pkg = ?" }, filter?.let { arrayOf(it) }, "hit_count DESC, updated_at DESC", null) { it.toNote() }
    }

    override fun deleteNote(id: String): Boolean = writableDatabase.delete("app_notes", "id = ?", arrayOf(id)) > 0
    override fun clearNotes() { writableDatabase.delete("app_notes", null, null) }

    override fun insertSummary(summary: SessionSummary) = replace("session_summaries") {
        put("id", summary.id); put("session_id", summary.sessionId); put("summary", summary.summary)
        put("outcome", summary.outcome); put("app_pkg", summary.appPkg); put("created_at", summary.createdAt)
    }

    override fun listSummaries(limit: Int): List<SessionSummary> {
        if (limit <= 0) return emptyList()
        return queryList("session_summaries", null, null, "created_at DESC", limit.toString()) { it.toSummary() }
    }

    override fun deleteSummary(id: String): Boolean = writableDatabase.delete("session_summaries", "id = ?", arrayOf(id)) > 0
    override fun clearSummaries() { writableDatabase.delete("session_summaries", null, null) }

    private fun replace(table: String, fill: ContentValues.() -> Unit) {
        writableDatabase.insertWithOnConflict(table, null, ContentValues().apply(fill), SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun <T> queryOne(table: String, selection: String, args: Array<String>, map: (Cursor) -> T): T? =
        readableDatabase.query(table, null, selection, args, null, null, null, "1").use { c ->
            if (c.moveToFirst()) map(c) else null
        }

    private fun <T> queryList(table: String, selection: String?, args: Array<String>?, orderBy: String, limit: String?, map: (Cursor) -> T): List<T> =
        readableDatabase.query(table, null, selection, args, null, null, orderBy, limit).use { c ->
            buildList { while (c.moveToNext()) add(map(c)) }
        }

    private fun Cursor.str(col: String): String = getString(getColumnIndexOrThrow(col))
    private fun Cursor.lng(col: String): Long = getLong(getColumnIndexOrThrow(col))
    private fun Cursor.optLng(col: String): Long? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getLong(it) }
    private fun Cursor.num(col: String): Int = getInt(getColumnIndexOrThrow(col))

    private fun Cursor.toFact() = UserFact(str("key"), str("value"), str("category"), str("tokens"), lng("updated_at"))
    private fun Cursor.toContext() = ActiveContext(str("key"), str("value"), str("context_id"), optLng("expires_at"), lng("updated_at"))
    private fun Cursor.toSkill() = AppSkill(
        str("id"), str("app_pkg"), str("goal_pattern"), str("plan_json"), str("tokens"),
        num("success_count"), num("failure_count"), lng("last_used_at"), optLng("last_failed_at"), lng("updated_at"),
    )
    private fun Cursor.toNote() = AppNote(
        str("id"), str("app_pkg"), str("activity"), str("page_fingerprint"), NoteScope.fromValue(str("scope")),
        str("note"), str("recovery_hint"), str("tokens"), num("hit_count"), lng("updated_at"),
    )
    private fun Cursor.toSummary() = SessionSummary(str("id"), str("session_id"), str("summary"), str("outcome"), str("app_pkg"), lng("created_at"))

    companion object {
        const val DEFAULT_DB_NAME = "maya_memory.db"
        const val DB_VERSION = 1
    }
}

class MayaMemoryStore(
    private val backend: MemoryBackend,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logger: MemoryLogger? = null,
) {
    private val lock = Any()

    fun putFact(key: String, value: String, category: String = "profile"): UserFact? = synchronized(lock) {
        val cleanKey = MemoryText.cleanKey(key)
        val cleanValue = MemoryText.clean(value, MemoryLimits.MAX_VALUE_CHARS)
        val cleanCategory = MemoryText.cleanKey(category, MemoryLimits.MAX_CATEGORY_CHARS).ifEmpty { "profile" }
        if (cleanKey.isEmpty() || cleanValue.isEmpty()) return null
        val fact = UserFact(
            key = cleanKey,
            value = cleanValue,
            category = cleanCategory,
            tokens = MemoryText.tokenString("$cleanKey $cleanValue $cleanCategory"),
            updatedAt = clock(),
        )
        backend.upsertFact(fact)
        evictFacts()
        log("fact_put", "keyLen=${cleanKey.length} valLen=${cleanValue.length} catLen=${cleanCategory.length}")
        fact
    }

    fun getFact(key: String): UserFact? = synchronized(lock) {
        MemoryText.cleanKey(key).takeIf { it.isNotEmpty() }?.let { backend.getFact(it) }
    }

    fun listFacts(query: String = "", limit: Int = 8): List<UserFact> = synchronized(lock) {
        if (limit <= 0) return emptyList()
        val all = backend.listFacts()
        if (all.isEmpty()) return emptyList()
        val qTokens = MemoryText.tokenize(query)
        if (qTokens.isEmpty()) return all.take(limit)
        val matched = all
            .map { it to MemoryText.tokenOverlapScore(qTokens, MemoryText.tokenize(it.tokens.ifBlank { "${it.key} ${it.value}" })) }
            .filter { it.second > 0.0 }
            .sortedWith(compareByDescending<Pair<UserFact, Double>> { it.second }.thenByDescending { it.first.updatedAt })
            .map { it.first }
        if (matched.size >= limit) return matched.take(limit)
        val chosen = matched.map { it.key }.toSet()
        (matched + all.filterNot { it.key in chosen }).take(limit)
    }

    fun deleteFact(key: String): Boolean = synchronized(lock) {
        val cleanKey = MemoryText.cleanKey(key)
        if (cleanKey.isEmpty()) return false
        val deleted = backend.deleteFact(cleanKey)
        log("fact_del", "deleted=$deleted keyLen=${cleanKey.length}")
        deleted
    }

    fun setContactHabit(contactName: String, habit: String): UserFact? {
        val cleanName = MemoryText.cleanKey(contactName)
        if (cleanName.isEmpty()) return null
        return putFact(MemoryLimits.PREFIX_CONTACT_HABIT + cleanName, habit, category = "contact_habit")
    }

    fun getContactHabit(contactName: String): String? {
        val cleanName = MemoryText.cleanKey(contactName)
        if (cleanName.isEmpty()) return null
        return getFact(MemoryLimits.PREFIX_CONTACT_HABIT + cleanName)?.value
    }

    fun putContext(key: String, value: String, contextId: String = "", ttlMs: Long? = null): ActiveContext? = synchronized(lock) {
        val cleanKey = MemoryText.cleanKey(key)
        val cleanValue = MemoryText.clean(value, MemoryLimits.MAX_VALUE_CHARS)
        val cleanContextId = MemoryText.cleanKey(contextId, MemoryLimits.MAX_KEY_CHARS)
        if (cleanKey.isEmpty() || cleanValue.isEmpty()) return null
        val now = clock()
        val expiresAt = ttlMs?.takeIf { it > 0L }?.let { now + it }
        val entry = ActiveContext(cleanKey, cleanValue, cleanContextId, expiresAt, now)
        backend.upsertContext(entry)
        backend.pruneExpiredContext(now)
        evictContext()
        log("ctx_put", "keyLen=${cleanKey.length} valLen=${cleanValue.length} hasTtl=${expiresAt != null}")
        entry
    }

    fun getContext(key: String): ActiveContext? = synchronized(lock) {
        val cleanKey = MemoryText.cleanKey(key)
        if (cleanKey.isEmpty()) return null
        backend.pruneExpiredContext(clock())
        backend.getContext(cleanKey)
    }

    fun listActiveContext(contextId: String? = null): List<ActiveContext> = synchronized(lock) {
        backend.pruneExpiredContext(clock())
        backend.listContext(contextId?.let { MemoryText.cleanKey(it) }?.takeIf { it.isNotEmpty() })
    }

    fun clearContext(contextId: String? = null) = synchronized(lock) {
        if (contextId.isNullOrBlank()) {
            backend.clearContext()
            log("ctx_clear", "all=true")
        } else {
            val cleanCtx = MemoryText.cleanKey(contextId)
            val removed = if (cleanCtx.isEmpty()) 0 else backend.deleteContextGroup(cleanCtx)
            log("ctx_clear", "all=false removed=$removed")
        }
    }

    fun setTripCompanions(companions: List<String>, contextId: String = MemoryLimits.DEFAULT_TRIP_CONTEXT_ID): ActiveContext? =
        putContext(MemoryLimits.KEY_COMPANIONS, MemoryText.encodeList(companions), contextId = contextId)

    fun getTripCompanions(contextId: String = MemoryLimits.DEFAULT_TRIP_CONTEXT_ID): List<String> =
        readScopedList(MemoryLimits.KEY_COMPANIONS, contextId)

    fun markCompanionMessaged(name: String, contextId: String = MemoryLimits.DEFAULT_TRIP_CONTEXT_ID): ActiveContext? {
        val cleanName = MemoryText.clean(name, MemoryLimits.MAX_KEY_CHARS)
        if (cleanName.isEmpty()) return null
        val current = getMessagedCompanions(contextId)
        val merged = if (current.any { it.equals(cleanName, ignoreCase = true) }) current else current + cleanName
        return putContext(MemoryLimits.KEY_MESSAGED_COMPANIONS, MemoryText.encodeList(merged), contextId = contextId)
    }

    fun getMessagedCompanions(contextId: String = MemoryLimits.DEFAULT_TRIP_CONTEXT_ID): List<String> =
        readScopedList(MemoryLimits.KEY_MESSAGED_COMPANIONS, contextId)

    fun getUnmessagedCompanions(contextId: String = MemoryLimits.DEFAULT_TRIP_CONTEXT_ID): List<String> {
        val companions = getTripCompanions(contextId)
        if (companions.isEmpty()) return emptyList()
        val messaged = getMessagedCompanions(contextId).map { it.lowercase() }.toSet()
        return companions.filterNot { it.lowercase() in messaged }
    }

    fun recordSkillSuccess(appPkg: String, goalPattern: String, planJson: String): AppSkill? = synchronized(lock) {
        val cleanPkg = MemoryText.cleanPackage(appPkg)
        val cleanGoal = MemoryText.clean(goalPattern, MemoryLimits.MAX_GOAL_CHARS)
        val cleanPlan = MemoryText.cleanJson(planJson) ?: return null
        if (cleanPkg.isEmpty() || cleanGoal.isEmpty()) return null
        val id = skillId(cleanPkg, cleanGoal)
        val now = clock()
        val existing = backend.getSkill(id)
        val skill = AppSkill(
            id = id,
            appPkg = cleanPkg,
            goalPattern = cleanGoal,
            planJson = cleanPlan,
            tokens = MemoryText.tokenString("$cleanPkg $cleanGoal"),
            successCount = (existing?.successCount ?: 0) + 1,
            failureCount = existing?.failureCount ?: 0,
            lastUsedAt = now,
            lastFailedAt = null,
            updatedAt = now,
        )
        backend.upsertSkill(skill)
        evictSkills()
        log("skill_ok", "pkgLen=${cleanPkg.length} ok=${skill.successCount} fail=${skill.failureCount}")
        skill
    }

    fun recordSkillFailure(appPkg: String, goalPattern: String): AppSkill? = synchronized(lock) {
        val cleanPkg = MemoryText.cleanPackage(appPkg)
        val cleanGoal = MemoryText.clean(goalPattern, MemoryLimits.MAX_GOAL_CHARS)
        if (cleanPkg.isEmpty() || cleanGoal.isEmpty()) return null
        val existing = backend.getSkill(skillId(cleanPkg, cleanGoal)) ?: return null
        val now = clock()
        val updated = existing.copy(failureCount = existing.failureCount + 1, lastFailedAt = now, updatedAt = now)
        backend.upsertSkill(updated)
        log("skill_fail", "pkgLen=${cleanPkg.length} ok=${updated.successCount} fail=${updated.failureCount}")
        updated
    }

    fun findMatchingSkill(
        appPkg: String,
        goal: String,
        minTokenScore: Double = 0.5,
        cooldownMs: Long = MemoryLimits.SKILL_FAILURE_COOLDOWN_MS,
    ): AppSkill? = synchronized(lock) {
        val cleanPkg = MemoryText.cleanPackage(appPkg)
        val cleanGoal = MemoryText.clean(goal, MemoryLimits.MAX_GOAL_CHARS)
        if (cleanGoal.isEmpty()) return null
        val now = clock()
        val candidates = backend.listSkills(cleanPkg.ifEmpty { null }).filterNot { it.isCoolingDown(now, cooldownMs) }
        if (candidates.isEmpty()) return null
        candidates.firstOrNull { it.goalPattern.equals(cleanGoal, ignoreCase = true) }?.let { return it }
        val qTokens = MemoryText.tokenize(cleanGoal)
        if (qTokens.isEmpty()) return null
        candidates
            .map { it to MemoryText.tokenOverlapScore(qTokens, MemoryText.tokenize(it.tokens.ifBlank { it.goalPattern })) }
            .filter { it.second >= minTokenScore }
            .sortedWith(
                compareByDescending<Pair<AppSkill, Double>> { it.second }
                    .thenByDescending { it.first.successCount }
                    .thenByDescending { it.first.lastUsedAt },
            )
            .firstOrNull()?.first
    }

    fun listSkills(appPkg: String? = null): List<AppSkill> = synchronized(lock) {
        backend.listSkills(appPkg?.let { MemoryText.cleanPackage(it) }?.takeIf { it.isNotEmpty() })
    }

    fun deleteSkill(id: String): Boolean = synchronized(lock) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return false
        val deleted = backend.deleteSkill(cleanId)
        log("skill_del", "deleted=$deleted")
        deleted
    }

    fun recordNote(
        appPkg: String,
        note: String,
        recoveryHint: String = "",
        activity: String = "",
        pageFingerprint: String = "",
    ): AppNote? = synchronized(lock) {
        val cleanPkg = MemoryText.cleanPackage(appPkg)
        val cleanNote = MemoryText.clean(note, MemoryLimits.MAX_NOTE_CHARS)
        if (cleanPkg.isEmpty() || cleanNote.isEmpty()) return null
        val cleanRecovery = MemoryText.clean(recoveryHint, MemoryLimits.MAX_NOTE_CHARS)
        val cleanFp = PageFingerprint.normalize(pageFingerprint)
        val cleanActivity = when {
            activity.isNotBlank() -> PageFingerprint.normalizeActivity(activity)
            cleanFp.isNotEmpty() -> PageFingerprint.activityOf(cleanFp)
            else -> ""
        }
        val scope = when {
            cleanFp.isNotEmpty() -> NoteScope.PAGE
            cleanActivity.isNotEmpty() -> NoteScope.ACTIVITY
            else -> NoteScope.APP
        }
        val id = noteId(cleanPkg, scope, cleanActivity, cleanFp, cleanNote)
        val existing = backend.listNotes(cleanPkg).firstOrNull { it.id == id }
        val entry = AppNote(
            id = id,
            appPkg = cleanPkg,
            activity = cleanActivity,
            pageFingerprint = cleanFp,
            scope = scope,
            note = cleanNote,
            recoveryHint = cleanRecovery.ifEmpty { existing?.recoveryHint.orEmpty() },
            tokens = MemoryText.tokenString("$cleanPkg $cleanActivity $cleanNote $cleanRecovery"),
            hitCount = (existing?.hitCount ?: 0) + 1,
            updatedAt = clock(),
        )
        backend.upsertNote(entry)
        evictNotes()
        log("note_put", "scope=${scope.value} hits=${entry.hitCount} noteLen=${cleanNote.length}")
        entry
    }

    fun findScopedNotes(
        appPkg: String,
        activity: String = "",
        pageFingerprint: String = "",
        query: String = "",
        limit: Int = 5,
    ): List<AppNote> = synchronized(lock) {
        if (limit <= 0) return emptyList()
        val cleanPkg = MemoryText.cleanPackage(appPkg)
        if (cleanPkg.isEmpty()) return emptyList()
        val cleanFp = PageFingerprint.normalize(pageFingerprint)
        val cleanActivity = when {
            activity.isNotBlank() -> PageFingerprint.normalizeActivity(activity)
            cleanFp.isNotEmpty() -> PageFingerprint.activityOf(cleanFp)
            else -> ""
        }
        val qTokens = MemoryText.tokenize(query)
        val appNotes = backend.listNotes(cleanPkg)
        if (appNotes.isEmpty()) return emptyList()

        fun rank(notes: List<AppNote>) = notes.sortedWith(
            compareByDescending<AppNote> {
                if (qTokens.isEmpty()) 0.0
                else MemoryText.tokenOverlapScore(qTokens, MemoryText.tokenize(it.tokens.ifBlank { "${it.note} ${it.recoveryHint}" }))
            }.thenByDescending { it.hitCount }.thenByDescending { it.updatedAt },
        )

        val buckets = listOf(
            if (cleanFp.isNotEmpty()) rank(appNotes.filter { it.scope == NoteScope.PAGE && PageFingerprint.matchesStructural(it.pageFingerprint, cleanFp) }) else emptyList(),
            if (cleanActivity.isNotEmpty()) rank(appNotes.filter { it.scope == NoteScope.ACTIVITY && it.activity.equals(cleanActivity, ignoreCase = true) }) else emptyList(),
            rank(appNotes.filter { it.scope == NoteScope.APP }),
        )
        val out = ArrayList<AppNote>(limit)
        val seen = LinkedHashSet<String>()
        for (bucket in buckets) {
            for (note in bucket) {
                if (seen.add(note.id)) {
                    out.add(note)
                    if (out.size >= limit) return out
                }
            }
        }
        out
    }

    fun deleteNote(id: String): Boolean = synchronized(lock) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return false
        val deleted = backend.deleteNote(cleanId)
        log("note_del", "deleted=$deleted")
        deleted
    }

    fun addSessionSummary(summary: String, sessionId: String = "default", outcome: String = "", appPkg: String = ""): SessionSummary? = synchronized(lock) {
        val cleanSummary = MemoryText.clean(summary, MemoryLimits.MAX_SUMMARY_CHARS)
        if (cleanSummary.isEmpty()) return null
        val cleanSession = MemoryText.cleanKey(sessionId, MemoryLimits.MAX_SESSION_ID_CHARS).ifEmpty { "default" }
        val cleanOutcome = MemoryText.cleanKey(outcome, MemoryLimits.MAX_OUTCOME_CHARS)
        val cleanPkg = MemoryText.cleanPackage(appPkg)
        val now = clock()
        val entry = SessionSummary(MemoryText.stableHash("$cleanSession|$now|$cleanSummary", 24), cleanSession, cleanSummary, cleanOutcome, cleanPkg, now)
        backend.insertSummary(entry)
        evictSummaries()
        log("summary_put", "len=${cleanSummary.length} hasOutcome=${cleanOutcome.isNotEmpty()}")
        entry
    }

    fun latestSessionSummary(): SessionSummary? = synchronized(lock) { backend.listSummaries(1).firstOrNull() }
    fun recentSessionSummaries(limit: Int = 3): List<SessionSummary> = synchronized(lock) { backend.listSummaries(limit) }

    fun retrieve(
        query: String,
        appPkg: String = "",
        activity: String = "",
        pageFingerprint: String = "",
        contextId: String? = null,
        factLimit: Int = 6,
        noteLimit: Int = 5,
        skillMinScore: Double = 0.5,
        cooldownMs: Long = MemoryLimits.SKILL_FAILURE_COOLDOWN_MS,
    ): MemorySnapshot = synchronized(lock) {
        val skill = findMatchingSkill(appPkg, query, skillMinScore, cooldownMs)
        val notes = findScopedNotes(appPkg, activity, pageFingerprint, query, noteLimit)
        val facts = listFacts(query, factLimit)
        val context = listActiveContext(contextId)
        val unmessaged = getUnmessagedCompanions(contextId ?: MemoryLimits.DEFAULT_TRIP_CONTEXT_ID)
        val summary = latestSessionSummary()
        log("retrieve", "skillHit=${skill != null} notes=${notes.size} facts=${facts.size} ctx=${context.size} unmessaged=${unmessaged.size} hasSummary=${summary != null}")
        MemorySnapshot(skill, notes, facts, context, unmessaged, summary)
    }

    fun clearAll() = synchronized(lock) {
        backend.clearFacts(); backend.clearContext(); backend.clearSkills(); backend.clearNotes(); backend.clearSummaries()
        log("clear_all", "done=true")
    }

    fun close() = synchronized(lock) { backend.close() }

    private fun readScopedList(key: String, contextId: String): List<String> {
        val entry = getContext(key) ?: return emptyList()
        if (contextId.isNotBlank() && entry.contextId.isNotBlank() && entry.contextId != MemoryText.cleanKey(contextId)) {
            return emptyList()
        }
        return MemoryText.parseList(entry.value)
    }

    private fun evictFacts() {
        val all = backend.listFacts()
        if (all.size > MemoryLimits.MAX_FACTS) all.drop(MemoryLimits.MAX_FACTS).forEach { backend.deleteFact(it.key) }
    }

    private fun evictContext() {
        val all = backend.listContext(null)
        if (all.size > MemoryLimits.MAX_CONTEXT_ENTRIES) all.drop(MemoryLimits.MAX_CONTEXT_ENTRIES).forEach { backend.deleteContext(it.key) }
    }

    private fun evictSkills() {
        val all = backend.listSkills(null)
        if (all.size <= MemoryLimits.MAX_SKILLS) return
        val keep = all.sortedWith(compareByDescending<AppSkill> { it.successCount }.thenByDescending { it.lastUsedAt }.thenByDescending { it.updatedAt })
            .take(MemoryLimits.MAX_SKILLS).map { it.id }.toSet()
        all.filterNot { it.id in keep }.forEach { backend.deleteSkill(it.id) }
    }

    private fun evictNotes() {
        val all = backend.listNotes(null)
        if (all.size <= MemoryLimits.MAX_NOTES) return
        val keep = all.sortedWith(compareByDescending<AppNote> { it.hitCount }.thenByDescending { it.updatedAt })
            .take(MemoryLimits.MAX_NOTES).map { it.id }.toSet()
        all.filterNot { it.id in keep }.forEach { backend.deleteNote(it.id) }
    }

    private fun evictSummaries() {
        val all = backend.listSummaries(MemoryLimits.MAX_SUMMARIES + 20)
        if (all.size > MemoryLimits.MAX_SUMMARIES) all.drop(MemoryLimits.MAX_SUMMARIES).forEach { backend.deleteSummary(it.id) }
    }

    private fun skillId(appPkg: String, goalPattern: String): String =
        MemoryText.stableHash("$appPkg|${goalPattern.lowercase()}", 24)

    private fun noteId(appPkg: String, scope: NoteScope, activity: String, pageFingerprint: String, note: String): String =
        MemoryText.stableHash("$appPkg|${scope.value}|${activity.lowercase()}|$pageFingerprint|${note.lowercase()}", 24)

    private fun log(event: String, detail: String) {
        logger?.log(event, detail)
    }

    companion object {
        fun openAndroid(context: Context, dbName: String = SqliteMemoryBackend.DEFAULT_DB_NAME, logger: MemoryLogger? = null): MayaMemoryStore =
            MayaMemoryStore(SqliteMemoryBackend(context.applicationContext, dbName), logger = logger)

        fun inMemory(clock: () -> Long = System::currentTimeMillis, logger: MemoryLogger? = null): MayaMemoryStore =
            MayaMemoryStore(InMemoryMemoryBackend(), clock = clock, logger = logger)
    }
}
