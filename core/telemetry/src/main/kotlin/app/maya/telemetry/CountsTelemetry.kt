package app.maya.telemetry

import app.maya.contracts.JsonValue
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.canonical

/** One counts-only record in [CountsRing]: event name plus scalar attribute counts. No content strings. */
data class CountRecord(val event: String, val attributes: Map<String, Long>)

/**
 * Bounded counts-only telemetry ring. Base design §7 ("counts-only telemetry ring"), §3.2.
 * Records hold only [CountRecord] counts: event names and scalar counts, never free text (PRIV-1).
 * A full ring drops the oldest record.
 */
class CountsRing(private val capacity: Int = DEFAULT_CAPACITY) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val records = ArrayDeque<CountRecord>()

    /** Records currently held, oldest first. */
    val snapshots: List<CountRecord> get() = records.toList()

    /** Number of records held (never exceeds [capacity]). */
    val size: Int get() = records.size

    /** Appends [record]; evicts the oldest when the ring is full. */
    fun record(record: CountRecord) {
        if (records.size == capacity) records.removeFirst()
        records.addLast(record)
    }

    /** Aggregated counts by event name: `event -> count`. */
    fun countsByEvent(): Map<String, Long> =
        records.groupingBy { it.event }.eachCount().mapValues { it.value.toLong() }

    /** Counts-only export: a JSON object keyed by event name with its count and attribute totals. */
    fun export(): Map<String, Map<String, Long>> {
        val grouped = LinkedHashMap<String, LinkedHashMap<String, Long>>()
        for (record in records) {
            val attrs = grouped.getOrPut(record.event) { LinkedHashMap() }
            for ((key, value) in record.attributes) attrs.merge(key, value, Long::plus)
        }
        return grouped
    }

    /** Canonical JSON text of [export] (keys sorted, no whitespace). */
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

/**
 * [Telemetry] sink that folds every validated event into a [CountsRing]. Base design §7.
 * Only registered events are accepted (validated by [TelemetryEmitter]); each event becomes one
 * counts record with scalar counts per field name, so no free text is ever stored.
 */
class CountsTelemetryRing(
    capacity: Int = CountsRing.DEFAULT_CAPACITY,
    private val registry: List<TelemetryEventSpec> = TelemetryEventSpecRegistry.specs,
) : Telemetry {
    val ring = CountsRing(capacity)
    private val emitter = TelemetryEmitter(CountsRecorder(ring), registry)

    override fun emit(e: TelemetryEvent) {
        emitter.emit(e)
    }

    /** Counts-only export of the ring. */
    fun export(): Map<String, Map<String, Long>> = ring.export()
}

/** Sink that converts a validated event into a counts-only [CountRecord] on the ring. */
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
