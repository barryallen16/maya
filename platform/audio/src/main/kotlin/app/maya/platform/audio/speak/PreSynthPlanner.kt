package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

/**
 * Expands pre-synthesis inputs into [PreSynthItem]s (base design §6.2: fixed lines, confirm
 * templates for the top 20 contacts × call/WhatsApp/SMS, and top apps).
 *
 * Inputs are plain lists so no data source is hardcoded. Order is fixed: fixed lines, then
 * each contact in input order with channels CALL, WHATSAPP, SMS, then apps in input order. The
 * caller passes the [SpeakerChoice] per language, so Bulbul and cloned-voice items get different
 * cache keys; a language with no Bulbul speaker id must supply one.
 */
object PreSynthPlanner {
    /** Cap on contacts: never more than the top 20 (base design §6.2). */
    const val MAX_CONTACTS: Int = 20

    /** Confirm template line; same phrase the confirm window speaks (base design §6.2, §6.3). */
    private val CONFIRM_TEMPLATE = PhraseId("POLICY_CONFIRM_GENERIC")

    /** Pace percentage for pre-synthesised lines: normal (1.0 pace, base design §6.2). */
    private const val PACE_PERCENT = 100

    fun plan(
        fixedLines: List<LineSpec>,
        contactDisplayNames: List<String>,
        appDisplayNames: List<String>,
        lang: Lang = Lang.TA,
        choice: SpeakerChoice = SpeakerChoice(VoiceMode.BULBUL, VoiceSelection.requireSpeaker(lang)),
    ): List<PreSynthItem> {
        val items = ArrayList<PreSynthItem>()
        val speaker = choice.speakerId
        val identity = choice.voiceIdentity
        fixedLines.forEach { line -> items += item(describe(line), line, lang, speaker, identity) }
        contactDisplayNames.take(MAX_CONTACTS).forEach { name ->
            ConfirmChannel.entries.forEach { channel ->
                val line = LineSpec(CONFIRM_TEMPLATE, mapOf("Name" to LineArg.Name(name)))
                items += item("confirm:${channel.name}:$name", line, lang, speaker, identity)
            }
        }
        appDisplayNames.forEach { name ->
            val line = LineSpec(CONFIRM_TEMPLATE, mapOf("Name" to LineArg.Name(name)))
            items += item("app:$name", line, lang, speaker, identity)
        }
        return items
    }

    /** Shortcut: the design gives no renderer output to the planner, so the key text is the
     * phrase id plus typed args instead of the rendered sentence; swap to rendered tts once wired. */
    private fun describe(line: LineSpec): String =
        line.id.v + "|" + line.args.entries.sortedBy { it.key }.joinToString("|") { (k, v) -> "$k=${argText(v)}" }

    private fun argText(arg: LineArg): String = when (arg) {
        is LineArg.Name -> arg.s
        is LineArg.Num -> arg.n.toString()
        is LineArg.Money -> arg.paise.toString()
        is LineArg.Duration -> arg.ms.toString()
        is LineArg.Verbatim -> arg.s
    }

    private fun item(text: String, line: LineSpec, lang: Lang, speaker: String, identity: String): PreSynthItem =
        PreSynthItem(
            SpeakerCacheKey.of(text, speaker, PACE_PERCENT, lang, identity),
            line,
            lang,
        )
}
