package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalFactsTest {
    @Test
    fun teachesPlacesInTanglishEnglishAndHindi() {
        assertEquals(FactCommand.Teach("place:home", "Anna Nagar"), PersonalFacts.parseCommand("en veedu Anna Nagar"))
        assertEquals(FactCommand.Teach("place:home", "Anna Nagar"), PersonalFacts.parseCommand("Hey Maya, my home is Anna Nagar."))
        assertEquals(FactCommand.Teach("place:home", "Anna Nagar"), PersonalFacts.parseCommand("en veedu Anna Nagar la irukku"))
        assertEquals(FactCommand.Teach("place:office", "Tidel Park"), PersonalFacts.parseCommand("en office Tidel Park"))
        assertEquals(FactCommand.Teach("place:office", "Tidel Park"), PersonalFacts.parseCommand("my office is at Tidel Park"))
        assertEquals(FactCommand.Teach("place:home", "Velachery"), PersonalFacts.parseCommand("I live in Velachery"))
        assertEquals(FactCommand.Teach("place:home", "Karol Bagh"), PersonalFacts.parseCommand("mera ghar Karol Bagh hai"))
    }

    @Test
    fun teachesPeople() {
        assertEquals(FactCommand.Teach("person:Vikram", "friend"), PersonalFacts.parseCommand("Vikram en friend"))
        assertEquals(FactCommand.Teach("person:Priya", "sister"), PersonalFacts.parseCommand("Priya is my sister"))
        assertNull(PersonalFacts.parseCommand("this is my friend"))
    }

    @Test
    fun teachesAndForgetsContactAliases() {
        assertEquals(FactCommand.Teach("alias:Amma", "Mom New"), PersonalFacts.parseCommand("Amma is saved as Mom New"))
        assertEquals(FactCommand.Teach("alias:Amma", "Mom New"), PersonalFacts.parseCommand("Hey Maya, save Amma as Mom New."))
        assertEquals(FactCommand.Teach("alias:Amma", "Mom New"), PersonalFacts.parseCommand("Amma contact is Mom New"))
        assertEquals(FactCommand.Teach("alias:Amma", "Mom New"), PersonalFacts.parseCommand("Amma's contact name is Mom New"))
        assertEquals(FactCommand.Teach("alias:Amma", "Mom New"), PersonalFacts.parseCommand("Amma-va Mom New-nu save pannu"))
        assertEquals(FactCommand.Teach("alias:Appa", "Daddy Jio"), PersonalFacts.parseCommand("en appa-vai Daddy Jio-nu save panniko"))
        assertEquals(FactCommand.Teach("alias:Best Friend", "Vikram Rao"), PersonalFacts.parseCommand("my best friend is saved as Vikram Rao"))
        assertEquals(FactCommand.Forget("alias:Amma"), PersonalFacts.parseCommand("forget Amma contact"))
        assertEquals(FactCommand.Forget("alias:Amma"), PersonalFacts.parseCommand("Amma alias marandhudu"))
        assertNull(PersonalFacts.parseCommand("save this as Mom New"))
        assertNull(PersonalFacts.parseCommand("Amma contact is where?"))
        assertNull(PersonalFacts.parseCommand("save Amma as 9876543210"))
        assertNull(PersonalFacts.parseCommand("Amma-va call pannu"))
    }

    @Test
    fun aliasPromptBlockMentionedPeopleAndPersistence() {
        val facts = PersonalFacts()
        assertTrue(facts.apply(PersonalFacts.parseCommand("Amma is saved as Mom New")!!))
        assertTrue(facts.apply(PersonalFacts.parseCommand("Vikram en friend")!!))
        val block = facts.promptBlock()!!
        assertTrue(block.contains("- Amma is saved in contacts as \"Mom New\""))
        assertTrue(block.contains("- Vikram: the user's friend"))
        assertEquals(listOf("Mom New"), facts.mentionedPeople("Amma-ku call pannu"))
        assertEquals(listOf("Mom New", "Vikram"), facts.mentionedPeople("call amma and my friend"))
        assertEquals(facts.all(), PersonalFacts.fromJson(facts.toJson()).all())
        assertTrue(PersonalFacts.reply(FactCommand.Teach("alias:Amma", "Mom New"), true).contains("Mom New"))
        assertTrue(facts.apply(FactCommand.Forget("alias:amma")))
        assertFalse(facts.apply(FactCommand.Forget("alias:amma")))
    }

    @Test
    fun ordinaryCommandsAreNotTeaching() {
        listOf(
            "veetukku vazhi kaattu", "en veedu enga irukku", "en veedu-kku vazhi kaattu", "en veedu kku cab book pannu",
            "my home is where the heart is", "en friend-kku call pannu", "office-ku cab book pannu", "Vikram-kku message pannu hi",
        ).forEach { assertNull(it, PersonalFacts.parseCommand(it)) }
    }

    @Test
    fun forgetCommands() {
        assertEquals(FactCommand.Forget("place:home"), PersonalFacts.parseCommand("forget my home"))
        assertEquals(FactCommand.Forget("place:home"), PersonalFacts.parseCommand("en veedu-a marandhudu"))
        assertEquals(FactCommand.Forget("place:office"), PersonalFacts.parseCommand("office address marandhidu"))
        assertEquals(FactCommand.Forget("person:Vikram"), PersonalFacts.parseCommand("forget Vikram"))
        assertEquals(FactCommand.Forget("person:Vikram"), PersonalFacts.parseCommand("Vikram pathi marandhudu"))
        assertEquals(FactCommand.ForgetAll, PersonalFacts.parseCommand("forget everything about me"))
        assertEquals(FactCommand.ForgetAll, PersonalFacts.parseCommand("ellathayum marandhudu"))
        assertNull(PersonalFacts.parseCommand("forget it"))
    }

    @Test
    fun promptBlockForgetAndBounds() {
        val facts = PersonalFacts()
        assertNull(facts.promptBlock())
        listOf("en veedu Anna Nagar", "en office Tidel Park", "Vikram en friend").forEach {
            assertTrue(facts.apply(PersonalFacts.parseCommand(it)!!))
        }
        val block = facts.promptBlock()!!
        assertTrue(block.startsWith("About the user"))
        assertTrue(block.contains("- Home (veedu/veetu/home/house/ghar): Anna Nagar"))
        assertTrue(block.contains("- Office (office/aapis/work): Tidel Park"))
        assertTrue(block.contains("- Vikram: the user's friend"))
        assertEquals(listOf("Vikram"), facts.mentionedPeople("en friend-kku call pannu"))

        val before = facts.fingerprint()
        facts.apply(FactCommand.Teach("place:home", "Velachery"))
        assertTrue(before != facts.fingerprint())
        assertEquals("Velachery", facts.all()["place:home"])
        assertTrue(facts.apply(FactCommand.Forget("person:vikram")))
        assertFalse(facts.apply(FactCommand.Forget("person:vikram")))
        assertEquals(facts.all(), PersonalFacts.fromJson(facts.toJson()).all())

        repeat(PersonalFacts.MAX_FACTS + 5) { facts.apply(FactCommand.Teach("person:P$it", "friend")) }
        assertEquals(PersonalFacts.MAX_FACTS, facts.all().size)
        assertTrue(facts.apply(FactCommand.ForgetAll))
        assertNull(facts.promptBlock())
    }

    @Test
    fun plannerPromptCarriesTheBlock() {
        val prompt = Planner.buildUserPrompt(
            transcript = "veetukku vazhi kaattu",
            english = null,
            foregroundPackage = "com.android.launcher",
            apps = emptyList(),
            contacts = emptyList(),
            about = "About the user (they told Maya; use only when the command refers to it):\n- Home (veedu): Anna Nagar",
        )
        assertTrue(prompt.contains("- Home (veedu): Anna Nagar"))
        assertFalse(Planner.buildUserPrompt("x", null, "", emptyList(), emptyList()).contains("About the user"))
    }
}
