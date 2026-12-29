package app.maya.telemetry

import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent

/**
 * Emitter that validates every event against [TelemetryEventSpecRegistry] before handing it to
 * [sink]. Base design §3.4 (`Telemetry`), §8 PRIV-1: only registered events and allowed field
 * types may be emitted, so free-text values are rejected by type, not by convention.
 */
class TelemetryEmitter(
    private val sink: Telemetry,
    private val registry: List<TelemetryEventSpec> = TelemetryEventSpecRegistry.specs,
) : Telemetry {

    override fun emit(e: TelemetryEvent) {
        validate(e)
        sink.emit(e)
    }

    /** Throws when [e] is not a registered event or carries a field its spec does not allow. */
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

    /** The event name of [e]: the sealed hierarchy's [FlowTelemetryEvent.event], else the class name. */
    private fun eventNameOf(e: TelemetryEvent): String =
        (e as? FlowTelemetryEvent)?.event ?: e.javaClass.simpleName

    private companion object {
        /** Closed-id types are string-backed value classes; only declared closed ids are accepted. */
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
        /** Value classes erase to their backing type, so a String field is a closed id only by name. */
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
