package app.maya.resolve

import app.maya.contracts.Arg
import app.maya.contracts.ContactRef
import app.maya.contracts.HeaderMatch
import app.maya.contracts.IntentId
import app.maya.contracts.PhoneNumber
import app.maya.contracts.PlaceRef
import app.maya.contracts.Provenance
import app.maya.contracts.Resolution
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TimeSpec
import app.maya.contracts.TurnId
import app.maya.contracts.Value
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultEntityResolverTest {
    private val amma: ContactRef = TestBuild.contact(1L, "Amma", "+919000000004")
    private val appa: ContactRef = TestBuild.contact(2L, "Appa", "+919000000005")
    private val contactPort = TestContacts(listOf(amma, appa))
    private val packages = TestPackages(listOf(app.maya.contracts.AppRef("com.google.android.youtube", "YouTube", null)))
    private val resolver = DefaultEntityResolver(contactPort, packages, TestPrefs())

    private fun resolve(
        intent: IntentId,
        text: String,
        spans: Map<Slot, Span>,
        namedEntities: Map<Slot, String> = emptyMap(),
    ): Resolution {
        val u = TestBuild.utterance(text)
        val li = TestBuild.label(intent, spans, namedEntities, text)
        return resolver.resolve(li, u, TestBuild.dialogue(), TestTurn.ctx())
    }

    @Test
    fun recipientResolvesToTheContact() {
        val text = "call Amma"
        val r = resolve(IntentId.CALL, text, mapOf(Slot.RECIPIENT to TestBuild.spanOf(text, "Amma")))
        val arg = (r as Resolution.Resolved).ri.args[Slot.RECIPIENT]!!
        assertEquals(Value.Contact(amma), arg.value)
        assertEquals(Provenance.FromSpan(Span(5, 9)), arg.prov)
    }

    @Test
    fun digitsInTheRecipientSpanResolveToANumber() {
        val text = "call +919000000014"
        val r = resolve(IntentId.CALL, text, mapOf(Slot.RECIPIENT to TestBuild.spanOf(text, "+919000000014")))
        val arg = (r as Resolution.Resolved).ri.args[Slot.RECIPIENT]!!
        assertEquals(Value.Number(PhoneNumber("+919000000014")), arg.value)
    }

    @Test
    fun missingRequiredSlotIsMissing() {
        val r = resolve(IntentId.ALARM_SET, "alarm vai", emptyMap())
        val m = r as Resolution.Missing
        assertEquals(Slot.TIME, m.slot)
        assertEquals(IntentId.ALARM_SET, m.label.intent)
    }

    @Test
    fun unknownRecipientIsNotFoundWithTheHeardSpan() {
        val text = "call banana"
        val span = TestBuild.spanOf(text, "banana")
        val r = resolve(IntentId.CALL, text, mapOf(Slot.RECIPIENT to span))
        assertEquals(span, (r as Resolution.NotFound).heard)
        assertEquals(Slot.RECIPIENT, r.slot)
    }

    @Test
    fun tieIsAmbiguous() {
        val twinA = TestBuild.contact(10L, "Synthetic Twin", "+919000000010")
        val twinB = TestBuild.contact(11L, "Synthetic Twin", "+919000000011")
        val port = TestContacts(listOf(twinA, twinB))
        val r0 = DefaultEntityResolver(port, packages, TestPrefs())
        val text = "call Synthetic Twin"
        val r = r0.resolve(
            TestBuild.label(IntentId.CALL, mapOf(Slot.RECIPIENT to TestBuild.spanOf(text, "Synthetic Twin"))),
            TestBuild.utterance(text),
            TestBuild.dialogue(),
            TestTurn.ctx(),
        )
        val ambiguous = r as Resolution.Ambiguous
        assertEquals(Slot.RECIPIENT, ambiguous.slot)
        assertTrue(ambiguous.candidates.size <= 3)
    }

    @Test
    fun appSpanResolvesThroughThePackageInventory() {
        val text = "open YouTube"
        val r = resolve(IntentId.OPEN_APP, text, mapOf(Slot.APP to TestBuild.spanOf(text, "YouTube")))
        val arg = (r as Resolution.Resolved).ri.args[Slot.APP]!!
        assertEquals("com.google.android.youtube", (arg.value as Value.App).ref.pkg)
    }

    @Test
    fun uninstalledAppIsNotInstalledNeverASubstitute() {
        val text = "open Zomato"
        val r = resolve(IntentId.OPEN_APP, text, mapOf(Slot.APP to TestBuild.spanOf(text, "Zomato")))
        val ni = r as Resolution.NotInstalled
        assertEquals("zomato", ni.appName)
    }

    @Test
    fun placeVeetlaIsSavedHome() {
        val text = "navigate to veetla"
        val r = resolve(IntentId.NAV_ETA, text, mapOf(Slot.PLACE_TO to TestBuild.spanOf(text, "veetla")))
        val arg = (r as Resolution.Resolved).ri.args[Slot.PLACE_TO]!!
        assertEquals(Value.Place(PlaceRef.SavedHome), arg.value)
        assertFalse((r as Resolution.Resolved).ri.needsGps)
    }

    @Test
    fun placeHereSetsNeedsGps() {
        val text = "navigate from here"
        val r = resolve(IntentId.NAV_ETA, text, mapOf(
            Slot.PLACE_TO to TestBuild.spanOf(text, "here"),
        ))
        val e = r as Resolution.Resolved
        assertEquals(Value.Place(PlaceRef.CurrentLocation), e.ri.args[Slot.PLACE_TO]!!.value)
        assertTrue(e.ri.needsGps)
    }

    @Test
    fun namedPlaceNeverBecomesAContactAndNeedsNoGps() {
        val text = "navigate to Amma"
        val r = resolve(IntentId.NAV_ETA, text, mapOf(Slot.PLACE_TO to TestBuild.spanOf(text, "Amma")))
        val e = r as Resolution.Resolved
        assertEquals(Value.Place(PlaceRef.Named("Amma")), e.ri.args[Slot.PLACE_TO]!!.value)
        assertFalse(e.ri.needsGps)
    }

    @Test
    fun timeSpanResolvesToClockTime() {
        val text = "alarm set 7 pm"
        val r = resolve(IntentId.ALARM_SET, text, mapOf(Slot.TIME to TestBuild.spanOf(text, "7 pm")))
        val arg = (r as Resolution.Resolved).ri.args[Slot.TIME]!!
        assertEquals(Value.Time(TimeSpec.AtClock(19, 0, 0, emptySet())), arg.value)
    }

    @Test
    fun unparseableTimeIsNotFound() {
        val text = "alarm set banana"
        val span = TestBuild.spanOf(text, "banana")
        val r = resolve(IntentId.ALARM_SET, text, mapOf(Slot.TIME to span))
        assertEquals(span, (r as Resolution.NotFound).heard)
    }

    @Test
    fun durationResolvesToInDuration() {
        val text = "timer set ara mani"
        val r = resolve(IntentId.TIMER_SET, text, mapOf(Slot.DURATION to TestBuild.spanOf(text, "ara mani")))
        val arg = (r as Resolution.Resolved).ri.args[Slot.DURATION]!!
        assertEquals(Value.Time(TimeSpec.InDuration(1_800_000L)), arg.value)
    }

    @Test
    fun contentIsVerbatimText() {
        val text = "message Amma hello"
        val r = resolve(IntentId.MESSAGE_SEND, text, mapOf(
            Slot.RECIPIENT to TestBuild.spanOf(text, "Amma"),
            Slot.CONTENT to TestBuild.spanOf(text, "hello"),
        ))
        val e = (r as Resolution.Resolved).ri
        assertEquals(Value.Text("hello"), e.args[Slot.CONTENT]!!.value)
        assertEquals(Value.Contact(amma), e.args[Slot.RECIPIENT]!!.value)
    }

    @Test
    fun dialogueFilledSlotCountsAsPresent() {
        val filled = mapOf(
            Slot.TIME to Arg(Value.Time(TimeSpec.AtClock(7, 0, 0, emptySet())), Provenance.FromDialogue(TurnId(1), Slot.TIME)),
        )
        val u = TestBuild.utterance("alarm set")
        val li = TestBuild.label(IntentId.ALARM_SET, emptyMap())
        val d = TestBuild.dialogue().copy(filled = filled)
        val r = resolver.resolve(li, u, d, TestTurn.ctx()) as Resolution.Resolved
        assertEquals(filled[Slot.TIME], r.ri.args[Slot.TIME])
    }

    @Test
    fun matchHeaderDelegatesToTheContactMatcher() {
        assertEquals(HeaderMatch.MATCH, resolver.matchHeader(amma, "Amma", null))
        assertEquals(HeaderMatch.BLANK, resolver.matchHeader(amma, " ", null))
        assertEquals(HeaderMatch.MISMATCH, resolver.matchHeader(amma, "Appa", null))
    }
}
