package app.maya.telemetry

import app.maya.contracts.Json
import app.maya.contracts.JsonValue

enum class FieldType(val wire: String) {
    ENUM("enum"),
    INT("int"),
    LONG("long"),
    BOOL("bool"),
    HASH("hash"),
    CLOSED_ID("closed-id"),
    ;

    companion object {
        fun of(wire: String): FieldType = entries.firstOrNull { it.wire == wire }
            ?: throw IllegalArgumentException("unknown telemetry field type $wire")
    }
}

data class TelemetryEventSpec(val event: String, val fields: Map<String, FieldType>, val owner: String)

object TelemetryEventSpecRegistry {
    private const val RESOURCE = "/events.json"

    val specs: List<TelemetryEventSpec> by lazy { load() }

    fun specOf(event: String): TelemetryEventSpec? = specs.firstOrNull { it.event == event }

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
