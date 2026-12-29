package app.maya.telemetry

import app.maya.contracts.Json
import app.maya.contracts.JsonValue

/** Allowed PRIV-1 field types: enums, numbers, booleans, hashes and closed ids only. Base design §8 PRIV-1. */
enum class FieldType(val wire: String) {
    ENUM("enum"),
    INT("int"),
    LONG("long"),
    BOOL("bool"),
    HASH("hash"),
    CLOSED_ID("closed-id"),
    ;

    companion object {
        /** Parses a `telemetry/events.json` field type; unknown types fail closed. */
        fun of(wire: String): FieldType = entries.firstOrNull { it.wire == wire }
            ?: throw IllegalArgumentException("unknown telemetry field type $wire")
    }
}

/** One event schema: its closed [event] name and the typed [fields] it may carry. Base design §8 PRIV-1. */
data class TelemetryEventSpec(val event: String, val fields: Map<String, FieldType>, val owner: String)

/**
 * Registry of typed telemetry events loaded from `/events.json`. Base design §3.2 (`:core:telemetry`),
 * §8 PRIV-1. Fields are restricted to [FieldType]; an unknown type fails closed at load.
 */
object TelemetryEventSpecRegistry {
    private const val RESOURCE = "/events.json"

    /** Events by name in file order. Each lookup re-reads nothing; parsed once. */
    val specs: List<TelemetryEventSpec> by lazy { load() }

    /** Returns the spec for [event], or null when the event is not allowed. */
    fun specOf(event: String): TelemetryEventSpec? = specs.firstOrNull { it.event == event }

    /** Parses the registry from a JSON document; unknown field types fail. */
    fun parse(document: String): List<TelemetryEventSpec> {
        val root = Json.parse(document)
        require(root is JsonValue.Arr) { "events.json must be a JSON array" }
        return root.items.mapIndexed { i, item -> parseEvent(i, item) }
    }

    private fun load(): List<TelemetryEventSpec> {
        val stream = TelemetryEventSpecRegistry::class.java.getResourceAsStream(RESOURCE)
            ?: throw IllegalStateException("missing telemetry resource $RESOURCE")
        return stream.use { parse(it.bufferedReader().readText()) }
    }

    private fun parseEvent(index: Int, item: JsonValue): TelemetryEventSpec {
        require(item is JsonValue.Obj) { "events.json[$index] must be an object" }
        val event = (item.entries["event"] as? JsonValue.Str)?.value
            ?: throw IllegalArgumentException("events.json[$index] missing event")
        val owner = (item.entries["owner"] as? JsonValue.Str)?.value
            ?: throw IllegalArgumentException("events.json[$index] missing owner")
        val fieldsNode = item.entries["fields"] as? JsonValue.Obj
            ?: throw IllegalArgumentException("events.json[$index] fields must be an object")
        val fields = fieldsNode.entries.mapValues { (name, raw) ->
            val wire = (raw as? JsonValue.Str)?.value
                ?: throw IllegalArgumentException("event $event field $name type must be a string")
            try {
                FieldType.of(wire)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("event $event field $name: ${e.message}")
            }
        }
        return TelemetryEventSpec(event, fields, owner)
    }
}
