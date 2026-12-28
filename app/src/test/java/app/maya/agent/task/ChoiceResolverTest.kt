package app.maya.agent.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChoiceResolverTest {
    private val rides = listOf(
        Choice("Bike", 45, 3, 1),
        Choice("Auto", 92, 5, 2),
        Choice("Cab Economy", 180, 7, 3),
        Choice("Cab Premium", 240, 6, 4),
    )

    @Test fun namesInEnglishTamilAndHindi() {
        assertEquals(1, ChoiceResolver.resolve("auto", rides))
        assertEquals(1, ChoiceResolver.resolve("ஆட்டோ போடு", rides))
        assertEquals(1, ChoiceResolver.resolve("ऑटो बुक करो", rides))
        assertEquals(0, ChoiceResolver.resolve("bike is fine", rides))
        assertEquals(0, ChoiceResolver.resolve("பைக்", rides))
    }

    @Test fun anExactNameBeatsALongerOne() {
        val withLite = listOf(Choice("Bike Lite", 39, 4, 1), Choice("Bike", 45, 3, 2), Choice("Auto", 92, 5, 3))
        assertEquals(1, ChoiceResolver.resolve("bike", withLite))
        assertEquals(0, ChoiceResolver.resolve("bike lite", withLite))
    }

    @Test fun aPlainCabIsTheCheaperCabAndPremiumIsPremium() {
        assertEquals(2, ChoiceResolver.resolve("cab", rides))
        assertEquals(2, ChoiceResolver.resolve("a car please", rides))
        assertEquals(3, ChoiceResolver.resolve("cab premium", rides))
    }

    @Test fun ordinalsAndRanks() {
        assertEquals(1, ChoiceResolver.resolve("the second one", rides))
        assertEquals(1, ChoiceResolver.resolve("rendavathu", rides))
        assertEquals(2, ChoiceResolver.resolve("मुझे तीसरा चाहिए", rides))
        assertEquals(3, ChoiceResolver.resolve("last one", rides))
        assertEquals(0, ChoiceResolver.resolve("cheapest", rides))
        assertEquals(0, ChoiceResolver.resolve("kammi-ya irukradhu", rides))
        assertEquals(0, ChoiceResolver.resolve("whichever comes fastest", rides))
    }

    @Test fun unclearAnswersPickNothing() {
        assertNull(ChoiceResolver.resolve("hmm", rides))
        assertNull(ChoiceResolver.resolve("what was the price", rides))
        assertNull(ChoiceResolver.resolve("auto", emptyList()))
    }

    @Test fun yesAndNo() {
        assertEquals(0, ChoiceResolver.resolve("yes", listOf(Choice("Auto", 92, 5, 2))))
        assertTrue(ChoiceResolver.isNo("vendam"))
        assertTrue(ChoiceResolver.isNo("no, cancel it"))
        assertTrue(ChoiceResolver.isYes("seri"))
    }
}
