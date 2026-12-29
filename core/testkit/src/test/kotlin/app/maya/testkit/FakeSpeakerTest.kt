package app.maya.testkit

import app.maya.contracts.Earcon
import app.maya.contracts.Lang
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.contracts.SpeakResult
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeSpeakerTest {
    private fun line(id: String, text: String? = null): LineSpec =
        LineSpec(PhraseId(id), text?.let { args -> mapOf("Text" to app.maya.contracts.LineArg.Name(args)) } ?: emptyMap())

    @Test
    fun sayRecordsLineAndLangAndReturnsConfiguredResult() {
        val speaker = FakeSpeaker()
        val lease = FakePlaybackLease()
        val ctx = TestFixtures.ctx()
        val first = line("test.first")
        val second = line("test.second")

        assertEquals(SpeakResult.Done, speaker.say(first, Lang.EN, lease, ctx))
        speaker.enqueue(SpeakResult.BargedIn)
        assertEquals(SpeakResult.BargedIn, speaker.say(second, Lang.TA, lease, ctx))
        assertEquals(SpeakResult.Done, speaker.say(first, Lang.HI, lease, ctx))

        assertEquals(
            listOf(
                FakeSpeaker.SpokenLine(first, Lang.EN),
                FakeSpeaker.SpokenLine(second, Lang.TA),
                FakeSpeaker.SpokenLine(first, Lang.HI),
            ),
            speaker.spokenLines(),
        )
    }

    @Test
    fun queuedResultsIncludeBargedInAndFailedVariants() {
        val speaker = FakeSpeaker()
        speaker.enqueue(SpeakResult.BargedIn)
        speaker.enqueue(SpeakResult.Failed(fellBackToCache = true))
        speaker.enqueue(SpeakResult.Failed(fellBackToCache = false))
        val lease = FakePlaybackLease()
        val ctx = TestFixtures.ctx()
        val spec = line("test.line")

        assertEquals(SpeakResult.BargedIn, speaker.say(spec, Lang.EN, lease, ctx))
        assertEquals(SpeakResult.Failed(fellBackToCache = true), speaker.say(spec, Lang.EN, lease, ctx))
        assertEquals(SpeakResult.Failed(fellBackToCache = false), speaker.say(spec, Lang.EN, lease, ctx))
    }

    @Test
    fun earconsAreRecordedInOrder() {
        val speaker = FakeSpeaker()
        val lease = FakePlaybackLease()
        speaker.earcon(Earcon.READY, lease)
        speaker.earcon(Earcon.THINKING, lease)
        speaker.earcon(Earcon.ERROR, lease)
        assertEquals(listOf(Earcon.READY, Earcon.THINKING, Earcon.ERROR), speaker.earcons())
    }

    @Test
    fun precacheRecordsLines() {
        val speaker = FakeSpeaker()
        val lines = listOf(line("test.a"), line("test.b"), line("test.c"))
        speaker.precache(lines)
        speaker.precache(listOf(line("test.d")))
        assertEquals(lines + line("test.d"), speaker.precachedLines())
    }

    @Test
    fun defaultResultIsUsedWhenQueueIsEmpty() {
        val speaker = FakeSpeaker(defaultResult = SpeakResult.Failed(fellBackToCache = true))
        val lease = FakePlaybackLease()
        val ctx = TestFixtures.ctx()
        val spec = line("test.x")
        assertEquals(SpeakResult.Failed(fellBackToCache = true), speaker.say(spec, Lang.EN, lease, ctx))
    }
}
