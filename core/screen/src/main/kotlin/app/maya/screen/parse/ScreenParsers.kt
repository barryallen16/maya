package app.maya.screen.parse

import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import app.maya.screen.snapshot.SnapshotNormaliser

/** Typed read of a YouTube feed row description. */
data class YoutubeRow(
    val title: String,
    val duration: ParserValue.Duration,
    val channel: String,
    val suffix: String?,
    val views: String,
    val age: String,
    val kind: String,
    val raw: String,
) {
    val isShort: Boolean get() = kind == "play Short"
    val verified: Boolean get() = suffix == "verified"
    val officialArtistChannel: Boolean get() = suffix == "Official Artist Channel"
}

/** WhatsApp outgoing message status; unknown tick text maps to [UNKNOWN]. */
enum class WhatsAppStatusValue { SENT, DELIVERED, READ, UNKNOWN }

/** What a WhatsApp tick means for a send wait: pending is awaited, never treated as failed. */
enum class WhatsAppDeliveryOutcome { AWAIT_MORE, DELIVERED_OR_READ, FAILED }

/** One Clock alarm row: time from `digital_clock`, enabled from `onoff.checked` (descs are unstructured). */
data class ClockAlarm(val time: String, val enabled: Boolean)

/** Parsers for whole screens and rows that are not simple id-keyed strings. Base design §5.2, §5.5. */
object ScreenParsers {
    private val SHORT_ROW = Regex("""^(?<title>.+?) – (?<kind>play Short)$""")
    private val SUBSCRIBERS = Regex("""\b\d[\d,.]*[KM]?\s+subscribers\b""")
    private val AD_VIEWS = Regex("""\b(?:views?|subscribers)\s*$""")

    /** Parses a YouTube feed-row description; null for a channel card, ad or unrelated description. */
    fun parseYoutubeRow(node: Node): YoutubeRow? {
        val text = SnapshotNormaliser.normalise(node.desc.ifBlank { node.text })
        if (isYoutubeAd(text) || isChannelCard(text)) return null
        val short = SHORT_ROW.matchEntire(text)
        if (short != null) {
            return YoutubeRow(
                title = short.groupValues[1],
                duration = ParserValue.Duration(0, ""),
                channel = "",
                suffix = null,
                views = "",
                age = "",
                kind = "play Short",
                raw = text,
            )
        }
        val parsed = Parsers.parse(Parsers.YOUTUBE_ROW, text) ?: return null
        val duration = parsed.duration("duration") ?: return null
        return YoutubeRow(
            title = parsed.text("title").orEmpty(),
            duration = duration,
            channel = parsed.text("channel").orEmpty(),
            suffix = parsed.rawText("suffix")?.takeIf { it.isNotEmpty() },
            views = parsed.rawText("views").orEmpty(),
            age = parsed.text("age").orEmpty(),
            kind = parsed.text("kind").orEmpty(),
            raw = text,
        )
    }

    /** True when a YouTube row description is an ad slot: an ad label, a sponsored row, or no `play video` tail. */
    fun isYoutubeAd(text: String): Boolean {
        val normalised = SnapshotNormaliser.normalise(text)
        if (normalised.startsWith("Ad · ") || normalised == "Sponsored") return true
        if (!normalised.contains(" – ")) return false
        return !normalised.endsWith("– play video") && !normalised.endsWith("– play Short") &&
            AD_VIEWS.containsMatchIn(normalised)
    }

    /** True when a YouTube description is a channel block or channel card, not a video row. */
    fun isChannelCard(text: String): Boolean {
        val normalised = SnapshotNormaliser.normalise(text)
        return SUBSCRIBERS.containsMatchIn(normalised) || normalised.startsWith("Go to channel ")
    }

    /** True when a row description is a Short or a Short history-rail item. */
    fun isShortRow(text: String): Boolean {
        val normalised = SnapshotNormaliser.normalise(text)
        return normalised.endsWith("– play Short") || normalised.endsWith(" – play Short")
    }

    /** Rows that `pick_row` must skip: ads, Shorts inside the video feed, and channel cards. */
    fun pickRowCandidates(snapshot: ScreenSnapshot): List<Node> = snapshot.nodes.filter { node ->
        val text = SnapshotNormaliser.normalise(node.desc.ifBlank { node.text })
        text.isNotEmpty() && !isYoutubeAd(text) && !isChannelCard(text) && !isShortRow(text)
    }

    /** WhatsApp status from a `status` tick description. */
    fun whatsappStatus(text: String): WhatsAppStatusValue = when (SnapshotNormaliser.normalise(text)) {
        "Sent" -> WhatsAppStatusValue.SENT
        "Delivered" -> WhatsAppStatusValue.DELIVERED
        "Read" -> WhatsAppStatusValue.READ
        else -> WhatsAppStatusValue.UNKNOWN
    }

    /** Send-wait outcome: pending states are awaited, not failed; only an explicit failure fails. */
    fun whatsappDelivery(outcome: WhatsAppStatusValue): WhatsAppDeliveryOutcome = when (outcome) {
        WhatsAppStatusValue.SENT -> WhatsAppDeliveryOutcome.AWAIT_MORE
        WhatsAppStatusValue.DELIVERED, WhatsAppStatusValue.READ -> WhatsAppDeliveryOutcome.DELIVERED_OR_READ
        WhatsAppStatusValue.UNKNOWN -> WhatsAppDeliveryOutcome.FAILED
    }

    /** Reads Clock alarms: `digital_clock` text plus its `onoff` switch's `checked` flag. */
    fun clockAlarms(snapshot: ScreenSnapshot): List<ClockAlarm> {
        val onoffByParent = snapshot.nodes.filter { isOnoff(it) }.associateBy { it.parent }
        return snapshot.nodes
            .filter { isDigitalClock(it) }
            .map { clock ->
                val card = if (clock.parent != null) clock.parent else null
                val onoff = card?.let { onoffByParent[it] } ?: onoffByParent[clock.key]
                ClockAlarm(SnapshotNormaliser.normalise(clock.text), onoff?.flags?.checked == true)
            }
    }

    private fun isDigitalClock(node: Node): Boolean = shortId(node) == "digital_clock"

    private fun isOnoff(node: Node): Boolean = shortId(node) == "onoff"

    private fun shortId(node: Node): String? = node.viewId?.substringAfter(":id/")
}
