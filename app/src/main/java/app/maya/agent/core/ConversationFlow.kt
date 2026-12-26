package app.maya.agent.core

sealed class FlowState {
    data object Idle : FlowState()
    data class DraftingMessage(
        val contact: String? = null,
        val draft: String? = null,
        val app: String = "whatsapp",
        val clarifyLeft: Int = ConversationFlow.DEFAULT_CLARIFY_LEFT,
    ) : FlowState()
    data class EditingDraft(
        val contact: String,
        val oldDraft: String,
        val app: String = "whatsapp",
        val clarifyLeft: Int = ConversationFlow.DEFAULT_CLARIFY_LEFT,
    ) : FlowState()
    data class ClarifyingPlan(
        val question: String,
        val originalUtterance: String = "",
        val clarifyLeft: Int = ConversationFlow.DEFAULT_CLARIFY_LEFT,
    ) : FlowState()
}

sealed class FlowAction {
    data object CancelAndReset : FlowAction()
    data class Ask(val nextState: FlowState, val question: String) : FlowAction()
    data class RunMessage(val contact: String, val draft: String, val app: String = "whatsapp") : FlowAction()
    data class Plan(val utterance: String) : FlowAction()
    data class NeedsInput(val question: String) : FlowAction()
}

object ConversationFlow {
    const val DEFAULT_CLARIFY_LEFT = 2

    private val CANCEL_PHRASES = listOf(
        "cancel karo", "cancel pannu", "cancel pannidu", "cancel it", "cancel this",
        "stop it", "stop now", "never send", "dont send", "don't send", "no send",
        "vendam", "venam", "niruthu", "niruthunga", "nahi", "nahin", "ruko", "band",
        "vaddu", "oddu", "aapu", "abort",
        "வேண்டாம்", "வேணாம்", "வேணா", "நிறுத்து", "நிறுத்துங்க", "பண்ணாத", "அனுப்பாத",
        "ரத்து", "கேன்சல்", "ஸ்டாப்",
    )

    private val CANCEL_ONLY_WORDS = setOf(
        "cancel", "stop", "abort", "no", "nope", "nah", "illa", "illai",
        "vendam", "venam", "vena", "niruthu", "niruthunga", "nahi", "nahin",
        "ruko", "band", "vaddu", "oddu", "aapu", "karo", "pannu", "pannidu",
        "it", "this", "that", "please", "now", "wait",
        "வேண்டாம்", "வேணாம்", "வேணா", "நிறுத்து", "நிறுத்துங்க", "இல்ல", "இல்லை",
        "பண்ணாத", "அனுப்பாத", "ரத்து", "கேன்சல்", "ஸ்டாப்",
    )

    private val BARE_EDIT_WORDS = setOf(
        "change", "edit", "maathu", "maathunga", "modify", "update", "replace",
        "no", "wait", "actually", "it", "that", "this", "draft", "message", "text",
        "please", "மாத்து", "மாத்துங்க", "எடிட்", "சேஞ்ச்", "மெசேஜ்",
    )

    private val SWITCH_CONTACT_CUES = listOf(
        "send to ", "instead", "message ", "msg ", "tell ", "text ",
    )

    private val COMMAND_ECHO_WORDS = setOf(
        "message", "msg", "whatsapp", "pannu", "pannunga", "anuppu", "anuppunga",
        "send", "text", "tell", "kelu", "sollu", "sollunga", "bhejo", "pampu",
        "pampinchu", "please", "பண்ணு", "பண்ணுங்க", "அனுப்பு", "அனுப்புங்க",
        "சொல்லு", "சொல்லுங்க", "கேளு", "கேளுங்க", "மெசேஜ்", "வாட்ஸ்அப்",
    )

    private val FILLER_ONLY_WORDS = setOf(
        "um", "umm", "uh", "uhh", "hmm", "hm", "er", "ah", "ok", "okay", "whatsapp",
        "instagram", "youtube", "telegram", "discord", "settings", "spotify", "chrome",
    )

    private val TRAILING_WRAPPER_REGEX = Regex(
        "(?:\\s*[-\\s]*(?:appadinnu|appadi|sollittu|solliduchu|sollunga|sollu|anuppunga|anuppu|kelunga|kelu|pannunga|pannu|pampinchu|pampu|bhejo|message|please|send|saying|அப்படின்னு|சொல்லிட்டு|சொல்லுங்க|சொல்லு|அனுப்புங்க|அனுப்பு|கேளுங்க|கேளு|பண்ணுங்க|பண்ணு))+\\s*[.!?]*$",
        RegexOption.IGNORE_CASE,
    )

    private val TRAILING_QUOTATIVE_SUFFIX_REGEX = Regex(
        "(?:-nu|nnu|-?ன்னு|-?னு)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    fun isCancelOrStop(raw: String): Boolean {
        val clean = normalize(raw)
        if (clean.isEmpty()) return false
        if (CANCEL_PHRASES.any { clean == it || clean.startsWith("$it ") || clean.endsWith(" $it") }) {
            return true
        }
        val tokens = tokenize(clean)
        if (tokens.isEmpty()) return false
        val hasHardStop = tokens.any {
            it in setOf(
                "cancel", "stop", "abort", "vendam", "venam", "vena", "niruthu", "niruthunga",
                "nahi", "nahin", "ruko", "vaddu", "oddu", "aapu", "no", "illa", "illai",
                "வேண்டாம்", "வேணாம்", "வேணா", "நிறுத்து", "நிறுத்துங்க", "இல்ல", "இல்லை",
                "பண்ணாத", "அனுப்பாத", "ரத்து", "கேன்சல்", "ஸ்டாப்",
            )
        }
        return hasHardStop && tokens.all { it in CANCEL_ONLY_WORDS }
    }

    fun isBareEdit(raw: String): Boolean {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return false
        val hasEditVerb = tokens.any {
            it in setOf(
                "change", "edit", "maathu", "maathunga", "modify", "update", "replace",
                "மாத்து", "மாத்துங்க", "எடிட்", "சேஞ்ச்",
            )
        }
        return hasEditVerb && tokens.all { it in BARE_EDIT_WORDS }
    }

    fun isStutterOrGarbage(raw: String): Boolean {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return true
        if (tokens.all { it in FILLER_ONLY_WORDS }) return true
        if (tokens.size >= 2 && tokens.toSet().size == 1 && tokens[0].length <= 12) {
            return true
        }
        return false
    }

    fun stripMessageWrappers(raw: String): String {
        var s = raw.trim().trim('"', '\'', '“', '”').trim()
        if (s.isEmpty()) return s
        val endsWithQuestion = s.endsWith("?")
        s = s.replace(Regex("[.!]+$"), "").trim()
        repeat(3) {
            val next = s.replace(TRAILING_WRAPPER_REGEX, "").trim()
            if (next != s) {
                s = next.replace(Regex("[.!]+$"), "").trim()
            }
        }
        s = s.replace(TRAILING_QUOTATIVE_SUFFIX_REGEX, "").trim()
        s = s.replace(Regex("[,;:]+$"), "").trim()
        if (s.isEmpty()) return ""
        return if (endsWithQuestion && !s.endsWith("?")) "$s?" else s
    }

    fun looksLikeCommandEcho(draft: String, utterance: String, contact: String?): Boolean {
        val cleanDraft = normalize(draft)
        if (cleanDraft.isEmpty()) return true
        val draftTokens = tokenize(cleanDraft)
        if (draftTokens.isEmpty()) return true
        val contactLower = contact?.lowercase()?.trim().orEmpty()
        val nonEchoTokens = draftTokens.filter { tok ->
            tok !in COMMAND_ECHO_WORDS &&
                (contactLower.isEmpty() || (!tok.equals(contactLower, ignoreCase = true) && !tok.startsWith(contactLower)))
        }
        if (nonEchoTokens.isEmpty()) return true
        val cleanUtt = normalize(utterance)
        if (cleanDraft == cleanUtt && draftTokens.any {
                it in setOf(
                    "message", "msg", "whatsapp", "pannu", "pannunga", "anuppu", "anuppunga",
                    "மெசேஜ்", "வாட்ஸ்அப்", "பண்ணு", "பண்ணுங்க", "அனுப்பு", "அனுப்புங்க",
                    "சொல்லு", "சொல்லுங்க", "கேளு", "கேளுங்க",
                )
            }
        ) {
            return true
        }
        return false
    }

    fun needsContactMatch(state: FlowState, utterance: String): Boolean {
        return when (state) {
            is FlowState.DraftingMessage -> state.contact == null
            is FlowState.EditingDraft -> {
                val lower = normalize(utterance)
                SWITCH_CONTACT_CUES.any { lower.contains(it) }
            }
            FlowState.Idle, is FlowState.ClarifyingPlan -> true
        }
    }

    fun formatAskSpeech(question: String, candidates: List<String>): String {
        val clean = question.trim()
        val shortNames = candidates
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.split(Regex("\\s+")).size <= 2 }
            .take(3)
        if (shortNames.size in 2..3 && candidates.size == shortNames.size) {
            return "$clean (${shortNames.joinToString(" / ")})"
        }
        return clean
    }

    fun reduce(
        state: FlowState,
        utterance: String,
        matchedContacts: List<String> = emptyList(),
    ): FlowAction {
        val clean = utterance.trim()
        if (isCancelOrStop(clean)) return FlowAction.CancelAndReset
        return when (state) {
            FlowState.Idle -> FlowAction.Plan(clean)
            is FlowState.ClarifyingPlan -> FlowAction.Plan(clean)
            is FlowState.EditingDraft -> reduceEditingDraft(state, clean, matchedContacts)
            is FlowState.DraftingMessage -> reduceDraftingMessage(state, clean, matchedContacts)
        }
    }

    fun stripLeadingRecipient(draft: String, contact: String?): String {
        val clean = draft.trim()
        val name = contact?.trim().orEmpty()
        if (clean.isEmpty() || name.length < 2) return clean
        val pattern = Regex(
            "^${Regex.escape(name)}(?:[-\\s]?(?:kku|ku|kitta|kita|ke|ko|க்கு|கு|உக்கு|கிட்ட|ஓட))?[:\\-,\\s]+(.+)$",
            RegexOption.IGNORE_CASE,
        )
        val stripped = pattern.matchEntire(clean)?.groupValues?.getOrNull(1)?.trim()
        return if (!stripped.isNullOrEmpty()) stripped else clean
    }

    fun gatePlannedMessage(
        task: PlannedTask,
        originalUtterance: String,
        matchedContacts: List<String>,
        clarifyLeft: Int = DEFAULT_CLARIFY_LEFT,
    ): FlowAction {
        val contact = task.contact?.trim()?.takeIf { it.isNotEmpty() }
            ?: matchedContacts.singleOrNull()
        val rawDraft = task.draft?.trim().orEmpty()
        val cleanedDraft = stripLeadingRecipient(stripMessageWrappers(rawDraft), contact)
        val validDraft = cleanedDraft.takeIf { !looksLikeCommandEcho(it, originalUtterance, contact) }
        val app = task.app?.trim()?.takeIf { it.isNotEmpty() } ?: "whatsapp"
        return when {
            contact == null -> {
                if (clarifyLeft <= 0) FlowAction.NeedsInput("Yaarukku anuppanum?")
                else FlowAction.Ask(
                    FlowState.DraftingMessage(contact = null, draft = validDraft, app = app, clarifyLeft = clarifyLeft - 1),
                    "Yaarukku anuppanum?",
                )
            }
            validDraft == null -> {
                if (clarifyLeft <= 0) FlowAction.NeedsInput("Enna message anuppanum?")
                else FlowAction.Ask(
                    FlowState.DraftingMessage(contact = contact, draft = null, app = app, clarifyLeft = clarifyLeft - 1),
                    "Enna message anuppanum?",
                )
            }
            else -> FlowAction.RunMessage(contact = contact, draft = validDraft, app = app)
        }
    }

    private fun reduceEditingDraft(
        state: FlowState.EditingDraft,
        utterance: String,
        matchedContacts: List<String>,
    ): FlowAction {
        if (isBareEdit(utterance)) {
            val q = "Enna maathanum?"
            return if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
            else FlowAction.Ask(state.copy(clarifyLeft = state.clarifyLeft - 1), q)
        }
        if (isStutterOrGarbage(utterance)) {
            val q = "Puriyala, message-ah thirumba sollunga."
            return if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
            else FlowAction.Ask(state.copy(clarifyLeft = state.clarifyLeft - 1), q)
        }
        val lower = normalize(utterance)
        val wantsContactSwitch = matchedContacts.size == 1 &&
            SWITCH_CONTACT_CUES.any { lower.contains(it) } &&
            !matchedContacts[0].equals(state.contact, ignoreCase = true)
        if (wantsContactSwitch) {
            return FlowAction.RunMessage(contact = matchedContacts[0], draft = state.oldDraft, app = state.app)
        }
        val cleaned = stripMessageWrappers(utterance)
        if (cleaned.isEmpty() || isStutterOrGarbage(cleaned)) {
            val q = "Puriyala, message-ah thirumba sollunga."
            return if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
            else FlowAction.Ask(state.copy(clarifyLeft = state.clarifyLeft - 1), q)
        }
        return FlowAction.RunMessage(contact = state.contact, draft = cleaned, app = state.app)
    }

    private fun reduceDraftingMessage(
        state: FlowState.DraftingMessage,
        utterance: String,
        matchedContacts: List<String>,
    ): FlowAction {
        if (state.contact == null) {
            val resolved = matchedContacts.singleOrNull()
            if (resolved == null) {
                val q = if (matchedContacts.size > 1) {
                    formatAskSpeech("Endha contact?", matchedContacts)
                } else {
                    "Yaarukku anuppanum?"
                }
                return if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
                else FlowAction.Ask(state.copy(clarifyLeft = state.clarifyLeft - 1), q)
            }
            return if (state.draft.isNullOrBlank()) {
                val q = "Enna message anuppanum?"
                if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
                else FlowAction.Ask(state.copy(contact = resolved, clarifyLeft = state.clarifyLeft - 1), q)
            } else {
                FlowAction.RunMessage(contact = resolved, draft = state.draft, app = state.app)
            }
        }
        if (state.draft == null) {
            if (isStutterOrGarbage(utterance)) {
                val q = "Puriyala, enna message anuppanum?"
                return if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
                else FlowAction.Ask(state.copy(clarifyLeft = state.clarifyLeft - 1), q)
            }
            val cleaned = stripMessageWrappers(utterance)
            if (cleaned.isEmpty() || looksLikeCommandEcho(cleaned, utterance, state.contact)) {
                val q = "Enna message anuppanum?"
                return if (state.clarifyLeft <= 0) FlowAction.NeedsInput(q)
                else FlowAction.Ask(state.copy(clarifyLeft = state.clarifyLeft - 1), q)
            }
            return FlowAction.RunMessage(contact = state.contact, draft = cleaned, app = state.app)
        }
        return FlowAction.RunMessage(contact = state.contact, draft = state.draft, app = state.app)
    }

    private fun normalize(raw: String): String =
        raw.lowercase().replace(Regex("[.,!?]+$"), "").replace(Regex("\\s+"), " ").trim()

    private fun tokenize(raw: String): List<String> =
        raw.lowercase()
            .replace("'", "")
            .replace("\u2019", "")
            .split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
            .filter { it.isNotEmpty() }
}
