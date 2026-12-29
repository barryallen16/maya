package app.maya.testkit

import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent

/** Records telemetry events and rejects any field that could carry free text (PRIV-1, §8). */
class FakeTelemetry : Telemetry {
    val emitted = mutableListOf<TelemetryEvent>()

    override fun emit(e: TelemetryEvent) {
        validate(e)
        emitted += e
    }

    private fun validate(e: TelemetryEvent) {
        for (field in e.javaClass.declaredFields) {
            val type = field.type
            val id = "${e.javaClass.simpleName}.${field.name}"
            if (type == String::class.java || type == CharSequence::class.java) {
                // String-backed value classes erase to String; only known closed-id fields may stay String.
                if (field.name !in CLOSED_ID_FIELD_NAMES) {
                    throw AssertionError("telemetry $id carries free-text String")
                }
                continue
            }
            if (!isAllowedType(type)) {
                throw AssertionError("telemetry $id has non-metadata type ${type.simpleName}")
            }
            field.isAccessible = true
            val value = field.get(e) ?: continue
            if (value is String || value is CharSequence) {
                throw AssertionError("telemetry $id carries free-text String")
            }
        }
    }

    private fun isAllowedType(type: Class<*>): Boolean {
        if (type == Char::class.javaPrimitiveType || type == Char::class.javaObjectType) return false
        if (type.isPrimitive) return true
        if (type == Boolean::class.javaObjectType || Number::class.java.isAssignableFrom(type)) return true
        if (type.isEnum) return true
        return type.simpleName in CLOSED_ID_TYPES
    }

    private companion object {
        val CLOSED_ID_TYPES = setOf(
            "IntentId",
            "Slot",
            "SettingsPage",
            "PhraseId",
            "Lang",
            "ModelId",
            "FlowId",
            "StateId",
            "MilestoneId",
            "ExecutorId",
            "TurnId",
            "Script",
        )
        val CLOSED_ID_FIELD_NAMES = setOf(
            "modelId",
            "stateId",
            "flowId",
            "milestoneId",
            "phraseId",
            "intentId",
            "executorId",
            "slot",
            "page",
            "lang",
            "script",
        )
    }
}
