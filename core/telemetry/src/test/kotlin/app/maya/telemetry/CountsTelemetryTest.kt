package app.maya.telemetry

import app.maya.contracts.FlowId
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.StateId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CountsTelemetryTest {
    private fun event(name: String) = FlowTelemetryEvent.forName(
        name,
        ModelId("whatsapp"),
        7L,
        FlowId("send_message"),
        StateId("chat_open"),
        MilestoneId("m1"),
    )

    @Test
    fun ringIsBoundedAndDropsTheOldest() {
        val ring = CountsRing(capacity = 2)
        ring.record(CountRecord("A", mapOf("x" to 1L)))
        ring.record(CountRecord("B", mapOf("y" to 1L)))
        ring.record(CountRecord("C", mapOf("z" to 1L)))
        assertEquals(2, ring.size)
        assertEquals(listOf("B", "C"), ring.snapshots.map { it.event })
    }

    @Test
    fun countsAreAggregatedByEvent() {
        val ring = CountsRing(capacity = 10)
        ring.record(CountRecord("STATE_HIT", mapOf("modelId" to 1L)))
        ring.record(CountRecord("STATE_HIT", mapOf("modelId" to 1L)))
        ring.record(CountRecord("ESCAPE", mapOf("modelId" to 1L)))
        assertEquals(mapOf("STATE_HIT" to 2L, "ESCAPE" to 1L), ring.countsByEvent())
        val export = ring.export()
        assertEquals(2L, export.getValue("STATE_HIT").getValue("modelId"))
    }

    @Test
    fun countsOnlyExportIsAJsonObjectWithCountsOnly() {
        val ring = CountsRing(capacity = 10)
        ring.record(CountRecord("STATE_HIT", mapOf("modelId" to 1L)))
        val json = ring.exportJson()
        assertEquals("""{"STATE_HIT":{"modelId":1}}""", json)
        // counts only: every exported value is a number, never text
        val tree = app.maya.contracts.Json.parse(json)
        for ((_, attrs) in (tree as app.maya.contracts.JsonValue.Obj).entries) {
            for ((_, value) in (attrs as app.maya.contracts.JsonValue.Obj).entries) {
                assertTrue(value is app.maya.contracts.JsonValue.IntNum)
            }
        }
    }

    @Test
    fun ringSinkAcceptsOnlyRegisteredEventsAndStoresNoContent() {
        val sink = CountsTelemetryRing(capacity = 4)
        sink.emit(event("STATE_HIT"))
        sink.emit(event("STATE_HIT"))
        sink.emit(event("ESCAPE"))
        assertEquals(mapOf("STATE_HIT" to 2L, "ESCAPE" to 1L), sink.ring.countsByEvent())
        val json = sink.ring.exportJson()
        assertTrue(json.contains("\"flowId\":2"))
        assertTrue(json.contains("\"ESCAPE\":{\"flowId\":1"))
    }

    @Test
    fun ringSinkRejectsAnUnregisteredEventAndLeavesTheRingIntact() {
        val sink = CountsTelemetryRing(capacity = 4)
        assertThrows(IllegalArgumentException::class.java) {
            sink.emit(ContentEvent("message body must never be stored"))
        }
        assertEquals(0, sink.ring.size)
    }

    @Test
    fun ringCapacityMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { CountsRing(0) }
    }

    private data class ContentEvent(val text: String) : app.maya.contracts.TelemetryEvent
}
