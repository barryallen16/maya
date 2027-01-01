package app.maya.agent.core

data class TargetInfo(
    val packageName: String,
    val label: String,
    val role: String = "",
    val activeContact: String? = null,
    val viewId: String? = null,
)

object SafetyGate {
    private val CALL_SCREEN_PACKAGES = setOf(
        "com.android.incallui",
        "com.xiaomi.incallui",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
        "com.oplus.incallui",
        "com.oneplus.dialer",
    )

    private const val WHATSAPP_PACKAGE = "com.whatsapp"
    private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
    private val WHATSAPP_PACKAGES = setOf(WHATSAPP_PACKAGE, WHATSAPP_BUSINESS_PACKAGE)
    private const val WHATSAPP_SEND_ID = "com.whatsapp:id/send"
    private const val WHATSAPP_ENTRY_SUFFIX = ":id/entry"
    private const val WHATSAPP_COMPOSE_SUFFIX = ":id/compose"
    private val WHATSAPP_CHAT_ROW_TOKENS = listOf(
        "contact_row_container",
        "conversations_row",
        "contactpicker_row",
        "row_contact",
    )
    private val PREAPPROVED_WHATSAPP_CALL_PROMPT = Regex(
        "^\\[whatsapp\\]\\s+Allow tap on\\s+\"([^\"]+)\"\\s+for\\s+([^?]+)\\?$",
        RegexOption.IGNORE_CASE,
    )
    private val CALL_WORD_REGEX = Regex(
        "(^|[^\\p{L}\\p{M}])call([^\\p{L}\\p{M}]|$)",
        RegexOption.IGNORE_CASE,
    )

    private val MESSAGING_PACKAGES = setOf(
        WHATSAPP_PACKAGE,
        WHATSAPP_BUSINESS_PACKAGE,
        "com.instagram.android",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "org.telegram.messenger",
    )

    private val ALWAYS_CONFIRM_WORDS = listOf(
        "pay", "payment", "payments", "paying", "paid", "buy", "order", "purchase", "checkout",
        "place order", "subscribe", "transfer", "withdraw", "book", "confirm", "delete", "remove",
        "erase", "uninstall", "factory", "donate", "post", "publish",
        "sign out", "log out", "logout", "approve",
        "install", "call", "accept", "allow", "grant",
        "block", "report", "share", "forward", "unsubscribe",
        "recharge", "add money", "money", "rupees", "rs", "inr", "upi", "₹",
        "gpay", "phonepe", "paytm", "bhim", "netbanking",
        "भुगतान", "खरीदें", "हटाएं", "मिटाएं", "पुष्टि", "बुक", "ऑर्डर",
        "अनइंस्टॉल", "लॉग आउट", "साइन आउट",
        "செலுத்து", "பணம் செலுத்து", "வாங்கு", "நீக்கு", "அழி",
        "உறுதிப்படுத்து", "முன்பதிவு",
        "చెల్లించు", "చెల్లింపు", "కొనండి", "తొలగించు", "నిర్ధారించు", "బుక్",
    )

    private val MESSAGE_SEND_WORDS = listOf(
        "send", "reply",
        "भेजें", "जवाब",
        "அனுப்பு", "பதில்",
        "పంపు", "పంపండి", "ప్రత్యుత్తరం",
    )

    private val SAFE_LABELS = setOf(
        "search", "search youtube", "navigate up", "back", "more options", "close",
    )

    private val ALWAYS_REGEX = ALWAYS_CONFIRM_WORDS.filterNot { it == "post" }.map {
        Regex("(^|[^\\p{L}\\p{M}])${Regex.escape(it)}([^\\p{L}\\p{M}]|$)", RegexOption.IGNORE_CASE)
    }

    private val POST_WORD_REGEX = Regex("(^|[^\\p{L}\\p{M}])post([^\\p{L}\\p{M}]|$)", RegexOption.IGNORE_CASE)
    private val POSTAL_PHRASE_REGEX = Regex(
        "\\b(?:post\\s+office|post\\s+box|p\\.?o\\.?\\s*box)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val POST_COMMA_ADDRESS_REGEX = Regex(
        "(?:^|[,\\u00b7])\\s*post\\s*,\\s*[^,]+(?:,\\s*[^,]+){1,}|\\bpost\\s*,\\s*[^,]+,\\s*[^,\\d]*\\b\\d{6}\\b",
        RegexOption.IGNORE_CASE,
    )
    private val POST_PIN_REGEX = Regex(
        "\\bpost\\b[^#]{0,40}(?:[,\\u00b7]|\\b(?:pin|pincode|india|tamil\\s+nadu|karnataka|kerala|andhra|telangana|maharashtra|delhi)\\b)[^#]{0,24}(?<!#)\\b\\d{6}\\b",
        RegexOption.IGNORE_CASE,
    )

    private fun isPostalAddressPost(label: String): Boolean {
        return POSTAL_PHRASE_REGEX.containsMatchIn(label) ||
            POST_COMMA_ADDRESS_REGEX.containsMatchIn(label) ||
            POST_PIN_REGEX.containsMatchIn(label)
    }

    private fun matchesAlwaysConfirm(label: String, viewIdText: String): Boolean {
        if (matchesWord(ALWAYS_REGEX, label, viewIdText)) return true
        if (POST_WORD_REGEX.containsMatchIn(viewIdText)) return true
        return POST_WORD_REGEX.containsMatchIn(label) && !isPostalAddressPost(label)
    }

    private val MESSAGE_REGEX = MESSAGE_SEND_WORDS.map {
        Regex("(^|[^\\p{L}\\p{M}])${Regex.escape(it)}([^\\p{L}\\p{M}]|$)", RegexOption.IGNORE_CASE)
    }

    private val PREAPPROVE_BLOCKED_REGEX = (ALWAYS_CONFIRM_WORDS.filterNot { it == "call" } + MESSAGE_SEND_WORDS).map {
        Regex("(^|[^\\p{L}\\p{M}])${Regex.escape(it)}([^\\p{L}\\p{M}]|$)", RegexOption.IGNORE_CASE)
    }

    private fun viewIdShortName(viewId: String?): String {
        if (viewId.isNullOrBlank()) return ""
        return viewId.substringAfterLast('/').replace('_', ' ').replace('-', ' ').trim()
    }

    private fun matchesWord(patterns: List<Regex>, label: String, viewIdText: String): Boolean {
        return patterns.any { it.containsMatchIn(label) || it.containsMatchIn(viewIdText) }
    }

    private fun isSafeLabel(label: String): Boolean = label.trim().lowercase() in SAFE_LABELS

    fun extractWhatsAppHeaderTitle(rawHeader: String?): String? {
        val title = rawHeader
            ?.lineSequence()
            ?.firstOrNull()
            ?.substringBefore(" \u00b7 ")
            ?.replace(Regex("\\s*\\(You\\)\\s*$", RegexOption.IGNORE_CASE), "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return title.takeIf { ContactResolver.normalize(it).isNotEmpty() }
    }

    fun matchesExpectedRecipient(activeHeader: String?, expectedContact: String?): Boolean {
        val headerTitle = extractWhatsAppHeaderTitle(activeHeader) ?: return false
        val expectedTitle = extractWhatsAppHeaderTitle(expectedContact) ?: return false
        val normHeader = ContactResolver.normalize(headerTitle)
        val normExpected = ContactResolver.normalize(expectedTitle)
        if (normHeader.isEmpty() || normExpected.isEmpty()) return false
        if (normHeader == normExpected) return true
        val compactHeader = normHeader.replace(" ", "")
        val compactExpected = normExpected.replace(" ", "")
        if (compactHeader.length >= 3 && compactHeader == compactExpected) return true
        if (normHeader.filter(Char::isDigit) != normExpected.filter(Char::isDigit)) return false
        if (normHeader.split(' ').size != normExpected.split(' ').size) return false
        val phonHeader = ContactMatcher.phonetic(normHeader)
        val phonExpected = ContactMatcher.phonetic(normExpected)
        return phonHeader.length >= 3 &&
            phonHeader == phonExpected &&
            editDistance(normHeader, normExpected) <= 2
    }

    private val SAFE_UNLABELED_VIEW_IDS = setOf(
        "com.oneplus.camera:id/primary_button_touch_receiver",
        "com.oneplus.camera:id/switch_camera_button",
    )

    fun isWhatsAppChatRow(viewId: String?): Boolean {
        val vid = viewId?.lowercase().orEmpty()
        return vid.isNotEmpty() && WHATSAPP_CHAT_ROW_TOKENS.any { vid.contains(it) }
    }

    fun isWhatsAppComposerTarget(target: TargetInfo?): Boolean {
        if (target == null || target.packageName !in WHATSAPP_PACKAGES) return false
        val vid = target.viewId?.lowercase().orEmpty()
        return vid.endsWith(WHATSAPP_ENTRY_SUFFIX) || vid.endsWith(WHATSAPP_COMPOSE_SUFFIX)
    }

    fun isWhatsAppPollSend(target: TargetInfo?): Boolean {
        if (target == null || target.packageName !in WHATSAPP_PACKAGES) return false
        val vid = target.viewId?.lowercase().orEmpty()
        if (isWhatsAppChatRow(vid)) return false
        val viewIdText = viewIdShortName(vid)
        if (vid.endsWith(":id/poll_send") || vid.endsWith(":id/send_poll")) return true
        if (viewIdText.contains("poll") && viewIdText.contains("send")) return true
        val label = target.label.trim()
        if (label.isEmpty()) return false
        return label.contains("poll", ignoreCase = true) && matchesWord(MESSAGE_REGEX, label, "")
    }

    fun isWhatsAppSendTarget(target: TargetInfo?): Boolean {
        if (target == null || target.packageName !in WHATSAPP_PACKAGES) return false
        val vid = target.viewId
        if (isWhatsAppChatRow(vid)) return false
        if (vid == WHATSAPP_SEND_ID || vid?.endsWith(":id/send") == true) return true
        val viewIdText = viewIdShortName(vid)
        if (viewIdText.isNotEmpty() && matchesWord(MESSAGE_REGEX, "", viewIdText)) return true
        val label = target.label.trim()
        if (label.isEmpty() || !matchesWord(MESSAGE_REGEX, label, "")) return false
        val isButtonRole = target.role.contains("Button", ignoreCase = true) ||
            target.role.contains("ImageView", ignoreCase = true)
        val exactSendWord = MESSAGE_SEND_WORDS.any { label.equals(it, ignoreCase = true) }
        return isButtonRole || exactSendWord || !target.activeContact.isNullOrBlank()
    }

    fun verifyWhatsAppRecipient(target: TargetInfo?, expectedContact: String?): String? {
        if (target == null || target.packageName !in WHATSAPP_PACKAGES) return null
        val requiresChat = isWhatsAppSendTarget(target) || isWhatsAppComposerTarget(target)
        if (!requiresChat) return null
        val header = extractWhatsAppHeaderTitle(target.activeContact) ?: return "MISSING_CHAT_HEADER"
        if (expectedContact != null && !matchesExpectedRecipient(header, expectedContact)) {
            return "WRONG_OPEN_CHAT"
        }
        return null
    }

    fun allowsPreApprovedWhatsAppCall(prompt: String, expectedContact: String?): Boolean {
        val firstLine = prompt.lineSequence().firstOrNull()?.trim().orEmpty()
        val match = PREAPPROVED_WHATSAPP_CALL_PROMPT.matchEntire(firstLine) ?: return false
        val label = match.groupValues[1].trim()
        val contact = match.groupValues[2].trim()
        if (!CALL_WORD_REGEX.containsMatchIn(label)) return false
        if (PREAPPROVE_BLOCKED_REGEX.any { it.containsMatchIn(label) }) return false
        if (extractWhatsAppHeaderTitle(contact) == null) return false
        if (expectedContact != null && !matchesExpectedRecipient(contact, expectedContact)) return false
        return true
    }

    private fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    fun isMessageSend(target: TargetInfo?): Boolean {
        if (target == null) return false
        if (target.packageName != WHATSAPP_PACKAGE) return false
        if (isWhatsAppPollSend(target)) return false
        if (extractWhatsAppHeaderTitle(target.activeContact) == null) return false
        if (target.viewId == WHATSAPP_SEND_ID) return true
        return target.viewId == null && target.label.trim().equals("send", ignoreCase = true)
    }

    private val CHECKOUT_PACKAGES = setOf(
        "in.swiggy.android",
        "com.grofers.customerapp",
        "com.application.zomato",
    )

    private val CHECKOUT_PAY_WORDS = listOf(
        "place order",
        "slide to pay",
        "proceed to pay",
        "pay",
    )

    private val CHECKOUT_PAY_REGEX = CHECKOUT_PAY_WORDS.map {
        Regex("(^|[^\\p{L}\\p{M}])${Regex.escape(it)}([^\\p{L}\\p{M}]|$)", RegexOption.IGNORE_CASE)
    }

    fun isCartPreviewConfirm(target: TargetInfo?): Boolean {
        if (target == null || target.packageName !in CHECKOUT_PACKAGES) return false
        val label = target.label.trim()
        val viewIdText = viewIdShortName(target.viewId)
        return matchesWord(CHECKOUT_PAY_REGEX, label, viewIdText)
    }

    fun isMessagingSend(action: Action, target: TargetInfo?): Boolean {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts || target == null) return false
        if (target.packageName in CALL_SCREEN_PACKAGES) return false
        if (isCartPreviewConfirm(target)) return false
        if (isWhatsAppPollSend(target)) return false
        val label = target.label.trim()
        val viewIdText = viewIdShortName(target.viewId)
        if (matchesAlwaysConfirm(label, viewIdText)) return false
        if (isMessageSend(target)) return true
        return target.packageName in MESSAGING_PACKAGES && matchesWord(MESSAGE_REGEX, label, viewIdText)
    }

    fun allowsAutoSendConfirm(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
        expectedContact: String? = null,
    ): Boolean {
        if (target == null || isWhatsAppPollSend(target) || !isMessagingSend(action, target) || !isMessageSend(target)) return false
        val contact = target.activeContact?.trim() ?: return false
        if (expectedContact != null && !matchesExpectedRecipient(contact, expectedContact)) return false
        return trustedContacts.any { it.trim().equals(contact, ignoreCase = true) }
    }

    fun needsPrismScore(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
    ): Boolean {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts || target == null) return false
        if (target.packageName in CALL_SCREEN_PACKAGES) return false
        if (isCartPreviewConfirm(target)) return false
        if (isWhatsAppPollSend(target)) return false
        val label = target.label.trim()
        if (label.isEmpty()) return false
        val viewIdText = viewIdShortName(target.viewId)
        if (matchesAlwaysConfirm(label, viewIdText)) return false
        if (matchesWord(MESSAGE_REGEX, label, viewIdText)) return false
        if (isSafeLabel(label)) return false
        return true
    }

    fun reasonToConfirm(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
        prismRiskScore: Double? = null,
        prismThreshold: Double = 0.65,
        expectedContact: String? = null,
    ): String? {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts) return null
        if (target == null) return formatPrompt(null)
        if (target.packageName in CALL_SCREEN_PACKAGES) return formatPrompt(target)
        if (isCartPreviewConfirm(target)) return formatPrompt(target)
        val recipientError = verifyWhatsAppRecipient(target, expectedContact)
        if (recipientError == "WRONG_OPEN_CHAT") {
            return "Refused: open WhatsApp chat does not match ${expectedContact.orEmpty().trim()}"
        }
        if (isWhatsAppPollSend(target)) return formatPrompt(target)
        if (recipientError == "MISSING_CHAT_HEADER") {
            return "Refused: WhatsApp chat header is missing"
        }
        val label = target.label.trim()
        if (label.isEmpty()) {
            if (target.viewId in SAFE_UNLABELED_VIEW_IDS) return null
            return formatPrompt(target)
        }
        val viewIdText = viewIdShortName(target.viewId)

        if (matchesAlwaysConfirm(label, viewIdText)) {
            return formatPrompt(target)
        }

        if (matchesWord(MESSAGE_REGEX, label, viewIdText)) {
            return formatPrompt(target)
        }

        if (isSafeLabel(label)) return null

        if (prismRiskScore == null || !(prismRiskScore < prismThreshold)) {
            return formatPrompt(target)
        }
        return null
    }

    private fun truncatePromptLabel(raw: String, maxLen: Int = 48): String {
        val clean = raw.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        val clipped = if (clean.length <= maxLen) {
            clean
        } else {
            val window = clean.substring(0, maxLen)
            val boundary = window.lastIndexOf(' ')
            if (boundary > 0) window.substring(0, boundary) else window
        }
        return clipped.trimEnd { it.isWhitespace() || it == ',' || it == '\u00b7' || it == ':' || it == ';' || it == '-' }
    }

    private fun formatPrompt(target: TargetInfo?): String {
        if (target == null) return "Allow an unlabeled screen tap?"
        val label = truncatePromptLabel(target.label)
        val contact = target.activeContact?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            label.isNotEmpty() && contact != null -> "Allow tap on \"$label\" for $contact?"
            label.isNotEmpty() -> "Allow tap on \"$label\"?"
            contact != null -> "Allow unlabeled action in chat with $contact?"
            else -> "Allow unlabeled ${target.role.ifEmpty { "item" }} tap?"
        }
    }
}

enum class VoiceReply {
    ALLOW,
    DENY,
    UNKNOWN,
}

sealed class ConfirmOutcome {
    data object Approve : ConfirmOutcome()
    data object Deny : ConfirmOutcome()
    data class Revise(val utterance: String) : ConfirmOutcome()
}

object VoiceConfirm {
    private val DENY_WORDS = setOf(
        "no", "nope", "not", "never", "cancel", "stop", "abort", "deny", "decline", "dont",
        "wait", "wrong", "nahi", "nahin", "mat", "ruko", "galat", "band",
        "kaadu", "kadu", "vaddu", "oddu", "aapu",
        "illa", "illai", "venda", "vendam", "vena", "venam",
        "niruthu", "niruthunga", "thappu",
        "இல்ல", "இல்லை", "வேண்டாம்", "வேணாம்", "நிறுத்து", "நிறுத்துங்க", "ரத்து", "கேன்சல்", "தப்பு",
    )

    private val ALLOW_WORDS = setOf(
        "allow", "yes", "yeah", "yep", "ok", "okay", "confirm", "send", "proceed",
        "sure", "approve", "haan", "bhejo", "bhej", "theek", "thik",
        "avunu", "pampinchu", "pampu", "sare",
        "aama", "aamaa", "ama", "amaa", "sari", "seri",
        "anuppu", "anuppunga", "pannu", "pannunga", "panlam",
        "ஆமா", "ஆமாம்", "சரி", "அனுப்பு", "அனுப்புங்க", "பண்ணு", "பண்ணுங்க", "பண்ணலாம்", "சென்ட்",
    )

    private val FILLER_WORDS = setOf("um", "umm", "uh", "uhh", "hmm", "hm", "er", "ah")

    private val REVISE_WORDS = setOf(
        "change", "edit", "say", "tell", "instead", "replace", "rewrite", "write", "type",
        "add", "make", "switch", "actually",
        "maathu", "maathunga", "sollu", "sollunga", "badlu", "badlo", "likho", "bolo", "marche", "cheppu",
        "மாத்து", "மாத்துங்க", "சொல்லு", "சொல்லுங்க",
    )

    fun parse(raw: String): VoiceReply {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return VoiceReply.UNKNOWN
        if (tokens.any { it in DENY_WORDS }) return VoiceReply.DENY
        if (raw.trim().endsWith("?") && tokens.size == 1) return VoiceReply.UNKNOWN
        if (tokens.any { it in ALLOW_WORDS }) return VoiceReply.ALLOW
        return VoiceReply.UNKNOWN
    }

    private val STRONG_NEGATIONS = setOf("dont", "never", "stop", "cancel", "abort")
    private val REPLACE_CUES = setOf("instead", "replace", "rewrite")

    fun parseConfirm(raw: String, allowRevise: Boolean = false): ConfirmOutcome {
        val clean = raw.trim()
        val tokens = tokenize(clean)
        if (tokens.isEmpty() || tokens.all { it in FILLER_WORDS }) return ConfirmOutcome.Deny
        val hasReviseCue = tokens.any { it in REVISE_WORDS }
        val nonControlCount = tokens.count { it !in DENY_WORDS && it !in ALLOW_WORDS && it !in FILLER_WORDS }
        val hasStrongNegation = tokens.any { it in STRONG_NEGATIONS }
        val hasReplaceCue = tokens.any { it in REPLACE_CUES }
        if (allowRevise && hasReviseCue && nonControlCount >= 1 && (!hasStrongNegation || hasReplaceCue)) {
            return ConfirmOutcome.Revise(clean)
        }
        return when (parse(clean)) {
            VoiceReply.ALLOW -> ConfirmOutcome.Approve
            VoiceReply.DENY, VoiceReply.UNKNOWN -> ConfirmOutcome.Deny
        }
    }

    fun parseExplicitReply(raw: String): ConfirmOutcome {
        val clean = raw.trim()
        val tokens = tokenize(clean)
        if (tokens.isEmpty() || tokens.all { it in FILLER_WORDS }) return ConfirmOutcome.Deny
        val pureDeny = tokens.all { it in DENY_WORDS || it in FILLER_WORDS || it == "it" || it == "that" || it == "this" }
        if (pureDeny) return ConfirmOutcome.Deny
        return ConfirmOutcome.Revise(clean)
    }

    fun formatSpeech(prompt: String): String {
        val rawLines = prompt.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("(risk") }
            .toList()
        val actionLines = rawLines.filterNot { it.startsWith("Task:", ignoreCase = true) }
        val chosen = actionLines.ifEmpty { rawLines }.take(2)
        val cleaned = chosen.joinToString(". ")
            .replace(Regex("^\\[[^\\]]+\\]\\s*"), "")
            .replace(Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE), "")
            .replace("\"", "")
            .replace(Regex("\\b(RecyclerView|LinearLayout|FrameLayout|ViewGroup|TextView|ImageView|ImageButton)\\b"), "item")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.', ',', ':', ';')
        val clipped = if (cleaned.length <= 110) {
            cleaned
        } else {
            val window = cleaned.substring(0, 110)
            val space = window.lastIndexOf(' ')
            (if (space >= 40) window.substring(0, space) else window).trim().trimEnd('.', ',', ':', ';')
        }
        if (clipped.isEmpty()) return "Confirm this action."
        return if (clipped.endsWith("?")) clipped else "$clipped."
    }

    private fun tokenize(raw: String): List<String> {
        return raw.lowercase()
            .replace("'", "")
            .replace("\u2019", "")
            .split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
            .filter { it.isNotEmpty() }
    }
}
