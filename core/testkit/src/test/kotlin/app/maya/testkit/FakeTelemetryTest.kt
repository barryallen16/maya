package app.maya.testkit

import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.ModelId
import app.maya.contracts.PhraseId
import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.contracts.StateId
import app.maya.contracts.TelemetryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FakeTelemetryTest {
    private data class ClosedMetadataEvent(
        val modelId: ModelId,
        val stateId: StateId,
        val intent: IntentId,
        val slot: Slot,
        val page: SettingsPage,
        val phraseId: PhraseId,
        val lang: Lang,
        val hash: Long,
        val count: Int,
        val ok: Boolean,
    ) : TelemetryEvent

    private data class FreeTextEvent(val text: String) : TelemetryEvent

    private data class ObjectPayloadEvent(val payload: Any) : TelemetryEvent

    @Test
    fun acceptsEnumClosedIdAndScalarFields() {
        val telemetry = FakeTelemetry()
        val event = ClosedMetadataEvent(
            modelId = ModelId("test.model"),
            stateId = StateId("test.state"),
            intent = IntentId.CALL,
            slot = Slot.RECIPIENT,
            page = SettingsPage.BATTERY_SAVER,
            phraseId = PhraseId("test.line"),
            lang = Lang.EN,
            hash = 99L,
            count = 3,
            ok = true,
        )
        telemetry.emit(event)
        assertEquals(listOf(event), telemetry.emitted)
    }

    @Test
    fun rejectsFreeTextStringField() {
        val telemetry = FakeTelemetry()
        assertThrows(AssertionError::class.java) {
            telemetry.emit(FreeTextEvent("free form content"))
        }
        assertEquals(0, telemetry.emitted.size)
    }

    @Test
    fun rejectsObjectFieldHoldingString() {
        val telemetry = FakeTelemetry()
        assertThrows(AssertionError::class.java) {
            telemetry.emit(ObjectPayloadEvent("free form content"))
        }
        assertEquals(0, telemetry.emitted.size)
    }
}
