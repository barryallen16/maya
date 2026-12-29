package app.maya.telemetry

import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent

class TelemetryEmitter(
    private val sink: Telemetry,
    private val registry: List<TelemetryEventSpec> = TelemetryEventSpecRegistry.specs,
) : Telemetry {

    override fun emit(e: TelemetryEvent) {
        validate(e)
        sink.emit(e)
    }

    fun validate(e: TelemetryEvent) {
        val eventName = eventNameOf(e)
        val spec = registry.firstOrNull { it.event == eventName }
            ?: throw IllegalArgumentException("event $eventName is not in telemetry/events.json")
        for (field in e.javaClass.declaredFields) {
            if (field.isSynthetic) continue
            require(field.name in spec.fields) { "event $eventName has unknown field ${field.name}" }
            val allowed = spec.fields.getValue(field.name)
            require(allowed.accepts(field.name, field.type)) {
                "event $eventName field ${field.name} type ${field.type.simpleName} is not $allowed"
            }
        }
        for (required in spec.fields.keys) {
            require(e.javaClass.declaredFields.any { !it.isSynthetic && it.name == required }) {
                "event $eventName missing field $required"
            }
        }
    }

    private fun eventNameOf(e: TelemetryEvent): String =
        (e as? FlowTelemetryEvent)?.event ?: e.javaClass.simpleName

    private companion object {
        val CLOSED_ID_TYPES = setOf(
            "ModelId",
            "FlowId",
            "StateId",
            "MilestoneId",
            "IntentId",
            "Slot",
            "SettingsPage",
            "PhraseId",
            "Lang",
            "ExecutorId",
            "TurnId",
            "Script",
        )
        val CLOSED_ID_FIELD_NAMES = setOf(
            "modelId",
            "flowId",
            "stateId",
            "milestoneId",
            "intentId",
            "slot",
            "page",
            "phraseId",
            "lang",
            "executorId",
            "turnId",
            "script",
        )
    }

    private fun FieldType.accepts(name: String, type: Class<*>): Boolean =
        when (this) {
            FieldType.ENUM -> type.isEnum
            FieldType.INT -> type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType
            FieldType.LONG -> type == Long::class.javaPrimitiveType || type == Long::class.javaObjectType
            FieldType.BOOL -> type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType
            FieldType.HASH -> type == Long::class.javaPrimitiveType || type == Long::class.javaObjectType ||
                type == String::class.java
            FieldType.CLOSED_ID -> type.isEnum || type.simpleName in CLOSED_ID_TYPES ||
                (type == String::class.java && name in CLOSED_ID_FIELD_NAMES)
        }
}
