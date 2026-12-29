package app.maya.memory.facts

import app.maya.memory.Tests.FakeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalFactsTest {
    private val store = FakeStore()

    @Test
    fun teachesUpToTwentyFacts() {
        val facts = PersonalFacts(store)
        for (i in 0 until PersonalFacts.MAX_FACTS) {
            val outcome = facts.teach("fact number $i")
            assertTrue(outcome is FactsOutcome.Applied)
        }
        assertEquals(20, facts.facts().size)
    }

    @Test
    fun rejectsOverflowInsteadOfSilentlyDropping() {
        val facts = PersonalFacts(store)
        for (i in 0 until PersonalFacts.MAX_FACTS) facts.teach("fact number $i")
        val outcome = facts.teach("fact number 20")
        assertEquals(FactsOutcome.Rejected(FactsOutcome.Reason.TOO_MANY), outcome)
        assertEquals(20, facts.facts().size)
    }

    @Test
    fun rejectsAFactOverSixtyCharacters() {
        val facts = PersonalFacts(store)
        val outcome = facts.teach("x".repeat(61))
        assertEquals(FactsOutcome.Rejected(FactsOutcome.Reason.TOO_LONG), outcome)
        assertTrue(facts.teach("x".repeat(60)) is FactsOutcome.Applied)
    }

    @Test
    fun forgetsByValueAndByIndex() {
        val facts = PersonalFacts(store)
        facts.teach("my brother is Ravi")
        facts.teach("I like idli")
        assertEquals(listOf("my brother is Ravi", "I like idli"), facts.facts())
        assertTrue(facts.forget("my brother is Ravi") is FactsOutcome.Applied)
        assertEquals(listOf("I like idli"), facts.facts())
        assertTrue(facts.forget(0) is FactsOutcome.Applied)
        assertEquals(emptyList<String>(), facts.facts())
    }

    @Test
    fun prefixIsTheFactsOnlyWithNoExtraPersonalData() {
        val facts = PersonalFacts(store)
        facts.teach("my brother is Ravi")
        assertEquals(listOf("my brother is Ravi"), facts.prefix())
    }

    @Test
    fun factsPersistAcrossInstances() {
        PersonalFacts(store).teach("my brother is Ravi")
        val reloaded = PersonalFacts(store)
        assertEquals(listOf("my brother is Ravi"), reloaded.facts())
        assertNotNull(store.entries["facts.index"])
    }
}
