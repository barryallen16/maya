package app.maya.telemetry

import app.maya.contracts.JsonValue
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.canonical

data class CountRecord(val event: String, val attributes: Map<String, Long>)

class CountsRing(private val capacity: Int = DEFAULT_CAPACITY) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val records = ArrayDeque<CountRecord>()

    val snapshots: List<CountRecord> get() = records.toList()

    val size: Int get() = records.size

    fun record(record: CountRecord) {
        if (records.size == capacity) records.removeFirst()
        records.addLast(record)
    }

    fun countsByEvent(): Map<String, Long> =
        records.groupingBy { it.event }.eachCount().mapValues { it.value.toLong() }

    fun export(): Map<String, Map<String, Long>> {
        val grouped = LinkedHashMap<String, LinkedHashMap<String, Long>>()
        for (record in records) {
            val attrs = grouped.getOrPut(record.event) { LinkedHashMap() }
            for ((key, value) in record.attributes) attrs.merge(key, value, Long::plus)
        }
        return grouped
    }

    fun exportJson(): String {
        val tree = JsonValue.Obj(
            export().entries.associate { (event, attrs) ->
                event to JsonValue.Obj(attrs.entries.associate { (k, v) -> k to JsonValue.int(v) })
            },
        )
        return tree.canonical()
    }

    companion object {
        const val DEFAULT_CAPACITY = 256
    }
}

class CountsTelemetryRing(
    capacity: Int = CountsRing.DEFAULT_CAPACITY,
    private val registry: List<TelemetryEventSpec> = TelemetryEventSpecRegistry.specs,
) : Telemetry {
    val ring = CountsRing(capacity)
    private val emitter = TelemetryEmitter(CountsRecorder(ring), registry)

    override fun emit(e: TelemetryEvent) {
        emitter.emit(e)
    }

    fun export(): Map<String, Map<String, Long>> = ring.export()
}

private class CountsRecorder(private val ring: CountsRing) : Telemetry {
    override fun emit(e: TelemetryEvent) {
        val eventName = (e as? FlowTelemetryEvent)?.event ?: e.javaClass.simpleName
        val attributes = LinkedHashMap<String, Long>()
        for (field in e.javaClass.declaredFields) {
            if (field.isSynthetic) continue
            attributes[field.name] = 1L
        }
        ring.record(CountRecord(eventName, attributes))
    }
}
