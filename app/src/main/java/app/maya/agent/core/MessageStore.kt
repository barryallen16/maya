package app.maya.agent.core

/** One incoming chat message taken from a notification. Held in memory only. */
data class IncomingMessage(
    /** Notification key: the reply action is looked up again by it when the user answers. */
    val key: String,
    val app: String,
    val sender: String,
    val text: String,
    val timeMs: Long,
    /** Group or thread name when it differs from the sender. */
    val conversation: String? = null,
)

enum class MessageKind { TEXT, PROMO_SMS, VOICE_NOTE, PHOTO }

/** A notification action reduced to what is needed to pick the direct-reply one. */
data class ReplyActionInfo(val title: String, val isReplySemantic: Boolean, val hasFreeFormInput: Boolean)

/**
 * Recent message notifications, newest first. Nothing is written to disk: entries expire after
 * [ttlMs] and at most [capacity] are kept, so private chats never pile up on the phone.
 */
class MessageStore(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val items = ArrayList<IncomingMessage>()

    /** Adds a message; returns false for a re-post of one already held (apps re-post the whole thread). */
    @Synchronized
    fun add(msg: IncomingMessage): Boolean {
        prune()
        if (msg.text.isBlank() || msg.sender.isBlank()) return false
        val duplicate = items.any {
            it.app == msg.app && it.sender == msg.sender && it.text == msg.text &&
                kotlin.math.abs(it.timeMs - msg.timeMs) <= DUPLICATE_WINDOW_MS
        }
        if (duplicate) return false
        items.add(msg)
        items.sortByDescending { it.timeMs }
        while (items.size > capacity) items.removeAt(items.size - 1)
        return true
    }

    /** Newest messages, optionally only from people whose name matches [sender]. */
    @Synchronized
    fun recent(sender: String? = null, limit: Int = DEFAULT_READ_LIMIT): List<IncomingMessage> {
        prune()
        val matching = if (sender.isNullOrBlank()) items else items.filter { matchesSender(sender, it) }
        return matching.take(limit)
    }

    /** The conversation a reply to [sender] should go to: the newest one that still has a reply action. */
    @Synchronized
    fun latestFrom(sender: String, canReply: (String) -> Boolean = { true }): IncomingMessage? {
        prune()
        return items.firstOrNull { matchesSender(sender, it) && canReply(it.key) }
    }

    /** The user read or dismissed the notification, so its reply action is gone too. */
    @Synchronized
    fun removeKey(key: String) {
        items.removeAll { it.key == key }
    }

    @Synchronized
    fun size(): Int {
        prune()
        return items.size
    }

    private fun prune() {
        val cutoff = clock() - ttlMs
        items.removeAll { it.timeMs < cutoff }
    }

    companion object {
        const val DEFAULT_CAPACITY = 50
        const val DEFAULT_TTL_MS = 6 * 60 * 60_000L
        const val DEFAULT_READ_LIMIT = 5
        private const val DUPLICATE_WINDOW_MS = 2 * 60_000L
        private const val SENDER_MATCH = 0.8

        /** Apps whose notifications are chat messages Maya may read aloud. */
        val MESSAGE_APPS = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp",
            "com.google.android.apps.messaging" to "SMS",
            "com.android.mms" to "SMS",
            "com.samsung.android.messaging" to "SMS",
            "org.telegram.messenger" to "Telegram",
            "org.telegram.messenger.web" to "Telegram",
            "com.instagram.android" to "Instagram",
            "com.google.android.gm" to "Gmail",
        )

        fun appLabel(pkg: String): String = MESSAGE_APPS[pkg] ?: pkg

        fun matchesSender(spoken: String, msg: IncomingMessage): Boolean =
            ContactResolver.score(spoken, msg.sender) >= SENDER_MATCH ||
                (msg.conversation != null && ContactResolver.score(spoken, msg.conversation) >= SENDER_MATCH)

        /**
         * Picks the inline reply action: the one marked as reply, else one that takes free text.
         * Returns its index, or null when the app offers no direct reply (Gmail opens the app).
         */
        fun pickReplyAction(actions: List<ReplyActionInfo>): Int? {
            val withInput = actions.withIndex().filter { it.value.hasFreeFormInput }
            return (withInput.firstOrNull { it.value.isReplySemantic } ?: withInput.firstOrNull())?.index
        }

        /**
         * Lines to speak, oldest first so the conversation reads in order. Each line stays under the
         * speech limit; message text is read as written.
         */
        fun spokenLines(
            messages: List<IncomingMessage>,
            maxChars: Int = MAX_SPOKEN_CHARS,
            lang: ReplyLanguage = ReplyLanguages.DEFAULT,
        ): List<String> {
            if (messages.isEmpty()) return listOf(noMessages(lang))
            val intro = if (messages.size == 1) null else when (lang) {
                ReplyLanguages.TAMIL -> "${messages.size} messages இருக்கு."
                ReplyLanguages.HINDI -> "${messages.size} messages हैं।"
                else -> "${messages.size} messages."
            }
            val lines = messages.reversed().map { m ->
                val group = m.conversation?.takeIf { it != m.sender }
                val app = appLabel(m.app)
                val head = when (lang) {
                    ReplyLanguages.TAMIL -> "${m.sender}, ${group?.let { "$it group-ல " }.orEmpty()}$app-ல: "
                    ReplyLanguages.HINDI -> "${m.sender}, ${group?.let { "$it group में, " }.orEmpty()}$app पर: "
                    // Names and app labels read the same in every language; only the frame differs.
                    else -> "${m.sender}, ${group?.let { "$it, " }.orEmpty()}$app: "
                }
                val limit = (maxChars - head.length).coerceAtLeast(20)
                val body = formatSpokenBody(m, app, limit, lang)
                if (body.startsWith("PROMO:")) body.removePrefix("PROMO:") else head + body
            }
            return listOfNotNull(intro) + lines
        }

        private val INVISIBLE_CHARS = Regex("[\\uFEFF\\u034F\\u200B-\\u200F\\u2060]+")
        private val UUID_TOKEN = Regex("\\b(?:[a-z0-9]{1,8}-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b", RegexOption.IGNORE_CASE)
        private val PROMO_SMS = Regex(
            "\\b(recharge|unlimited\\s+[45]g|annual\\s+plan|validity|cashback|discount|%\\s*off|limited\\s+period|mega\\s+offer|data\\s+pack|rs\\.?\\s*\\d+.*plan|plan.*rs\\.?\\s*\\d+|subscribe\\s+now|t&c\\s+apply|apply\\s+now|register\\s+now|days\\s+left\\s+to\\s+register|extended\\s+on\\s+popular\\s+demand|webinar|take\\s+the\\s+next\\s+step)\\b|வருடாந்திர\\s+பிளான்|அன்லிமிடெட்|ஆஃபர்|ரீசார்ஜ்|रिचार्ज|ऑफर|अनलिमिटेड|రీఛార్జ్|ఆఫర్|అన్లిమిటెడ్",
            RegexOption.IGNORE_CASE,
        )
        private val VOICE_NOTE = Regex("^(?:\\W*\\s*)?(?:voice\\s+(?:message|note)|audio\\s+message)(?:\\s*\\(\\d+:\\d+\\))?$", RegexOption.IGNORE_CASE)
        private val PHOTO_MSG = Regex("^(?:\\W*\\s*)?(?:photo|image|picture|sticker|gif)(?:\\s*\\(.*\\))?$", RegexOption.IGNORE_CASE)

        fun classify(m: IncomingMessage): MessageKind {
            val normalized = INVISIBLE_CHARS.replace(m.text, " ").replace(Regex("\\s+"), " ").trim()
            if (VOICE_NOTE.matches(normalized)) return MessageKind.VOICE_NOTE
            if (PHOTO_MSG.matches(normalized)) return MessageKind.PHOTO
            val label = appLabel(m.app)
            if ((label == "SMS" || label == "Gmail") && PROMO_SMS.containsMatchIn(normalized)) return MessageKind.PROMO_SMS
            return MessageKind.TEXT
        }

        private fun formatSpokenBody(m: IncomingMessage, app: String, limit: Int, lang: ReplyLanguage): String {
            val normalized = INVISIBLE_CHARS.replace(m.text, " ").replace(Regex("\\s+"), " ").trim()
            return when (classify(m)) {
                MessageKind.VOICE_NOTE -> when (lang) {
                    ReplyLanguages.TAMIL -> "voice message அனுப்பி இருக்காங்க. play பண்ணவா?"
                    ReplyLanguages.HINDI -> "voice message भेजा है। चलाऊँ?"
                    else -> "sent a voice message. Want me to play it?"
                }
                MessageKind.PHOTO -> when (lang) {
                    ReplyLanguages.TAMIL -> "photo அனுப்பி இருக்காங்க. open பண்ணி என்ன இருக்குன்னு சொல்லவா?"
                    ReplyLanguages.HINDI -> "photo भेजा है। खोलकर बताऊँ?"
                    else -> "sent a photo. Want me to open and describe it?"
                }
                MessageKind.PROMO_SMS -> when (lang) {
                    ReplyLanguages.TAMIL -> "PROMO:${m.sender} இருந்து promotional SMS வந்திருக்கு."
                    ReplyLanguages.HINDI -> "PROMO:${m.sender} से promotional SMS आया है।"
                    else -> "PROMO:Promotional SMS from ${m.sender}."
                }
                MessageKind.TEXT -> cleanSpokenText(normalized, app, limit)
            }
        }

        private fun cleanSpokenText(normalized: String, app: String, limit: Int): String {
            val noUuid = UUID_TOKEN.replace(normalized, "code").trim()
            val effectiveLimit = if (app == "SMS") minOf(limit, MAX_SMS_SPOKEN_CHARS) else limit
            if (noUuid.length <= effectiveLimit) return noUuid
            val cut = noUuid.take(effectiveLimit)
            val sentenceEnd = listOf('.', '!', '?').map { cut.lastIndexOf(it) }.maxOrNull() ?: -1
            return if (app == "SMS" && sentenceEnd >= 20) cut.substring(0, sentenceEnd + 1) else cut
        }

        private const val MAX_SMS_SPOKEN_CHARS = 120

        /** Said when there is nothing new; other languages hear Maya's translated line. */
        fun noMessages(lang: ReplyLanguage): String = when (lang) {
            ReplyLanguages.HINDI -> "कोई नया message नहीं है।"
            ReplyLanguages.ENGLISH -> "No new messages."
            else -> NO_MESSAGES
        }

        const val NO_MESSAGES = "புது messages எதுவும் இல்ல."
        private const val MAX_SPOKEN_CHARS = 250
    }
}
