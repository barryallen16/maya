package app.maya.resolve.contacts

import app.maya.contracts.HeaderMatch
import app.maya.contracts.PhoneNumber
import app.maya.resolve.TestBuild
import app.maya.resolve.TestContacts
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactHeaderMatchTest {
    private val amma = TestBuild.contact(1L, "Amma", "+919000000004")
    private val vikram = TestBuild.contact(2L, "Vikram", "+919000000003")
    private val matcher = ContactMatcher(TestContacts(listOf(amma, vikram)))

    @Test
    fun blankHeaderIsBlank() {
        assertEquals(HeaderMatch.BLANK, matcher.matchHeader(amma, "", null))
        assertEquals(HeaderMatch.BLANK, matcher.matchHeader(amma, "   ", null))
        assertEquals(HeaderMatch.BLANK, matcher.matchHeader(amma, "\u200B\u200C\uFEFF", null))
        assertEquals(HeaderMatch.BLANK, matcher.matchHeader(amma, "\n\t", null))
    }

    @Test
    fun sameNameMatches() {
        assertEquals(HeaderMatch.MATCH, matcher.matchHeader(amma, "Amma", null))
        assertEquals(HeaderMatch.MATCH, matcher.matchHeader(amma, "Amma \u2764\uFE0F", null))
    }

    @Test
    fun reverseLookupMatchesAFoldedName() {
        assertEquals(HeaderMatch.MATCH, matcher.matchHeader(amma, "அம்மா", null))
        assertEquals(HeaderMatch.MATCH, matcher.matchHeader(amma, "amma", null))
    }

    @Test
    fun otherNameIsMismatch() {
        assertEquals(HeaderMatch.MISMATCH, matcher.matchHeader(amma, "Vikram", null))
        assertEquals(HeaderMatch.MISMATCH, matcher.matchHeader(amma, "Ravi", null))
        assertEquals(HeaderMatch.MISMATCH, matcher.matchHeader(amma, "house", null))
        assertEquals(HeaderMatch.MISMATCH, matcher.matchHeader(amma, "Sir", null))
    }

    @Test
    fun headerNumberMatchingResolvedNumberIsMatch() {
        assertEquals(
            HeaderMatch.MATCH,
            matcher.matchHeader(amma, "+919000000004", PhoneNumber("+919000000004")),
        )
        assertEquals(
            HeaderMatch.MATCH,
            matcher.matchHeader(amma, "919000000004", PhoneNumber("+919000000004")),
        )
    }

    @Test
    fun headerNumberOfAnotherContactIsMismatch() {
        assertEquals(
            HeaderMatch.MISMATCH,
            matcher.matchHeader(amma, "+919000000003", PhoneNumber("+919000000004")),
        )
    }

    @Test
    fun headerNameWithNumberMatches() {
        assertEquals(
            HeaderMatch.MATCH,
            matcher.matchHeader(amma, "Amma 919000000004", PhoneNumber("+919000000004")),
        )
    }
}
