package app.maya.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TelemetryEventSpecRegistryTest {
    @Test
    fun loadsAllTwelveEventsFromResource() {
        val specs = TelemetryEventSpecRegistry.specs
        assertEquals(12, specs.size)
        assertEquals(
            listOf(
                "STATE_HIT", "STATE_UNKNOWN", "TRAP_FIRED", "HAZARD_BLOCK", "AGENT_CALL",
                "AGENT_SUCCESS", "AGENT_FAIL", "MILESTONE_OK", "MILESTONE_FAIL", "POSTCOND_OK",
                "POSTCOND_FAIL", "ESCAPE",
            ),
            specs.map { it.event },
        )
        val hit = TelemetryEventSpecRegistry.specOf("STATE_HIT")
        assertNotNull(hit)
        assertEquals(FieldType.CLOSED_ID, hit!!.fields["modelId"])
        assertEquals(FieldType.HASH, hit.fields["modelHash"])
        assertNull(TelemetryEventSpecRegistry.specOf("NOT_A_REAL_EVENT"))
    }

    @Test
    fun everySpecFieldTypeIsAllowed() {
        val allowed = setOf("enum", "int", "long", "bool", "hash", "closed-id")
        for (spec in TelemetryEventSpecRegistry.specs) {
            for ((name, type) in spec.fields) {
                assertEquals("$name must be allowed", true, type.wire in allowed)
            }
        }    }

    @Test
    fun unknownFieldTypeFailsClosed() {
        val document = """[{"event":"BAD","fields":{"x":"float"},"owner":"core:telemetry"}]"""
        val error = assertThrows(IllegalArgumentException::class.java) {
            TelemetryEventSpecRegistry.parse(document)
        }
        assertEquals("event BAD field x: unknown telemetry field type float", error.message)
    }

    @Test
    fun unknownFieldTypeValueDirectlyFails() {
        assertThrows(IllegalArgumentException::class.java) { FieldType.of("text") }
        assertThrows(IllegalArgumentException::class.java) { FieldType.of("string") }
    }
}
