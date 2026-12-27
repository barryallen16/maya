package app.maya.agent.core

/** Where a multi-turn exchange stands between two things the user says. */
sealed class FlowState {
    data object Idle : FlowState()
    /** A message is being put together; Maya asked for the missing person or text. */
    data class DraftingMessage(
        val contact: String? = null,
        val draft: String? = null,
        val app: String = "whatsapp",
        val clarifyLeft: Int = ConversationFlow.DEFAULT_CLARIFY_LEFT,
    ) : FlowState()
    /** The user asked to change a message before it was sent. */
    data class EditingDraft(
        val contact: String,
        val oldDraft: String,
        val app: String = "whatsapp",
        val clarifyLeft: Int = ConversationFlow.DEFAULT_CLARIFY_LEFT,
    ) : FlowState()
    /** Maya asked a question about any other request; the answer is planned together with it. */
    data class ClarifyingPlan(
        val question: String,
        val originalUtterance: String = "",
    ) : FlowState()
}

/** What to do with the latest utterance, decided without a model call. */
sealed class FlowAction {
    data object CancelAndReset : FlowAction()
    data class Ask(val nextState: FlowState, val question: String) : FlowAction()
    data class RunMessage(val contact: String, val draft: String, val app: String = "whatsapp") : FlowAction()
    data class Plan(val utterance: String) : FlowAction()
    data class NeedsInput(val question: String) : FlowAction()
}

/**
 * Turn-taking rules that need no model: cancelling in any language, filling in a message over
 * several turns, editing a draft, and recognising stutters and fillers. The planner handles
 * everything else; this keeps the user's own words as the message instead of asking a model to
 * copy them again.
 */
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

    /**
     * "Cancel", "stop" and "don't" in the native scripts of the other languages Maya answers in
     * (Hindi, Marathi, Telugu, Kannada, Malayalam, Bengali, Gujarati, Punjabi and Odia).
     */
    private val NATIVE_HARD_STOPS = setOf(
        "रद्द", "रुको", "रुकिए", "नहीं", "नही", "मत", "कैंसल", "स्टॉप", "नको", "थांब", "थांबा",
        "వద్దు", "రద్దు", "ఆపు", "ఆపండి", "క్యాన్సిల్", "స్టాప్",
        "ಬೇಡ", "ರದ್ದು", "ನಿಲ್ಲಿಸು", "ನಿಲ್ಲಿಸಿ", "ಕ್ಯಾನ್ಸಲ್", "ಸ್ಟಾಪ್",
        "വേണ്ട", "റദ്ദാക്കൂ", "റദ്ദാക്കുക", "നിർത്തൂ", "നിർത്ത്", "ക്യാൻസൽ", "സ്റ്റോപ്പ്",
        "বাতিল", "থামো", "থামাও", "না", "ক্যানসেল", "স্টপ",
        "રદ", "રદ્દ", "નહીં", "રોકો", "કેન્સલ", "સ્ટોપ",
        "ਰੱਦ", "ਨਹੀਂ", "ਰੁਕੋ", "ਕੈਂਸਲ", "ਸਟਾਪ",
        "ବାତିଲ", "ନାହିଁ", "ରୁହ", "ରୁହନ୍ତୁ", "କ୍ୟାନସଲ", "ଷ୍ଟପ",
    )

    /** Verbs that only complete a native-script cancel, as in "रद्द करो" or "বাতিল করো". */
    private val NATIVE_CANCEL_HELPERS = setOf(
        "करो", "कर", "करें", "कीजिए", "दो", "भेजो", "करा", "చేయి", "చెయ్యి", "చేయండి", "ಮಾಡು", "ಮಾಡಿ",
        "ചെയ്യൂ", "ചെയ്യുക", "করো", "কর", "করুন", "કરો", "કર", "ਕਰੋ", "ਕਰ", "କର", "କରନ୍ତୁ",
    )

    private val CANCEL_ONLY_WORDS = setOf(
        "cancel", "stop", "abort", "no", "nope", "nah", "illa", "illai",
        "vendam", "venam", "vena", "niruthu", "niruthunga", "nahi", "nahin",
        "ruko", "band", "vaddu", "oddu", "aapu", "karo", "pannu", "pannidu",
        "it", "this", "that", "please", "now", "wait",
        "வேண்டாம்", "வேணாம்", "வேணா", "நிறுத்து", "நிறுத்துங்க", "இல்ல", "இல்லை",
        "பண்ணாத", "அனுப்பாத", "ரத்து", "கேன்சல்", "ஸ்டாப்",
    ) + NATIVE_HARD_STOPS + NATIVE_CANCEL_HELPERS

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
        // Case endings left after the name ("Naga-kku"): an answer made only of these is no message.
        "kku", "ku", "ukku", "kitta", "ko", "ke", "க்கு", "கு", "உக்கு", "கிட்ட",
    )

    private val FILLER_ONLY_WORDS = setOf(
        "um", "umm", "uh", "uhh", "hmm", "hm", "er", "ah", "ok", "okay", "whatsapp",
        "instagram", "youtube", "telegram", "discord", "settings", "spotify", "chrome",
    )

    // Only command words that cannot end a real message. "message", "send" and a lone "pannu" stay:
    // "I got your message" and "konjam wait pannu" are messages, not wrappers.
    private val TRAILING_WRAPPER_REGEX = Regex(
        "(?:\\s*[-\\s]*(?:appadinnu|apdinnu|sollittu|solliduchu|sollunga|sollu|anuppunga|anuppu|kelunga|kelu|pampinchu|pampu|bhejo" +
            "|(?:message|msg|மெசேஜ்)\\s+(?:pannunga|pannu|panni\\s+vidu|anuppu|karo|kar\\s+do|பண்ணுங்க|பண்ணு|அனுப்பு)" +
            "|அப்படின்னு|சொல்லிட்டு|சொல்லுங்க|சொல்லு|அனுப்புங்க|அனுப்பு|கேளுங்க|கேளு))+\\s*[.!?]*$",
        RegexOption.IGNORE_CASE,
    )

    // A quotative glued to the last word ("vandtaamannu", "சாப்பிட்டியா-ன்னு"). The stem must be
    // long enough that words like "ponnu" or "kannu" are not cut.
    private val GLUED_QUOTATIVE_REGEX = Regex(
        "(?<=[\\p{L}\\p{M}]{4})(?:-nu|nnu|-?ன்னு|-?னு)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    // "illa, on time-aa varen": the correction word opens the new text but is not part of it.
    private val LEADING_CORRECTION_REGEX = Regex(
        "^(?:(?:illa|illai|no|nope|nahi|actually|இல்ல|இல்லை)[\\s,.!]+)+(?=\\S+\\s+\\S)",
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
            ) || it in NATIVE_HARD_STOPS
        }
        return hasHardStop && tokens.all { it in CANCEL_ONLY_WORDS }
    }

    /**
     * Only cancel words ("cancel", "vendam", "stop it"): nothing in it could be a command of its
     * own, unlike "paatu niruthu" (pause the song) or "wifi band" (turn Wi-Fi off).
     */
    fun isBareCancel(raw: String): Boolean {
        if (!isCancelOrStop(raw)) return false
        val tokens = tokenize(normalize(raw))
        return tokens.isNotEmpty() && tokens.all { it in CANCEL_ONLY_WORDS }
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

    private val FRESH_COMMAND_VERBS = setOf(
        "open", "launch", "start", "search", "find", "navigate", "route", "play",
        "pause", "stop", "next", "previous", "volume", "mute", "unmute", "torch",
        "alarm", "timer", "remind", "reminder", "notification", "notifications",
        "read", "check", "call", "dial", "koopdu",
        "ஓபன்", "திற", "தேடு", "பாடு", "அலாரம்", "டைமர்",
    )

    fun looksLikeFreshCommand(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        if (QuickIntents.match(clean) != null) return true
        if (Planner.plainOpenTarget(clean) != null) return true
        if (Planner.isPaymentRequest(clean)) return true
        val tokens = tokenize(clean)
        return tokens.size >= 2 && tokens.any { it in FRESH_COMMAND_VERBS }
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
        s = Planner.stripQuoteMarker(s)
        s = s.replace(GLUED_QUOTATIVE_REGEX, "").trim()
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

    /** Drops a leading "illa," or "no," from a corrected message ("illa, on time-aa varen"). */
    fun stripLeadingCorrection(text: String): String = text.replace(LEADING_CORRECTION_REGEX, "").trim()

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
        val cleaned = stripLeadingCorrection(stripMessageWrappers(utterance))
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
