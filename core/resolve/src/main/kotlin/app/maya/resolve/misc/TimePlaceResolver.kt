package app.maya.resolve.misc

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.PlaceRef
import app.maya.contracts.TimeSpec
import app.maya.text.NumberWords
import app.maya.text.PhoneticFold
import java.time.Instant
import java.time.ZoneId

/** Result of resolving a TIME span. Base design §4.4. */
sealed interface TimeMatch {
    /** A clock time. [spoken] marks an hour that had no AM/PM and resolved to the next occurrence. */
    data class AtClock(val spec: TimeSpec.AtClock, val spoken: Boolean) : TimeMatch

    /** A relative duration in milliseconds. */
    data class Duration(val ms: Long) : TimeMatch

    /** The span could not be parsed. */
    data object NotFound : TimeMatch
}

/** Result of resolving a PLACE span. Base design §4.4. */
data class PlaceMatch(val place: PlaceRef, val needsGps: Boolean)

/**
 * Time and place resolution. Base design §4.4: ta/hi/en number words through [NumberWords], day
 * parts "kaalai/saayangaalam/raathiri", AM/PM words, an ambiguous hour resolves to the next occurrence
 * and is marked spoken; veedu/home/ghar → SavedHome, office/work → SavedWork, here/inga/my location →
 * CurrentLocation (`needsGps`), else Named(span). Places are never matched against contacts.
 */
class TimePlaceResolver(private val prefs: () -> AccountPrefsData) {
    /** Resolves a TIME span text; [nowMs] is the turn clock epoch for "next occurrence". */
    fun resolveTime(spanText: String, nowMs: Long): TimeMatch {
        val parsed = NumberWords.parseTime(spanText) ?: return TimeMatch.NotFound
        val now = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault())
        val nowOfDay = now.hour * 60 + now.minute
        val dayPart = NumberWords.dayPartOf(spanText)
        val minute = parsed.minute
        if (dayPart == null) {
            val hour = parsed.hour % 24
            val other = (hour + 12) % 24
            val first = hour * 60 + minute
            val second = other * 60 + minute
            val candidates = listOf(hour to first, other to second)
                .sortedBy { (_, ofDay) -> if (ofDay >= nowOfDay) ofDay else ofDay + 1440 }
            val chosen = candidates.first()
            val dayOffset = if (chosen.second >= nowOfDay) 0 else 1
            return TimeMatch.AtClock(TimeSpec.AtClock(chosen.first, minute, dayOffset, emptySet()), true)
        }
        val hour = when (dayPart) {
            NumberWords.DayPart.AM -> if (parsed.hour == 12) 0 else parsed.hour % 12
            NumberWords.DayPart.PM -> if (parsed.hour % 12 == 0) 12 else parsed.hour % 12 + 12
        }
        val dayOffset = if (hour * 60 + minute >= nowOfDay) 0 else 1
        return TimeMatch.AtClock(TimeSpec.AtClock(hour, minute, dayOffset, emptySet()), false)
    }

    /** Resolves a DURATION span text to an InDuration, or null. */
    fun resolveDuration(spanText: String): TimeSpec.InDuration? =
        NumberWords.parseDuration(spanText)?.let { TimeSpec.InDuration(it.ms) }

    /** Resolves a PLACE span text; [needsGps] is true only for [PlaceRef.CurrentLocation]. */
    fun resolvePlace(spanText: String, slotIsFrom: Boolean): PlaceMatch {
        val text = spanText.trim()
        val tokens = PhoneticFold.words(text)
        val joined = tokens.joinToString(" ")
        val data = prefs()
        if (CURRENT.any { joined == it || joined.contains(" $it ") || joined.startsWith("$it ") || joined.endsWith(" $it") } ||
            tokens.any { it in HERE }
        ) {
            return PlaceMatch(PlaceRef.CurrentLocation, true)
        }
        if (tokens.any { it in HOME }) return PlaceMatch(PlaceRef.SavedHome, false)
        if (tokens.any { it in WORK }) return PlaceMatch(PlaceRef.SavedWork, false)
        val pickup = data.rideSavedPickup
        if (slotIsFrom && pickup != null && tokens.any { it in PICKUP }) {
            return PlaceMatch(PlaceRef.Named(pickup), false)
        }
        return PlaceMatch(PlaceRef.Named(text), false)
    }

    private companion object {
        fun folded(keywords: List<String>): Set<String> =
            keywords.flatMap { PhoneticFold.words(it) }.toSet()

        val HOME: Set<String> = folded(listOf("veedu", "veetla", "home", "ghar"))
        val WORK: Set<String> = folded(listOf("office", "work"))
        val HERE: Set<String> = folded(listOf("here", "inga"))
        val CURRENT: Set<String> = listOf("my location", "current location", "near me").map { PhoneticFold.fold(it) }.toSet()
        val PICKUP: Set<String> = folded(listOf("pickup", "pick up", "pickup point"))
    }
}
