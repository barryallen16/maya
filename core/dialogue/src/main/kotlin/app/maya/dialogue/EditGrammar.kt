package app.maya.dialogue

import app.maya.contracts.Slot
import app.maya.text.OffsetTokenizer
import app.maya.text.Transliteration

/** A replacement value for one slot from an edit frame. */
data class EditResult(val newValueSlot: Slot, val rawValue: String)

/**
 * Edit frames of base design §6.3: "illa, <name>-kku" replaces RECIPIENT, "message-a maathu"
 * replaces CONTENT, "SMS-la" replaces CHANNEL, "enna maathu" names the slot to change. `detect`
 * returns null for anything that is not an edit.
 */
object EditGrammar {
    private val RECIPIENT_SUFFIXES = listOf("-kku", "-ku", "-க்கு", "-கு")
    private val CONTENT_WORDS = setOf("message", "content", "text", "sollen", "sollu", "message-a", "content-a")
    private val EDIT_VERBS = setOf("maathu", "maathunga", "maatru", "change", "edit", "update", "badal", "maathidu")
    private val ASKS_WHAT = setOf("enna", "edhu", "what", "which")
    private val CHANNEL_WORDS = mapOf(
        "sms" to "SMS", "sms-la" to "SMS", "smsla" to "SMS",
        "whatsapp" to "WHATSAPP", "whatsapp-la" to "WHATSAPP", "whatsapla" to "WHATSAPP",
    )
    private val NEGATED_PREFIXES = setOf("illa", "illai", "vendaam", "venaam", "vendam", "no")

    /** Detects an edit frame in [text]; null when [text] is not an edit. */
    fun detect(text: String): EditResult? {
        val raw = OffsetTokenizer.normalise(text).split(' ').filter { it.isNotEmpty() }
        val latin = Transliteration.toLatin(OffsetTokenizer.normalise(text)).lowercase()
            .split(' ').map { it.trim(',', '.') }.filter { it.isNotEmpty() }
        if (latin.isEmpty()) return null
        channelEdit(latin)?.let { return it }
        recipientEdit(raw, latin)?.let { return it }
        contentEdit(raw, latin)?.let { return it }
        return null
    }

    /** "SMS-la anuppu": the frame names the channel; the whole utterance becomes the replacement. */
    private fun channelEdit(tokens: List<String>): EditResult? {
        val token = tokens.firstOrNull { it in CHANNEL_WORDS }
        val channel = CHANNEL_WORDS[token] ?: return null
        return EditResult(Slot.CHANNEL, channel)
    }

    /** "illa, Ravi-kku anuppu" / "Ravi-kku maathu": negated prefix plus recipient suffix → RECIPIENT. */
    private fun recipientEdit(raw: List<String>, tokens: List<String>): EditResult? {
        val negated = tokens.first() in NEGATED_PREFIXES
        val index = tokens.indexOfFirst { t -> RECIPIENT_SUFFIXES.any { t.endsWith(it) && t.length > it.length } }
        if (index < 0) return null
        val token = raw.getOrNull(index)?.let { t -> RECIPIENT_SUFFIXES.firstOrNull { t.endsWith(it) }?.let { t.removeSuffix(it) } }
            ?: return null
        if (token.isEmpty()) return null
        if (!negated && tokens.none { it in EDIT_VERBS }) return null
        return EditResult(Slot.RECIPIENT, token.trim(',', '.'))
    }

    /** "message-a maathu" / "enna maathu": EDIT_VERBS names the slot; the tail after the verb is the value. */
    private fun contentEdit(raw: List<String>, tokens: List<String>): EditResult? {
        val verbIndex = tokens.indexOfFirst { it in EDIT_VERBS }
        if (verbIndex < 0) return null
        val prefix = tokens.take(verbIndex)
        if (prefix.none { it in CONTENT_WORDS || it in ASKS_WHAT || it.removeSuffix("-a") in CONTENT_WORDS }) return null
        val value = raw.drop(verbIndex + 1).joinToString(" ").trim(',', '.')
        return EditResult(Slot.CONTENT, value)
    }
}
