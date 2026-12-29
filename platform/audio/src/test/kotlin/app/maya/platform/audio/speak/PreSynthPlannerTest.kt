package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreSynthPlannerTest {
    private val fixed = listOf(
        LineSpec(PhraseId("DIALOGUE_CANCELLED")),
        LineSpec(PhraseId("LISTEN_CAP")),
    )

    @Test
    fun fixedLinesComeFirstInOrder() {
        val items = PreSynthPlanner.plan(fixed, emptyList(), emptyList(), Lang.TA)
        assertEquals(fixed.map { it.id }, items.map { it.line.id })
        assertTrue(items.all { it.lang == Lang.TA })
        assertEquals(items.size, items.map { it.cacheKey }.toSet().size)
    }

    @Test
    fun plannerExpandsThreeChannelsPerContact() {
        val items = PreSynthPlanner.plan(emptyList(), listOf("Ravi"), emptyList(), Lang.TA)
        assertEquals(3, items.size)
        assertEquals(ConfirmChannel.entries.size, items.size)
        val arg = items.first().line.args["Name"]
        assertEquals(LineArg.Name("Ravi"), arg)
    }

    @Test
    fun contactsAreCappedAtTwenty() {
        val names = (1..30).map { "Contact$it" }
        val items = PreSynthPlanner.plan(emptyList(), names, emptyList(), Lang.TA)
        assertEquals(PreSynthPlanner.MAX_CONTACTS * 3, items.size)
        val uniqueNames = items.mapNotNull { (it.line.args["Name"] as? LineArg.Name)?.s }.toSet()
        assertEquals(20, uniqueNames.size)
        assertTrue(uniqueNames.contains("Contact1"))
        assertTrue(uniqueNames.contains("Contact20"))
        assertTrue(!uniqueNames.contains("Contact21"))
    }

    @Test
    fun appsAreExpandedInInputOrder() {
        val items = PreSynthPlanner.plan(emptyList(), emptyList(), listOf("YouTube", "Maps"), Lang.EN, enChoice())
        assertEquals(2, items.size)
        assertEquals(LineArg.Name("YouTube"), items.first().line.args["Name"])
        assertEquals(LineArg.Name("Maps"), items.last().line.args["Name"])
        assertTrue(items.all { it.lang == Lang.EN })
    }

    @Test
    fun planIsDeterministic() {
        val names = listOf("Ravi", "Amma")
        val apps = listOf("YouTube")
        assertEquals(
            PreSynthPlanner.plan(fixed, names, apps, Lang.TA),
            PreSynthPlanner.plan(fixed, names, apps, Lang.TA),
        )
    }

    @Test
    fun cacheKeysChangeWithLanguage() {
        val ta = PreSynthPlanner.plan(fixed, emptyList(), emptyList(), Lang.TA).first().cacheKey
        val en = PreSynthPlanner.plan(fixed, emptyList(), emptyList(), Lang.EN, enChoice()).first().cacheKey
        assert(ta != en)
    }

    private fun enChoice() = SpeakerChoice(VoiceMode.BULBUL, "en-speaker")

    @Test
    fun clonedVoiceProducesADifferentCacheKeyThanBulbul() {
        val bulbul = SpeakerChoice(VoiceMode.BULBUL, "gokul_ta_narration")
        val cloned = SpeakerChoice(VoiceMode.CLONED, "svc-clone-1")
        val bulbulItems = PreSynthPlanner.plan(fixed, emptyList(), emptyList(), Lang.TA, bulbul)
        val clonedItems = PreSynthPlanner.plan(fixed, emptyList(), emptyList(), Lang.TA, cloned)
        assertEquals(bulbulItems.size, clonedItems.size)
        for (i in bulbulItems.indices) {
            assertTrue(bulbulItems[i].cacheKey != clonedItems[i].cacheKey)
        }
        // The item's key uses the actual voice identity, not a hardcoded Bulbul one.
        assertEquals(
            SpeakerCacheKey.of("${fixed.first().id.v}|", "svc-clone-1", 100, Lang.TA, "cloned:svc-clone-1"),
            clonedItems.first().cacheKey,
        )
    }

    @Test
    fun hiAndEnRequireAnExplicitSpeakerId() {
        for (lang in listOf(Lang.HI, Lang.EN)) {
            try {
                PreSynthPlanner.plan(fixed, emptyList(), emptyList(), lang)
                throw AssertionError("expected rejection for ${lang.name}")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains(lang.name))
            }
            val items = PreSynthPlanner.plan(fixed, emptyList(), emptyList(), lang, SpeakerChoice(VoiceMode.BULBUL, "my-speaker"))
            assertTrue(items.isNotEmpty())
        }
    }
}
