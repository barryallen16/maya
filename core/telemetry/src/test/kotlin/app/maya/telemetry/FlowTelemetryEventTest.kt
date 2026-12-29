package app.maya.telemetry

import app.maya.contracts.FlowId
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.StateId
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowTelemetryEventTest {
    private val events: List<FlowTelemetryEvent> = listOf(
        FlowTelemetryEvent.StateHit(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.StateUnknown(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.TrapFired(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.HazardBlock(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.AgentCall(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.AgentSuccess(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.AgentFail(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.MilestoneOk(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.MilestoneFail(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.PostcondOk(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.PostcondFail(MODEL, HASH, FLOW, STATE, MILESTONE),
        FlowTelemetryEvent.Escape(MODEL, HASH, FLOW, STATE, MILESTONE),
    )

    @Test
    fun everyGeneratedEventImplementsTelemetryEventAndMatchesItsSpec() {
        assertEquals(12, events.size)
        val emitter = TelemetryEmitter(RecordingSink())
        for (event in events) {
            assertTrue(event is TelemetryEvent)
            val spec = TelemetryEventSpecRegistry.specOf(event.event)
                ?: throw AssertionError("missing spec for ${event.event}")
            assertEquals("fields for ${event.event}", spec.fields.keys, fieldsOf(event))
            emitter.validate(event)
        }
        assertEquals(12, events.map { it.event }.toSet().size)
    }

    @Test
    fun forNameBuildsEachTypedEvent() {
        for (name in TelemetryEventSpecRegistry.specs.map { it.event }) {
            val built = FlowTelemetryEvent.forName(name, MODEL, HASH, FLOW, STATE, MILESTONE)
            assertEquals(name, built.event)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FlowTelemetryEvent.forName("UNKNOWN_EVENT", MODEL, HASH, FLOW, STATE, MILESTONE)
        }
    }

    @Test
    fun emitterRejectsAnEventNotInRegistry() {
        val sink = RecordingSink()
        val emitter = TelemetryEmitter(sink)
        assertThrows(IllegalArgumentException::class.java) {
            emitter.emit(UnregisteredEvent(MODEL))
        }
        assertEquals(0, sink.events.size)
    }

    @Test
    fun emitterEmitsAValidEventToItsSink() {
        val sink = RecordingSink()
        TelemetryEmitter(sink).emit(events.first())
        assertEquals(listOf(events.first()), sink.events)
    }

    private data class UnregisteredEvent(val modelId: ModelId) : TelemetryEvent

    private class RecordingSink : Telemetry {
        val events = mutableListOf<TelemetryEvent>()
        override fun emit(e: TelemetryEvent) {
            events += e
        }
    }

    private fun fieldsOf(event: FlowTelemetryEvent): Set<String> =
        event.javaClass.declaredFields.filter { !it.isSynthetic }.map { it.name }.toSet()

    private companion object {
        val MODEL = ModelId("whatsapp")
        val HASH = 42L
        val FLOW = FlowId("send_message")
        val STATE = StateId("chat_open")
        val MILESTONE = MilestoneId("m1")
    }
}
