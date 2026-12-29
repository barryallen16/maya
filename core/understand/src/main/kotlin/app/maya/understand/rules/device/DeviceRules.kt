package app.maya.understand.rules.device

import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens

/**
 * Device frames of base design §4.2 tier 2 (`DeviceRules`): volume, torch, media transport, info
 * reads, open/close app and settings pages.
 *
 * A read query ("what's the time", "battery evlo irukku", "tum kya kar sakte ho") becomes TIME, DATE,
 * BATTERY or HELP_QUERY and never turns into a send or a call. Volume keeps the raw direction/level
 * word as a span; the resolver maps it to `Value.Level`/`Value.Direction`. A settings page is named
 * only through the closed [SettingsPage] enum, and a page outside that set abstains so policy
 * refuses "open the quantum settings page". A bare "torch" with no direction word is left to the
 * resolver's default ask rather than guessing.
 */
internal object DeviceRules : RuleFamily {
    private val VOLUME_WORDS = setOf(
        "volume", "volum", "vol", "sound", "awaaz", "avaaz", "sabda", "saththam",
    )
    private val TORCH_WORDS = setOf("torch", "flashlight", "torchu", "taars", "vilakku")
    private val MEDIA_VERBS = setOf(
        "play", "pause", "next", "previous", "prev", "resume", "forward", "rewind", "skip", "podhu", "podu",
    )
    private val MEDIA_NOUNS = setOf("music", "song", "paattu", "pattu", "track", "video", "media", "paata")
    private val OPEN_VERBS = setOf("open", "launch", "thorakku", "thorakko", "kholo", "khol")
    private val CLOSE_VERBS = setOf("close", "exit", "quit", "moodu", "band", "bandh")
    private val APP_WORDS = setOf(
        "app", "appu", "youtube", "youtube-la", "whatsapp", "instagram", "maps", "gmail", "chrome",
        "camera", "spotify", "clock", "stopwatch", "tasks", "swiggy", "rapido", "zomato", "dialer",
        "contacts", "calculator", "calendar", "settings", "setting",
    )
    private val TIME_WORDS = setOf("time", "now", "mani", "neram", "samay")
    private val DATE_WORDS = setOf("date", "today", "thari", "aaj")
    private val BATTERY_WORDS = setOf("battery", "charge", "charging", "battari")
    private val HELP_QUERY_WORDS = setOf("capability", "capabilities", "commands")
    private val UP_WORDS = setOf("up", "increase", "high", "jaada", "more", "full", "ethu")
    private val DOWN_WORDS = setOf("down", "kammi", "kam", "decrease", "lower", "less", "low", "kuranju")
    private val LEVEL_NUMBER_WORDS = setOf(
        "ten", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety", "hundred",
    )
    private val PAGE_ALIASES: Map<String, SettingsPage> = mapOf(
        "battery" to SettingsPage.BATTERY_SAVER, "saver" to SettingsPage.BATTERY_SAVER,
        "location" to SettingsPage.LOCATION, "gps" to SettingsPage.LOCATION,
        "apps" to SettingsPage.APPS, "wifi" to SettingsPage.WIFI, "vaifai" to SettingsPage.WIFI,
        "bluetooth" to SettingsPage.BLUETOOTH, "display" to SettingsPage.DISPLAY,
        "screen" to SettingsPage.DISPLAY, "language" to SettingsPage.LANGUAGE,
        "security" to SettingsPage.SECURITY, "hotspot" to SettingsPage.HOTSPOT,
        "sound" to SettingsPage.SOUND, "date" to SettingsPage.DATE,
        "accessibility" to SettingsPage.ACCESSIBILITY,
    )
    private val SETTINGS_WORDS = setOf("settings", "page")
    private val ON_WORDS = setOf("on", "eettu", "ethu", "start")
    private val OFF_WORDS = setOf("off", "band", "nirutthu", "stop")

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.latin.isEmpty()) return emptyList()
        return when {
            isSettingsPage(t) -> settingsPageOrNull(t)?.let { listOf(it) } ?: emptyList()
            isInfoRead(t) -> info(t)
            isTorch(t) -> listOf(torch(t))
            isVolume(t) -> listOf(volume(t))
            isMedia(t) -> listOf(media(t))
            isOpenClose(t) -> openClose(t)
            else -> emptyList()
        }
    }

    /** Info reads: TIME, DATE, BATTERY or HELP_QUERY; never a send or a call. */
    private fun isInfoRead(t: RuleTokens): Boolean =
        t.latin.any { it in TIME_WORDS || it in DATE_WORDS || it in BATTERY_WORDS } ||
            t.latin.any { it in HELP_QUERY_WORDS } ||
            (t.latin.any { it in QUESTION_WORDS } && t.latin.any { it in CAPABILITY_WORDS })

    private val QUESTION_WORDS = setOf("kya", "what", "kyaa", "enna", "tum", "whats", "which")
    private val CAPABILITY_WORDS = setOf("kar", "sakte", "ho", "sakta", "sakthe", "capability", "commands", "do")

    private fun info(t: RuleTokens): List<LabelledIntent> = when {
        t.latin.any { it in BATTERY_WORDS } -> listOf(RuleLabel.intent(IntentId.BATTERY))
        t.latin.any { it in DATE_WORDS } -> listOf(RuleLabel.intent(IntentId.DATE))
        t.latin.any { it in TIME_WORDS } -> listOf(RuleLabel.intent(IntentId.TIME))
        else -> listOf(RuleLabel.intent(IntentId.HELP_QUERY))
    }
    private fun isTorch(t: RuleTokens): Boolean = t.latin.any { it in TORCH_WORDS }

    /** Torch frame: the on/off word as a DIRECTION span, if the utterance carries one. */
    private fun torch(t: RuleTokens): LabelledIntent {
        val at = t.latin.indexOfFirst { it in ON_WORDS || it in OFF_WORDS }
        val spans = if (at >= 0) mapOf(Slot.DIRECTION to t.content[at].span) else emptyMap()
        return RuleLabel.intent(IntentId.TORCH, spans)
    }

    private fun isVolume(t: RuleTokens): Boolean = t.latin.any { it in VOLUME_WORDS }

    /** Volume frame: the direction word or level number said, as a span; nothing guessed. */
    private fun volume(t: RuleTokens): LabelledIntent {
        val spans = mutableMapOf<Slot, Span>()
        val directionAt = t.latin.indexOfFirst { it in UP_WORDS || it in DOWN_WORDS }
        val levelAt = t.latin.indexOfFirst { it in LEVEL_NUMBER_WORDS || it.toIntOrNull() != null }
        when {
            directionAt >= 0 -> spans[Slot.DIRECTION] = t.content[directionAt].span
            levelAt >= 0 -> spans[Slot.LEVEL] = t.content[levelAt].span
        }
        return RuleLabel.intent(IntentId.VOLUME, spans, contentMode = if (spans.isNotEmpty()) ContentMode.VERBATIM else ContentMode.NONE)
    }

    private fun isMedia(t: RuleTokens): Boolean {
        val verb = t.latin.any { it in MEDIA_VERBS }
        return verb && (t.latin.any { it in MEDIA_NOUNS } || t.latin.size == 1)
    }

    /** Media transport, else a play with a query as MEDIA_PLAY_QUERY. */
    private fun media(t: RuleTokens): LabelledIntent {
        val at = t.latin.indexOfFirst { it in MEDIA_VERBS }
        val playVerb = t.content.getOrNull(at)?.latin == "play"
        if (playVerb && t.latin.any { it in MEDIA_NOUNS || it == "on" || it == "youtube" }) {
            val queryAt = t.content.indexOfFirst { it.latin !in MEDIA_VERBS && it.latin !in MEDIA_NOUNS }
            val spans = if (queryAt >= 0) mapOf(Slot.QUERY to t.spanOf(queryAt)) else emptyMap()
            return RuleLabel.intent(IntentId.MEDIA_PLAY_QUERY, spans, contentMode = ContentMode.VERBATIM)
        }
        val spans = if (at >= 0) mapOf(Slot.DIRECTION to t.content[at].span) else emptyMap()
        return RuleLabel.intent(IntentId.MEDIA_TRANSPORT, spans)
    }

    private fun isSettingsPage(t: RuleTokens): Boolean =
        t.latin.any { it in SETTINGS_WORDS } && t.latin.any { it in PAGE_VERBS } && settingsPageOrNull(t) != null

    private val PAGE_VERBS = setOf("open", "launch", "show", "drive", "menu")

    /** Settings page via the closed [SettingsPage] enum only; unknown pages abstain. */
    private fun settingsPageOrNull(t: RuleTokens): LabelledIntent? {
        if (t.latin.none { it in SETTINGS_WORDS }) return null
        val pageAt = t.latin.indexOfFirst { it in PAGE_ALIASES }
        if (pageAt < 0) return null
        return RuleLabel.intent(
            IntentId.SETTINGS_PAGE,
            mapOf(Slot.PAGE to t.content[pageAt].span),
            contentMode = ContentMode.VERBATIM,
        )
    }

    private fun isOpenClose(t: RuleTokens): Boolean =
        t.latin.any { it in OPEN_VERBS || it in CLOSE_VERBS } && t.latin.any { it in APP_WORDS }

    /** Open/close app: the APP span from the app word; a settings page resolves through PAGE. */
    private fun openClose(t: RuleTokens): List<LabelledIntent> {
        val verbAt = t.latin.indexOfFirst { it in OPEN_VERBS || it in CLOSE_VERBS }
        val closing = t.latin[verbAt] in CLOSE_VERBS
        if (!closing && t.latin.any { it == "settings" || it == "setting" }) {
            settingsPageOrNull(t)?.let { return listOf(it) }
            // A settings word without a closed PAGE alias is not an app: abstain so policy refuses.
            if (t.latin.any { it == "page" }) return emptyList()
        }
        val appAt = t.content.indexOfFirst { it.latin in APP_WORDS && it.latin !in OPEN_VERBS }
        if (appAt < 0) return emptyList()
        val id = if (closing) IntentId.CLOSE_APP else IntentId.OPEN_APP
        return listOf(RuleLabel.intent(id, mapOf(Slot.APP to t.content[appAt].span)))
    }
}
