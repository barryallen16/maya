package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactMatcherTest {
    @Test
    fun correctsPhoneticAndMinorSpellingErrorsWhileKeepingSuffixes() {
        val contacts = listOf("Vikram", "Karthik", "Surya", "Amma", "Sai Krishna")

        val r1 = ContactMatcher.match("send vikkram-ku saaptiya-nu message anuppu", contacts)
        assertEquals("send Vikram-ku saaptiya-nu message anuppu", r1.correctedText)
        assertEquals(listOf("Vikram"), r1.matchedNames)

        val r2 = ContactMatcher.match("call karthick", contacts)
        assertEquals("call Karthik", r2.correctedText)
        assertEquals(listOf("Karthik"), r2.matchedNames)

        val r3 = ContactMatcher.match("sooriya ku message anuppu", contacts)
        assertEquals("Surya ku message anuppu", r3.correctedText)
        assertEquals(listOf("Surya"), r3.matchedNames)

        val r4 = ContactMatcher.match("message sai krishna-ku hi", contacts)
        assertEquals("message Sai Krishna-ku hi", r4.correctedText)
        assertEquals(listOf("Sai Krishna"), r4.matchedNames)

        val r5 = ContactMatcher.match("vikkramku hi sollu", contacts)
        assertEquals("Vikramku hi sollu", r5.correctedText)
        assertEquals(listOf("Vikram"), r5.matchedNames)
    }

    @Test
    fun skipsStopWordsAndAmbiguousMatches() {
        val contacts = listOf("Kala", "Sena", "Pravin", "Praveen", "Aravind")

        val stop = ContactMatcher.match("call open send message whatsapp", contacts)
        assertEquals("call open send message whatsapp", stop.correctedText)
        assertTrue(stop.matchedNames.isEmpty())

        val ambiguous = ContactMatcher.match("message praven hi", contacts)
        assertEquals("message praven hi", ambiguous.correctedText)
        assertTrue(ambiguous.matchedNames.isEmpty())

        val edit1 = ContactMatcher.match("message aravint hi", contacts)
        assertEquals("message Aravind hi", edit1.correctedText)
        assertEquals(listOf("Aravind"), edit1.matchedNames)
    }

    @Test
    fun matchesExactCaseInsensitivelyWithoutRewritingOtherWords() {
        val contacts = listOf("Amma", "Ravi")
        val res = ContactMatcher.match("amma-ku naalaikku varen-nu anuppu", contacts)
        assertEquals("Amma-ku naalaikku varen-nu anuppu", res.correctedText)
        assertEquals(listOf("Amma"), res.matchedNames)
    }

    @Test
    fun rejectsTamilWordFalsePositivesFromLargePhonebook() {
        val contacts = listOf("Appa", "Diva", "Pandiyamma\uD83D\uDC9E")
        assertTrue(ContactMatcher.match("YouTube open panni ennenna video ippa irukkunnu sollu.", contacts).matchedNames.isEmpty())
        assertTrue(ContactMatcher.match("Message panni verifying check pandradha appadinnu sollittu.", contacts).matchedNames.isEmpty())
        assertTrue(ContactMatcher.match("wifi-ku vandhu Diya", contacts).matchedNames.isEmpty())
    }

    @Test
    fun reusesPrebuiltIndexWithIdenticalResults() {
        val index = ContactMatcher.buildIndex(listOf("Vikram", "Naga", "Sai Krishna"))
        val res = ContactMatcher.match("vikkram-ku hi sollu", index)
        assertEquals("Vikram-ku hi sollu", res.correctedText)
        assertEquals(listOf("Vikram"), res.matchedNames)
    }

    @Test
    fun normalizesAndDeduplicatesWhatsAppNumbersWithoutGuessingAmbiguousOnes() {
        assertEquals("919876543210", ContactMatcher.normalizeWhatsAppNumber("98765 43210"))
        assertEquals("919876543210", ContactMatcher.normalizeWhatsAppNumber("09876543210"))
        assertEquals("14155550123", ContactMatcher.normalizeWhatsAppNumber("+1 (415) 555-0123"))
        assertEquals(null, ContactMatcher.normalizeWhatsAppNumber("12345"))

        val mergedRows = listOf(
            ContactPhoneRow("Vikram", "9876543210", onWhatsApp = false, mobile = true),
            ContactPhoneRow("Vikram", "+91 98765 43210", onWhatsApp = true, mobile = true),
            ContactPhoneRow("Vikram", "9123456789", onWhatsApp = false, mobile = true),
            ContactPhoneRow("Naga", "9999988888", onWhatsApp = true, primary = true),
        )
        assertEquals("919876543210", ContactMatcher.pickBestWhatsAppNumber("vikram", mergedRows))

        val ambiguous = listOf(
            ContactPhoneRow("Vikram", "9876543210", onWhatsApp = true),
            ContactPhoneRow("Vikram", "9123456789", onWhatsApp = true),
        )
        assertEquals(null, ContactMatcher.pickBestWhatsAppNumber("Vikram", ambiguous))

        val sameNameDifferentPeople = listOf(
            ContactPhoneRow("Vikram", "9876543210", contactId = 1L, onWhatsApp = true, primary = true),
            ContactPhoneRow("Vikram", "9123456789", contactId = 2L, onWhatsApp = false),
        )
        assertEquals(null, ContactMatcher.pickBestWhatsAppNumber("Vikram", sameNameDifferentPeople))

        val differentCountrySameTail = listOf(
            ContactPhoneRow("Vikram", "+14155550123", onWhatsApp = false),
            ContactPhoneRow("Vikram", "+914155550123", onWhatsApp = false),
        )
        assertEquals(null, ContactMatcher.pickBestWhatsAppNumber("Vikram", differentCountrySameTail))
    }

    @Test
    fun stripsCodemixIndicSuffixesForMatching() {
        val contacts = listOf("Vikram", "Arun", "Priya")

        val tamilExact = ContactMatcher.match("Vikram-க்கு message அனுப்பு", contacts)
        assertEquals("Vikram-க்கு message அனுப்பு", tamilExact.correctedText)
        assertEquals(listOf("Vikram"), tamilExact.matchedNames)

        val tamilLower = ContactMatcher.match("vikram-க்கு message அனுப்பு", contacts)
        assertEquals("Vikram-க்கு message அனுப்பு", tamilLower.correctedText)
        assertEquals(listOf("Vikram"), tamilLower.matchedNames)

        val hindiExact = ContactMatcher.match("Vikram-को message भेजो", contacts)
        assertEquals("Vikram-को message भेजो", hindiExact.correctedText)
        assertEquals(listOf("Vikram"), hindiExact.matchedNames)

        val teluguLower = ContactMatcher.match("vikram-కు message పంపు", contacts)
        assertEquals("Vikram-కు message పంపు", teluguLower.correctedText)
        assertEquals(listOf("Vikram"), teluguLower.matchedNames)

        val arunTamil = ContactMatcher.match("Arun-க்கு hi", contacts)
        assertEquals("Arun-க்கு hi", arunTamil.correctedText)
        assertEquals(listOf("Arun"), arunTamil.matchedNames)

        val priyaHindi = ContactMatcher.match("Priya-को hi", contacts)
        assertEquals("Priya-को hi", priyaHindi.correctedText)
        assertEquals(listOf("Priya"), priyaHindi.matchedNames)
    }
}
