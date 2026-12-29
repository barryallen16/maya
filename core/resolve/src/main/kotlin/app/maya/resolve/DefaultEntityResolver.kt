package app.maya.resolve

import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.Arg
import app.maya.contracts.ContactRef
import app.maya.contracts.ContactsPort
import app.maya.contracts.DialogueState
import app.maya.contracts.EntityResolver
import app.maya.contracts.HeaderMatch
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.PackagesPort
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Provenance
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TimeSpec
import app.maya.contracts.TurnCtx
import app.maya.contracts.Utterance
import app.maya.contracts.Value
import app.maya.resolve.apps.AppMatch
import app.maya.resolve.apps.AppResolver
import app.maya.resolve.contacts.ContactMatch
import app.maya.resolve.contacts.ContactMatcher
import app.maya.resolve.misc.PhoneNumbers
import app.maya.resolve.misc.PlaceMatch
import app.maya.resolve.misc.TimeMatch
import app.maya.resolve.misc.TimePlaceResolver

/**
 * Default [EntityResolver] of base design §4.4. Dispatches per intent/slot: contacts for RECIPIENT,
 * apps for APP, places for PLACE_FROM/PLACE_TO, time and duration for TIME/DURATION, numbers for
 * NUMBER, and verbatim text for every other span slot. Success yields [Resolution.Resolved] with a
 * [ResolvedIntent]; otherwise [Resolution.Ambiguous], [Resolution.Missing], [Resolution.NotFound] or
 * [Resolution.NotInstalled]. `needsGps` is true only when a place resolved to
 * [app.maya.contracts.PlaceRef.CurrentLocation].
 */
class DefaultEntityResolver(
    contacts: ContactsPort,
    packages: PackagesPort,
    private val prefs: AccountPrefsPort,
) : EntityResolver {
    private val contactMatcher = ContactMatcher(contacts)
    private val appResolver = AppResolver(packages) { prefs.get().whatsappAccount }
    private val timePlace = TimePlaceResolver { prefs.get() }

    override fun matchHeader(
        expected: ContactRef,
        headerText: String,
        resolvedNumber: PhoneNumber?,
    ): HeaderMatch = contactMatcher.matchHeader(expected, headerText, resolvedNumber)

    override fun resolve(li: LabelledIntent, u: Utterance, d: DialogueState, ctx: TurnCtx): Resolution {
        val text = u.text
        val args = LinkedHashMap<Slot, Arg>(d.filled)
        var needsGps = false
        for (slot in RESOLVED_SLOTS) {
            val span = li.spans[slot]?.takeIf { !it.isEmpty && it.inRange(text.length) }
            if (slot == Slot.APP) {
                resolveApp(li, span, text, args)?.let { return it }
                continue
            }
            if (span == null) continue
            val heard = span.substringOf(text)
            when (slot) {
                Slot.RECIPIENT -> when (val m = contactMatcher.match(heard)) {
                    is ContactMatch.Resolved -> args[slot] = Arg(Value.Contact(m.contact), Provenance.FromSpan(span))
                    is ContactMatch.Number -> args[slot] = Arg(Value.Number(m.number), Provenance.FromSpan(span))
                    is ContactMatch.Ambiguous -> return Resolution.Ambiguous(li, slot, m.candidates)
                    ContactMatch.NotFound -> return Resolution.NotFound(li, slot, span)
                }
                Slot.PLACE_FROM, Slot.PLACE_TO -> {
                    val m: PlaceMatch = timePlace.resolvePlace(heard, slot == Slot.PLACE_FROM)
                    needsGps = needsGps || m.needsGps
                    args[slot] = Arg(Value.Place(m.place), Provenance.FromSpan(span))
                }
                Slot.TIME -> when (val t = timePlace.resolveTime(heard, ctx.clock.nowMs())) {
                    is TimeMatch.AtClock -> args[slot] = Arg(Value.Time(t.spec), Provenance.FromSpan(span))
                    is TimeMatch.Duration -> args[slot] = Arg(Value.Time(TimeSpec.InDuration(t.ms)), Provenance.FromSpan(span))
                    TimeMatch.NotFound -> return Resolution.NotFound(li, slot, span)
                }
                Slot.DURATION -> {
                    val duration = timePlace.resolveDuration(heard)
                        ?: return Resolution.NotFound(li, slot, span)
                    args[slot] = Arg(Value.Time(duration), Provenance.FromSpan(span))
                }
                Slot.NUMBER -> {
                    val number = PhoneNumbers.toE164(heard) ?: return Resolution.NotFound(li, slot, span)
                    args[slot] = Arg(Value.Number(number), Provenance.FromSpan(span))
                }
                else -> args[slot] = Arg(Value.Text(heard), Provenance.FromSpan(span))
            }
        }
        for ((slot, span) in li.spans) {
            if (slot in RESOLVED_SLOTS) continue
            if (span.isEmpty || !span.inRange(text.length)) continue
            args[slot] = Arg(Value.Text(span.substringOf(text)), Provenance.FromSpan(span))
        }
        for (group in REQUIRED[li.intent].orEmpty()) {
            if (group.none { it in args }) return Resolution.Missing(li, group.first())
        }
        return Resolution.Resolved(ResolvedIntent(li.intent, args, li, needsGps))
    }

    /** Resolves the APP slot from its span (or `namedEntities`); null when resolved into [args]. */
    private fun resolveApp(
        li: LabelledIntent,
        span: Span?,
        text: String,
        args: MutableMap<Slot, Arg>,
    ): Resolution? {
        val query = span?.substringOf(text) ?: li.namedEntities[Slot.APP] ?: return null
        val prov = Provenance.FromSpan(span ?: li.spans.entries.firstOrNull { it.key != Slot.CONTENT }?.value ?: Span(0, 0))
        return when (val m = appResolver.resolve(query)) {
            is AppMatch.Resolved -> {
                args[Slot.APP] = Arg(Value.App(m.app), prov)
                null
            }
            is AppMatch.WebLink -> {
                args[Slot.APP] = Arg(Value.App(m.app), prov)
                null
            }
            is AppMatch.Ambiguous -> Resolution.Ambiguous(li, Slot.APP, m.candidates)
            is AppMatch.NotFound -> Resolution.NotInstalled(li, m.appName)
        }
    }

    private companion object {
        /** Slots the resolver maps to typed values, in deterministic precedence order. */
        val RESOLVED_SLOTS: List<Slot> = listOf(
            Slot.RECIPIENT, Slot.APP, Slot.PLACE_FROM, Slot.PLACE_TO, Slot.TIME, Slot.DURATION, Slot.NUMBER,
        )

        /**
         * Required slot groups per intent, mirroring `policy/capabilities.json` for the intents whose
         * slots the resolver resolves (any-of per group, AND of groups). Base design §4.5, §4.4.
         */
        val REQUIRED: Map<IntentId, List<Set<Slot>>> = mapOf(
            IntentId.CALL to listOf(setOf(Slot.RECIPIENT, Slot.NUMBER)),
            IntentId.WHATSAPP_CALL to listOf(setOf(Slot.RECIPIENT)),
            IntentId.MESSAGE_SEND to listOf(setOf(Slot.RECIPIENT, Slot.NUMBER), setOf(Slot.CONTENT)),
            IntentId.MESSAGE_REPLY to listOf(setOf(Slot.CONTENT)),
            IntentId.ALARM_SET to listOf(setOf(Slot.TIME)),
            IntentId.TIMER_SET to listOf(setOf(Slot.DURATION)),
            IntentId.REMINDER_SET to listOf(setOf(Slot.TIME, Slot.DURATION), setOf(Slot.REMINDER_TEXT)),
            IntentId.ALARM_CANCEL to listOf(setOf(Slot.TIME)),
            IntentId.OPEN_APP to listOf(setOf(Slot.APP)),
            IntentId.CLOSE_APP to listOf(setOf(Slot.APP)),
            IntentId.MEDIA_PLAY_QUERY to listOf(setOf(Slot.QUERY)),
            IntentId.NAV_ETA to listOf(setOf(Slot.PLACE_TO)),
            IntentId.NAV_DIRECTIONS to listOf(setOf(Slot.PLACE_TO)),
            IntentId.NAV_HOME to listOf(setOf(Slot.PLACE_TO)),
            IntentId.RIDE_FARES to listOf(setOf(Slot.PLACE_TO)),
            IntentId.RIDE_BOOK to listOf(setOf(Slot.RIDE_CATEGORY)),
            IntentId.SETTINGS_PAGE to listOf(setOf(Slot.PAGE)),
            IntentId.TASKS_CHECK to listOf(setOf(Slot.TASK_ITEM)),
            IntentId.TEACH to listOf(setOf(Slot.FACT)),
            IntentId.FORGET_FACT to listOf(setOf(Slot.FACT)),
            IntentId.SCREEN_TAP_NUMBER to listOf(setOf(Slot.CHOICE)),
            IntentId.VOLUME to listOf(setOf(Slot.DIRECTION, Slot.LEVEL)),
            IntentId.TORCH to listOf(setOf(Slot.DIRECTION)),
            IntentId.CALL_SPEAKER to listOf(setOf(Slot.DIRECTION)),
        )
    }
}
