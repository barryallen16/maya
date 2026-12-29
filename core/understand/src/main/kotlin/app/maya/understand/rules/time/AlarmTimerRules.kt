package app.maya.understand.rules.time

import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.text.NumberWords
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens
import app.maya.understand.rules.control.NegationRules

/**
 * Alarm, timer and reminder frames of base design §4.2 tier 2 (`AlarmTimerRules`).
 *
 * A frame is recognised only when the utterance names it as a content word ("alarm", "timer",
 * "reminder", ta "டைமர்"), so "good night" and "what's the time" never become an alarm. A frame
 * without a spoken time or duration carries no TIME/DURATION span: the resolver reports Missing and
 * policy asks, never a default. The time and duration text is parsed with `:core:text` [NumberWords],
 * which owns "ara mani" = 30 min and "6 am". A cancel word anywhere in the utterance makes the frame
 * a cancel ("alarm vendam" is a negated ALARM_CANCEL), and a ringing-alarm dismiss/snooze is decided
 * by the `lastOutcome` ringing state, not by the transcript alone.
 */
internal object AlarmTimerRules : RuleFamily {
    private val ALARM_KEYS = setOf("alarm", "alarum", "alaram")
    private val TIMER_KEYS = setOf("timer", "taimer", "taimaru", "taimar")
    private val REMINDER_KEYS = setOf("reminder", "remind", "reminderu", "reminder-a")
    private val CANCEL_WORDS = setOf(
        "cancel", "off", "remove", "delete", "vendam", "venaam", "vendaam", "nirutthu", "stop", "podhum",
    )
    private val SNOOZE_WORDS = setOf("snooze", "thallu", "thalli")
    private val DISMISS_WORDS = setOf("dismiss", "moodu", "stop", "off", "nirutthu")
    private val REPEAT_WORDS = setOf("daily", "every", "everyday", "naalum", "roz", "har", "annikitam")
    private val DAY_WORDS = setOf(
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "wed", "thu", "fri", "sat", "sun",
    )
    private val TIME_WORDS = setOf(
        "kaalai", "saayangaalam", "saayangalam", "raathiri", "raatri", "morning", "evening", "night",
        "am", "pm", "subah", "savera", "shaam", "sham", "afternoon", "athu", "pattu", "pathu", "paththu",
    )
    private val MARKERS = setOf(
        "mani", "minute", "minutes", "baje", "oclock", "thirty", "forty", "fifty", "fifteen",
        "quarter", "half", "ara", "aadha", "paathi", "paadhi",
    )
    private val NUMBER_WORDS: Set<String> = setOf(
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "onnu", "rendu", "moonu", "naalu", "anju", "aaru", "ezhu", "ettu", "onbadhu",
        "pattu", "pathu", "paththu", "aimbadhu", "noortu",
        "ek", "do", "teen", "char", "paanch", "chhe", "saat", "aath", "nau", "das",
        // fraction words that open a duration ("ara mani" = 30 min)
        "ara", "aadha", "paathi", "paadhi", "half", "sawa", "quarter",
    )
    private val UNIT_WORDS: Set<String> = setOf(
        "mani", "minute", "minutes", "nimisham", "nimitam", "nimidam", "minat", "min", "hour", "hours",
        "ghanta", "ghante", "second", "seconds", "nodi", "sec", "day", "days", "naal", "din", "neram",
    )

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.latin.isEmpty()) return emptyList()
        val alarmAt = t.latin.indexOfFirst { it in ALARM_KEYS }
        val timerAt = t.latin.indexOfFirst { it in TIMER_KEYS }
        val reminderAt = t.latin.indexOfFirst { it in REMINDER_KEYS }
        snoozeOrDismiss(t, d)?.let { return it }
        return when {
            reminderAt >= 0 -> reminder(t)
            alarmAt >= 0 -> alarm(t, alarmAt)
            timerAt >= 0 -> timer(t)
            else -> emptyList()
        }
    }

    /**
     * Snooze or dismiss of a ringing alarm: the ringing state (`lastOutcome.verified`) decides
     * whether the ringing verbs are a snooze/dismiss. Without an alarm word and without a ringing
     * state the verb stays whatever the surrounding frame says ("stop", "cancel").
     */
    private fun snoozeOrDismiss(t: RuleTokens, d: DialogueState): List<LabelledIntent>? {
        if (t.latin.any { it in SNOOZE_WORDS }) return listOf(RuleLabel.intent(IntentId.ALARM_SNOOZE))
        if (d.lastOutcome?.verified == true && t.latin.any { it in DISMISS_WORDS }) {
            return listOf(RuleLabel.intent(IntentId.ALARM_DISMISS))
        }
        return null
    }

    /** Alarm frame: cancel on any cancel word, else set with TIME if spoken. */
    private fun alarm(t: RuleTokens, alarmAt: Int): List<LabelledIntent> {
        val spans = mutableMapOf<Slot, Span>()
        clockSpan(t)?.let { spans[Slot.TIME] = it }
        repeatSpan(t)?.let { spans[Slot.REPEAT_DAYS] = it }
        if (t.latin.any { it in CANCEL_WORDS }) {
            return listOf(RuleLabel.intent(IntentId.ALARM_CANCEL, spans, negated = NegationRules.negatesAt(t, alarmAt)))
        }
        return listOf(RuleLabel.intent(IntentId.ALARM_SET, spans))
    }

    /** Timer frame: cancel on any cancel word, else set with the spoken duration when present. */
    private fun timer(t: RuleTokens): List<LabelledIntent> {
        val spans = mutableMapOf<Slot, Span>()
        durationSpan(t)?.let { spans[Slot.DURATION] = it }
        if (t.latin.any { it in CANCEL_WORDS }) return listOf(RuleLabel.intent(IntentId.TIMER_CANCEL, spans))
        return listOf(RuleLabel.intent(IntentId.TIMER_SET, spans))
    }

    /** Reminder frame: DURATION or TIME plus the reminder text said with the frame. */
    private fun reminder(t: RuleTokens): List<LabelledIntent> {
        val spans = mutableMapOf<Slot, Span>()
        durationSpan(t)?.let { spans[Slot.DURATION] = it }
        if (Slot.DURATION !in spans) clockSpan(t)?.let { spans[Slot.TIME] = it }
        repeatSpan(t)?.let { spans[Slot.REPEAT_DAYS] = it }
        spans[Slot.REMINDER_TEXT] = t.contentSpan() ?: return emptyList()
        return listOf(RuleLabel.intent(IntentId.REMINDER_SET, spans, contentMode = ContentMode.VERBATIM))
    }

    /** Span of the clock-time phrase validated with [NumberWords], or null. */
    private fun clockSpan(t: RuleTokens): Span? {
        val start = t.content.indexOfFirst { it.latin in TIME_WORDS || it.latin in NUMBER_WORDS || it.latin.toIntOrNull() != null }
        if (start < 0) return null
        val end = consumeClock(t, start)
        val candidate = t.u.text.substring(t.content[start].span.start, t.content[end].span.end)
        if (NumberWords.parseTime(candidate) == null && NumberWords.timeWord(candidate) == null) return null
        return Span(t.content[start].span.start, t.content[end].span.end)
    }

    /**
     * Span of a duration phrase ("ara mani", "5 minute", ta "பத்து நிமிடம்"), or null.
     *
     * A quantity word or number must precede the unit word. [NumberWords] owns the Latin value
     * ("ara mani" = 30 min); a Tamil-script quantity is still a DURATION span as spoken and the
     * resolver owns the TimeSpec value.
     */
    private fun durationSpan(t: RuleTokens): Span? {
        val unitAt = t.content.indexOfFirst { it.latin in UNIT_WORDS }
        if (unitAt <= 0) return null
        val quantity = t.content[unitAt - 1]
        if (quantity.latin !in NUMBER_WORDS && quantity.latin.toIntOrNull() == null && quantity.text.none { it.isDigit() }) return null
        return Span(quantity.span.start, t.content[unitAt].span.end)
    }

    /** Span of repeat-day wording ("daily", "every day") in [t], or null. */
    private fun repeatSpan(t: RuleTokens): Span? {
        val start = t.content.indexOfFirst { it.latin in REPEAT_WORDS || it.latin in DAY_WORDS }
        if (start < 0) return null
        return t.spanOf(start, consumeDay(t, start))
    }

    private fun consumeClock(t: RuleTokens, start: Int): Int {
        var end = start
        for (i in start + 1 until t.content.size) {
            val word = t.content[i].latin
            if (word in MARKERS || word in TIME_WORDS || word in NUMBER_WORDS || word.toIntOrNull() != null) end = i else break
        }
        return end
    }

    private fun consumeDay(t: RuleTokens, start: Int): Int {
        var end = start
        for (i in start + 1 until t.content.size) {
            if (t.content[i].latin in DAY_WORDS || t.content[i].latin == "day") end = i else break
        }
        return end
    }
}
