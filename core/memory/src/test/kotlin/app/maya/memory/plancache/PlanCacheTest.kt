package app.maya.memory.plancache

import app.maya.contracts.ContentMode
import app.maya.contracts.Evidence
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.LabelSource
import app.maya.contracts.LineSpec
import app.maya.contracts.MemoryKey
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.memory.Tests.FakeStore
import app.maya.memory.utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanCacheTest {
    private val store = FakeStore()
    private val cache = PlanCache(store)

    private fun verified(): Outcome.Verified = Outcome.Verified(
        evidence = Evidence.SendResult(true),
        line = LineSpec(PhraseId("test.line")),
        readValues = emptyList(),
    )

    private fun labelled(
        intent: IntentId = IntentId.CALL,
        spans: Map<Slot, Span> = mapOf(Slot.RECIPIENT to Span(0, 8)),
        contentMode: ContentMode = ContentMode.NONE,
        negated: Boolean = false,
    ): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = negated,
        spans = spans,
        contentMode = contentMode,
        rephrase = null,
        namedEntities = emptyMap(),
        source = LabelSource.LABELLER,
        confidence = 1f,
        order = 0,
    )

    @Test
    fun templateKeyIsThePlaceholderedSurface() {
        val u = utterance("Amma-kku call pannu")
        cache.onVerified(u, labelled(spans = mapOf(Slot.RECIPIENT to Span(0, 8))), verified())
        assertEquals(1, cache.size)
        val template = cache.storedTemplate(u)
        assertNotNull(template)
        assertEquals("{CONTACT} call pannu", template!!.text)
        assertEquals(listOf(app.maya.text.Placeholder.Kind.CONTACT), template.placeholders)
    }

    @Test
    fun verifiedWritesAndLookupReSpansOntoANewUtterance() {
        cache.onVerified(utterance("Amma-kku call pannu"), labelled(), verified())
        val hit = cache.lookup(utterance("Ravi-kku call pannu"))
        assertNotNull(hit)
        assertEquals(IntentId.CALL, hit!!.intent)
        assertEquals(Span(0, 8), hit.spans[Slot.RECIPIENT])
        assertEquals(ContentMode.NONE, hit.contentMode)
    }

    @Test
    fun aLiteralMismatchIsAMiss() {
        cache.onVerified(utterance("Amma-kku call pannu"), labelled(), verified())
        assertNull(cache.lookup(utterance("Ravi-kku message anuppu")))
    }

    @Test
    fun aPlaceholderWithNothingToMapIsAMiss() {
        cache.onVerified(utterance("Amma-kku call pannu"), labelled(), verified())
        assertNull(cache.lookup(utterance("call pannu")))
    }

    @Test
    fun nothingPersonalIsStored() {
        val u = utterance("Amma 919000000001 call pannu")
        val li = labelled(spans = mapOf(Slot.RECIPIENT to Span(0, 4), Slot.NUMBER to Span(5, 17)))
        cache.onVerified(u, li, verified())
        // A message body is never written: VERBATIM content is not a placeholder-free tail.
        cache.onVerified(
            utterance("Amma message on the way"),
            labelled(
                intent = IntentId.MESSAGE_SEND,
                spans = mapOf(Slot.RECIPIENT to Span(0, 4), Slot.CONTENT to Span(13, 23)),
                contentMode = ContentMode.VERBATIM,
            ),
            verified(),
        )
        val blob = store.entries.values.joinToString("\n")
        assertTrue(blob.contains("{CONTACT}"))
        assertTrue(blob.contains("{NUMBER}"))
        assertTrue(!blob.contains("Amma"))
        assertTrue(!blob.contains("919000000001"))
        assertTrue(!blob.contains("on the way"))
    }

    @Test
    fun deleteOnFailedReplayRemovesTheEntry() {
        cache.onVerified(utterance("Amma-kku call pannu"), labelled(), verified())
        val key: MemoryKey.PlanTemplate = cache.keys().single()
        cache.onReplayFailed(key)
        assertEquals(0, cache.size)
        assertNull(cache.lookup(utterance("Ravi-kku call pannu")))
    }

    @Test
    fun neverWrittenForQuestionsNegationReadsIndirectContentOrContentTail() {
        val u = utterance("Amma-kku call pannu")
        cache.onVerified(u, labelled(intent = IntentId.TIME), verified())
        cache.onVerified(u, labelled(intent = IntentId.MESSAGE_READ), verified())
        cache.onVerified(u, labelled(negated = true), verified())
        cache.onVerified(u, labelled(contentMode = ContentMode.INDIRECT), verified())
        cache.onVerified(
            utterance("Amma message send pannu hi ravi"),
            labelled(
                intent = IntentId.MESSAGE_SEND,
                spans = mapOf(Slot.RECIPIENT to Span(0, 4), Slot.CONTENT to Span(24, 31)),
                contentMode = ContentMode.VERBATIM,
            ),
            verified(),
        )
        assertEquals(0, cache.size)
    }

    @Test
    fun lruEvictsTheLeastRecentlyUsedAtSixtyFour() {
        val cache = PlanCache(FakeStore(), capacity = 64)
        for (i in 0 until 64) {
            val text = "contact$i call now$i"
            cache.onVerified(
                utterance(text),
                labelled(spans = mapOf(Slot.RECIPIENT to Span(0, 7 + i.toString().length))),
                verified(),
            )
        }
        assertEquals(64, cache.size)
        val first = cache.keys().first()
        cache.onVerified(
            utterance("contact64 call now64"),
            labelled(spans = mapOf(Slot.RECIPIENT to Span(0, 9))),
            verified(),
        )
        assertEquals(64, cache.size)
        assertTrue(cache.keys().none { it == first })
    }
}
