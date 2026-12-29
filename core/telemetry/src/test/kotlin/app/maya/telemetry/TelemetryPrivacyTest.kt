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

/** PRIV-1 (§8): telemetry fields are enums, numbers, booleans, hashes and closed ids only. */
class TelemetryPrivacyTest {
    private data class FreeTextEvent(val message: String) : TelemetryEvent

    private class BlankSink : Telemetry {
        var count = 0
        override fun emit(e: TelemetryEvent) {
            count++
        }
    }

    @Test
    fun freeTextStringContentIsRejected() {
        val sink = BlankSink()
        val emitter = TelemetryEmitter(sink)
        assertThrows(IllegalArgumentException::class.java) {
            emitter.emit(FreeTextEvent("Hi Meena, I'm on the way"))
        }
        assertEquals(0, sink.count)
    }

    @Test
    fun everyRegisteredEventFieldTypeIsMetadataOnly() {
        val metadata = setOf(FieldType.ENUM, FieldType.INT, FieldType.LONG, FieldType.BOOL, FieldType.HASH, FieldType.CLOSED_ID)
        for (spec in TelemetryEventSpecRegistry.specs) {
            for ((_, type) in spec.fields) {
                assertTrue(type in metadata)
            }
        }
    }

    @Test
    fun emittedFlowEventCarriesOnlyClosedIdsAndScalars() {
        val event = FlowTelemetryEvent.StateHit(
            ModelId("whatsapp"), 9L, FlowId("send_message"), StateId("chat_open"), MilestoneId("m1"),
        )
        // Closed-id value classes erase to String at runtime; only closed-id names may stay String.
        val closedIdNames = setOf("modelId", "flowId", "stateId", "milestoneId")
        for (field in event.javaClass.declaredFields) {
            if (field.isSynthetic) continue
            if (field.type == String::class.java || field.type == CharSequence::class.java) {
                assertTrue("field ${field.name} must be a closed id", field.name in closedIdNames)
            }
        }
    }
}
