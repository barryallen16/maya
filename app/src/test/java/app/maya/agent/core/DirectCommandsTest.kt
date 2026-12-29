package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectCommandsTest {
    private val contacts = listOf(
        ContactEntry("Jaya \u2764\uFE0F", "+91 98765 43210"),
        ContactEntry("Aravind", "9123456780"),
        ContactEntry("Aarthi MIT", "9000000001"),
        ContactEntry("S Muthumarilakshmi", "9000000002"),
        ContactEntry("Amma", "9000000003", starred = true),
        ContactEntry("Ravi Kumar Office", "9000000004"),
    )

    private fun best(spoken: String): String? =
        (ContactResolver.resolve(spoken, contacts) as? ContactResolution.Found)?.match?.contact?.name

    @Test
    fun spokenFullNameMatchesSavedShortNameWithEmoji() {
        assertEquals("Jaya \u2764\uFE0F", best("Jayadithya"))
        assertEquals("Jaya \u2764\uFE0F", best("Jayaditya"))
        assertEquals("Jaya \u2764\uFE0F", best("jaya"))
    }

    @Test
    fun doesNotPickUnrelatedContacts() {
        assertNull(best("Vikram"))
        assertEquals("Aravind", best("Arvind"))
    }

    @Test
    fun multiWordNameMatchesLongerSavedName() {
        assertEquals("Ravi Kumar Office", best("Ravi Kumar"))
    }

    @Test
    fun parsesCallCommands() {
        assertEquals(DirectCommand.Call("Jayadithya", false), DirectCommands.parse("Hey Maya, call Jayadithya."))
        assertEquals(DirectCommand.Call("Jaya", false), DirectCommands.parse("call Jaya from my contacts"))
        assertEquals(DirectCommand.Call("Amma", false), DirectCommands.parse("Please make a call to Amma"))
        assertEquals(DirectCommand.Call("Amma", true), DirectCommands.parse("call Amma on WhatsApp"))
    }

    @Test
    fun parsesMessageAndSplitsRecipientFromBody() {
        val cmd = DirectCommands.parse("Send a message to Jaya that I will be late") as DirectCommand.Message
        val (match, body) = DirectCommands.splitRecipientAndBody(cmd.rest, contacts)!!
        assertEquals("Jaya \u2764\uFE0F", match.contact.name)
        assertEquals("I will be late", body)

        val cmd2 = DirectCommands.parse("message Ravi Kumar on WhatsApp saying meeting at 5") as DirectCommand.Message
        val (m2, b2) = DirectCommands.splitRecipientAndBody(cmd2.rest, contacts)!!
        assertEquals("Ravi Kumar Office", m2.contact.name)
        assertEquals("meeting at 5", b2)
    }

    @Test
    fun ignoresNonCallCommands() {
        assertNull(DirectCommands.parse("set a timer for 1 minute"))
        assertNull(DirectCommands.parse("open youtube"))
    }

    @Test
    fun formatsIndianNumbersForWhatsApp() {
        assertEquals("919876543210", DirectCommands.whatsappNumber("+91 98765 43210"))
        assertEquals("919123456780", DirectCommands.whatsappNumber("09123456780"))
        assertTrue(DirectCommands.whatsappNumber("123") == null)
    }
    @Test
    fun samePersonListedPerAccountAndNumberIsOfferedOnce() {
        val book = listOf(
            ContactEntry("Jaya \u2764\uFE0F", "+91 90000 00037", mobile = true),
            ContactEntry("Jaya \u2764\uFE0F", "+91 90000 00016", mobile = true, onWhatsApp = true),
            ContactEntry("Jaya Akka", "9000000071", onWhatsApp = true),
            ContactEntry("Jayachitra V P", "9000000012"),
        )
        val r = ContactResolver.resolve("jaya", book) as ContactResolution.Found
        assertEquals("+91 90000 00016", r.match.contact.number)
        val offered = (listOf(r.match) + r.alternatives).map { it.contact.name }
        assertEquals(offered.distinct(), offered)
        assertEquals("Jaya Akka", offered[1])
    }

    @Test
    fun defaultNumberWinsOverWhatsAppNumber() {
        val book = listOf(
            ContactEntry("Amma", "9000000016", onWhatsApp = true),
            ContactEntry("Amma", "9000000099", primary = true),
        )
        val r = ContactResolver.resolve("amma", book) as ContactResolution.Found
        assertEquals("9000000099", r.match.contact.number)
        assertTrue(r.alternatives.isEmpty())
    }

    @Test
    fun normalizeDropsEmojiAndAccentsButKeepsIndicVowelSigns() {
        assertEquals("jaya", ContactResolver.normalize("Jaya \u2764\uFE0F"))
        assertEquals("jose kumar", ContactResolver.normalize("Jos\u00e9 \uD83D\uDE00 Kumar!!"))
        val tamil = ContactResolver.normalize("\u0B9C\u0BC6\u0BAF\u0BBE")
        assertTrue(tamil, tamil.contains('\u0BC6') && !tamil.contains(' '))
        assertEquals(1.0, ContactResolver.score("\u0B9C\u0BC6\u0BAF\u0BBE", "\u0B9C\u0BC6\u0BAF\u0BBE"), 0.0)
    }

    @Test
    fun resolvingManyPhrasesAgainstALargePhonebookIsFast() {
        val book = (0 until 3000).map { ContactEntry("Person$it Surname${it % 97}", "9${it.toString().padStart(9, '0')}") } +
            ContactEntry("Jaya \u2764\uFE0F", "9000000016")
        ContactResolver.resolve("warm up", book)
        val start = System.nanoTime()
        repeat(40) { ContactResolver.resolve("jayadithya", book) }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("40 resolves took ${ms}ms", ms < 2_000)
        assertEquals("Jaya \u2764\uFE0F", (ContactResolver.resolve("jayadithya", book) as ContactResolution.Found).match.contact.name)
    }
    @Test
    fun parsesTanglishAndHinglishCalls() {
        assertEquals(DirectCommand.Call("Jaya", false), DirectCommands.parse("Jaya-kku call pannu"))
        assertEquals(DirectCommand.Call("jaya", false), DirectCommands.parse("jayakku oru call podu"))
        assertEquals(DirectCommand.Call("Amma", false), DirectCommands.parse("Amma kitta phone pannu"))
        assertEquals(DirectCommand.Call("Jaya", false), DirectCommands.parse("Jaya ko call karo"))
        assertEquals(DirectCommand.Call("Vikram", false), DirectCommands.parse("Vikram call pannu"))
        assertEquals(DirectCommand.Call("Jaya", true), DirectCommands.parse("Jaya-kku whatsapp call pannu"))
        assertEquals(DirectCommand.Call("amma", false), DirectCommands.parse("Maya, ammakku call pannunga please."))
        assertEquals("Jaya \u2764\uFE0F", best((DirectCommands.parse("Jayadithyakku call pannu") as DirectCommand.Call).name))
    }

    @Test
    fun tanglishMessagesAreNotCalls() {
        assertTrue(DirectCommands.parse("Jaya-kku message pannu naan late") !is DirectCommand.Call)
        assertNull(DirectCommands.parse("call pannalama"))
        assertNull(DirectCommands.parse("youtube la songs podu"))
    }
    @Test
    fun detectsCommandsThatStopPartway() {
        listOf("send a message to Vikram saying", "Vikram-kku message pannu", "Jaya kitta sollu", "call",
            "message Amma that", "Hey Maya, Vikram ko message karo ki").forEach { assertTrue(it, DirectCommands.looksUnfinished(it)) }
        listOf("Jaya-kku call pannu", "naan late-aa varen nu Jaya-kku anuppu", "set a timer for 5 minutes",
            "youtube la anirudh songs podu", "send a message to Vikram saying I will be late")
            .forEach { assertTrue(it, !DirectCommands.looksUnfinished(it)) }
    }

    @Test
    fun parsesTamilScriptCallsFromCodemixTranscripts() {
        assertEquals(DirectCommand.Call("Jaya", false), DirectCommands.parse("Jaya-க்கு call பண்ணு"))
        assertEquals(DirectCommand.Call("Amma", false), DirectCommands.parse("Amma கிட்ட போன் பண்ணு"))
        assertEquals(DirectCommand.Call("Vikram", false), DirectCommands.parse("Vikram-க்கு ஒரு கால் போடு"))
        assertTrue(DirectCommands.looksUnfinished("Vikram-க்கு message பண்ணு"))
        assertTrue(!DirectCommands.looksUnfinished("Jaya-க்கு call பண்ணு"))
    }

    @Test
    fun tiedContactScoresAreAmbiguous() {
        val book = listOf(
            ContactEntry("Ravi Kumar", "9000000010", starred = true),
            ContactEntry("Ravi Sharma", "9000000011"),
        )
        val r = ContactResolver.resolve("ravi", book)
        assertTrue(r is ContactResolution.Ambiguous)
        val candidates = (r as ContactResolution.Ambiguous).candidates.map { it.contact.name }
        assertEquals(listOf("Ravi Kumar", "Ravi Sharma"), candidates)
        assertNull(DirectCommands.splitRecipientAndBody("ravi that I am late", book))
        assertEquals(2, Planner.contactCandidates(listOf("call ravi"), book).size)
    }
}
