package app.maya.resolve.contacts

import app.maya.contracts.PhoneNumber
import app.maya.resolve.TestBuild
import app.maya.resolve.TestContacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactMatcherTest {
    private fun matcher(vararg contacts: app.maya.contracts.ContactRef) = ContactMatcher(TestContacts(contacts.toList()))

    private val amma = TestBuild.contact(1L, "Amma", "+919000000004")
    private val appa = TestBuild.contact(2L, "Appa", "+919000000005")
    private val jaya = TestBuild.contact(3L, "Jaya \u2764\uFE0F", "+919000000001")
    private val jayaAkka = TestBuild.contact(4L, "Jaya Akka", "+919000000002")
    private val vikram = TestBuild.contact(5L, "Vikram", "+919000000003")

    @Test
    fun exactNameResolves() {
        val m = matcher(amma, appa, vikram).match("Vikram")
        assertTrue(m is ContactMatch.Resolved)
        assertEquals(vikram, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun relationAliasesResolveToAmmaAndAppa() {
        for (spoken in listOf("mom", "mummy", "amma", "அம்மா", "माँ")) {
            val m = matcher(amma, appa).match(spoken)
            assertEquals("$spoken should resolve to Amma", amma, (m as ContactMatch.Resolved).contact)
        }
        for (spoken in listOf("dad", "appa", "அப்பா", "पापा")) {
            val m = matcher(amma, appa).match(spoken)
            assertEquals("$spoken should resolve to Appa", appa, (m as ContactMatch.Resolved).contact)
        }
    }

    @Test
    fun honorificsAndEmojiAreStrippedFromTheSpan() {
        val m = matcher(vikram).match("Vikram sir")
        assertEquals(vikram, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun duplicateNamesTieToAmbiguous() {
        val twinA = TestBuild.contact(10L, "Synthetic Twin", "+919000000010")
        val twinB = TestBuild.contact(11L, "Synthetic Twin", "+919000000011")
        val m = matcher(twinA, twinB).match("Synthetic Twin")
        assertTrue(m is ContactMatch.Ambiguous)
        val candidates = (m as ContactMatch.Ambiguous).candidates
        assertEquals(2, candidates.size)
        assertEquals(1f, candidates[0].score)
        assertTrue(candidates[0].spokenLabel != candidates[1].spokenLabel)
    }

    @Test
    fun exactMatchBeatsPartialNameAtTheGapBoundary() {
        // "jay" (100) vs "jay ak" (90) → gap 0.10 exactly → Resolved.
        val m = matcher(jaya, jayaAkka).match("jaya")
        assertEquals(jaya, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun fullNameResolvesOverPrefixAtTheGapBoundary() {
        val m = matcher(jaya, jayaAkka).match("jaya akka")
        assertEquals(jayaAkka, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun equalScoresBelowGapAsk() {
        val twin = TestBuild.contact(12L, "Jaya Amma", "+919000000012")
        val m = matcher(jayaAkka, twin).match("jaya")
        assertTrue(m is ContactMatch.Ambiguous)
        assertEquals(2, (m as ContactMatch.Ambiguous).candidates.size)
    }

    @Test
    fun editDistanceOnTheFoldResolvesMisspellings() {
        val narayanan = TestBuild.contact(6L, "Lakshmi Narayanan", "+919000000012")
        val m = matcher(narayanan).match("narayanam")
        assertEquals(narayanan, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun singleCharacterMisspellingAtTheExactThresholdResolves() {
        // "vickram" vs "vikram": 1 edit over 7 chars → 6/7 = 0.85 exactly → Resolved.
        val m = matcher(vikram).match("vickram")
        assertEquals(0.85f, (m as ContactMatch.Resolved).score)
    }

    @Test
    fun denylistTokensNeverMatchAContact() {
        val ravi = TestBuild.contact(7L, "Ravi Kumar Office", "+914400000007")
        val m = matcher(ravi, amma)
        assertTrue(m.match("veetla") is ContactMatch.NotFound)
        assertTrue(m.match("veetla paaru") is ContactMatch.NotFound)
        assertTrue(m.match("okay") is ContactMatch.NotFound)
        assertTrue(m.match("appadiye") is ContactMatch.NotFound)
        assertTrue(m.match("center") is ContactMatch.NotFound)
        assertTrue(m.match("back") is ContactMatch.NotFound)
        assertTrue(m.match("house") is ContactMatch.NotFound)
    }

    @Test
    fun denylistedWordsAreDroppedButTheNameStillMatches() {
        val m = matcher(vikram).match("vikram paaru")
        assertEquals(vikram, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun caseSuffixAfterTheNameStillMatches() {
        val m = matcher(jaya).match("jaya-kku")
        assertEquals(jaya, (m as ContactMatch.Resolved).contact)
    }

    @Test
    fun rawNumberInTheSpanBecomesAnE164Value() {
        val m = matcher(amma).match("+919000000014")
        assertEquals(PhoneNumber("+919000000014"), (m as ContactMatch.Number).number)
        val local = matcher(amma).match("919000000014")
        assertEquals(PhoneNumber("+919000000014"), (local as ContactMatch.Number).number)
    }

    @Test
    fun nothingNearTheThresholdIsNotFound() {
        assertTrue(matcher(amma, appa, vikram, jaya).match("banana") is ContactMatch.NotFound)
        assertTrue(matcher(amma).match("   ") is ContactMatch.NotFound)
    }

    @Test
    fun ambiguousReturnsAtMostThreeCandidates() {
        val numbers = listOf(
            "+919000000001",
            "+919000000002",
            "+919000000003",
            "+919000000004",
            "+919000000005",
        )
        val twins = numbers.mapIndexed { i, n -> TestBuild.contact(101L + i, "Synthetic Twin", n) }
        val m = matcher(*twins.toTypedArray()).match("Synthetic Twin")
        assertTrue(m is ContactMatch.Ambiguous)
        assertEquals(3, (m as ContactMatch.Ambiguous).candidates.size)
    }

    @Test
    fun indexRefreshesWhenContactsChange() {
        val port = TestContacts(listOf(amma))
        val m = ContactMatcher(port)
        assertEquals(amma, (m.match("amma") as ContactMatch.Resolved).contact)
        port.contacts = listOf(appa, TestBuild.contact(9L, "Amma", "+919000000009"))
        val refreshed = m.match("appa")
        assertEquals("Appa", (refreshed as ContactMatch.Resolved).contact.displayName)
    }
}
