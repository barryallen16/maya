package app.maya.policy.registry

import app.maya.contracts.Capability
import app.maya.contracts.ExecutorId
import app.maya.contracts.ExecutorRule
import app.maya.contracts.Grant
import app.maya.contracts.IntentId
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.Risk
import app.maya.contracts.RiskRule
import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.contracts.Tier
import app.maya.contracts.Value

object KnownExecutors {
    val ids: Set<String> = setOf(
        "noui.call", "noui.callcontrol", "flow.incall.speaker", "noui.whatsapp_text", "noui.sms",
        "noui.notifications", "noui.clock", "noui.media", "local.info", "local.memory", "noui.apps",
        "flow.ytmusic.play", "flow.youtube.play", "flow.maps.route", "flow.whatsapp.call",
        "flow.tasks.check", "flow.tasks.read", "flow.rapido.fares", "noui.settings", "noui.sos",
        "local.screenhelp", "flow.rapido.book", "flow.swiggy.cart", "flow.maps.navigation",
        "flow.connectivity.toggle", "flow.instagram.dm", "flow.metro.ticket",
        "flow.whatsapp.media_send",
    )
}

class CapabilityRegistry private constructor(
    private val byIntent: Map<IntentId, Capability>,
    val settingsPages: List<SettingsPage>,
) {
    val capabilities: List<Capability> get() = byIntent.values.toList()

    fun capability(intent: IntentId): Capability =
        byIntent[intent] ?: error("no capability row for $intent")

    fun capabilityOrNull(intent: IntentId): Capability? = byIntent[intent]

    fun isShipped(intent: IntentId): Boolean = capability(intent).shipped

    fun withShippedOverrides(overrides: Set<IntentId>): CapabilityRegistry = CapabilityRegistry(
        byIntent.mapValues { (intent, cap) -> if (intent in overrides) cap.copy(shipped = true) else cap },
        settingsPages,
    )

    companion object {
        fun loadFromClasspath(): CapabilityRegistry {
            val caps = readResource("/capabilities.json")
            val pages = readResource("/settings_pages.json")
            return parse(caps, pages)
        }

        fun parse(capabilitiesJson: String, settingsPagesJson: String): CapabilityRegistry {
            val pages = parseSettingsPages(settingsPagesJson)
            val rows = (Json.parse(capabilitiesJson) as JsonValue.Obj).entries.getValue("capabilities") as JsonValue.Arr
            val byIntent = LinkedHashMap<IntentId, Capability>()
            for (item in rows.items) {
                val cap = parseCapability(item as JsonValue.Obj)
                require(byIntent.put(cap.intent, cap) == null) { "duplicate capability row ${cap.intent}" }
            }
            val missing = IntentId.entries.filter { it !in byIntent }
            require(missing.isEmpty()) { "missing capability rows for $missing" }
            return CapabilityRegistry(byIntent, pages)
        }

        private fun parseCapability(row: JsonValue.Obj): Capability {
            val intentName = row.str("intent")
            val intent = IntentId.fromNameOrNull(intentName)
                ?: error("unknown intent id $intentName in capability registry")
            val riskRule = parseRiskRule(row.entries["riskRule"] as JsonValue.Obj)
            val tierName = (row.entries["tier"] as? JsonValue.Str)?.value
            require(tierName == null || tierName in setOf("A", "B", "C")) { "$intentName has unknown tier $tierName" }
            val tier = tierName?.let { Tier.valueOf(it) } ?: Tier.A
            val shipped = (row.entries["shipped"] as? JsonValue.Bool)?.value == true
            val required = (row.entries["requiredSlots"] as JsonValue.Arr).items.map { group ->
                val slots = (group as JsonValue.Arr).items.map { slot((it as JsonValue.Str).value) }
                require(slots.isNotEmpty()) { "$intentName has an empty required slot group" }
                slots.toSet()
            }
            val optional = (row.entries["optionalSlots"] as JsonValue.Arr).items
                .map { slot((it as JsonValue.Str).value) }.toSet()
            val defaults = (row.entries["policyDefaults"] as JsonValue.Obj).entries.map { (k, v) ->
                slot(k) to parseValue(v)
            }.toMap()
            val grants = (row.entries["grants"] as JsonValue.Arr).items.map { grant((it as JsonValue.Str).value) }.toSet()
            val gpsGrants = (row.entries["gpsGrants"] as JsonValue.Arr).items
                .map { grant((it as JsonValue.Str).value) }.toSet()
            val needsNetwork = (row.entries["needsNetwork"] as JsonValue.Bool).value
            val needsUnlock = (row.entries["needsUnlock"] as JsonValue.Bool).value
            val executors = (row.entries["executors"] as JsonValue.Arr).items.map { e ->
                val o = e as JsonValue.Obj
                val idName = o.str("id")
                require(idName in KnownExecutors.ids) { "$intentName names unknown executor $idName" }
                val whenSlot = (o.entries["whenSlot"] as? JsonValue.Str)?.value?.let { slot(it) }
                val equals = (o.entries["equals"] as? JsonValue.Obj)?.let { parseValue(it) }
                ExecutorRule(whenSlot, equals, ExecutorId(idName))
            }
            return Capability(
                intent = intent,
                riskRule = riskRule,
                tier = tier,
                shipped = shipped,
                requiredSlots = required,
                optionalSlots = optional,
                policyDefaults = defaults,
                grants = grants,
                gpsGrants = gpsGrants,
                needsNetwork = needsNetwork,
                needsUnlock = needsUnlock,
                executors = executors,
            )
        }

        private fun parseRiskRule(o: JsonValue.Obj): RiskRule {
            val always = (o.entries["always"] as? JsonValue.Str)?.value
            if (always != null) return RiskRule.Always(Risk.valueOf(always))
            val whenSpeaker = o.entries["whenSpeakerOn"] as? JsonValue.Obj
            requireNotNull(whenSpeaker) { "riskRule must be always or whenSpeakerOn" }
            val base = Risk.valueOf((whenSpeaker.entries["base"] as JsonValue.Str).value)
            val onSpeaker = Risk.valueOf((whenSpeaker.entries["onSpeaker"] as JsonValue.Str).value)
            return RiskRule.WhenSpeakerOn(base, onSpeaker)
        }

        private fun slot(name: String): Slot =
            Slot.fromNameOrNull(name) ?: error("unknown slot $name in capability registry")

        private fun grant(name: String): Grant =
            runCatching { Grant.valueOf(name) }.getOrElse { error("unknown grant $name in capability registry") }

        private fun parseValue(v: JsonValue): Value {
            val o = v as JsonValue.Obj
            require(o.entries.size == 1) { "capability value must have exactly one tag" }
            val (tag, body) = o.entries.entries.first()
            return when (tag) {
                "text" -> Value.Text((body as JsonValue.Str).value)
                "channel" -> Value.Channel(app.maya.contracts.MessageChannel.valueOf((body as JsonValue.Str).value))
                "place" -> when ((body as JsonValue.Str).value) {
                    "SavedHome" -> Value.Place(app.maya.contracts.PlaceRef.SavedHome)
                    "SavedWork" -> Value.Place(app.maya.contracts.PlaceRef.SavedWork)
                    else -> error("unknown place $body")
                }
                "app" -> Value.App(parseAppRef(body as JsonValue.Obj))
                "page" -> Value.Page(
                    SettingsPage.fromNameOrNull((body as JsonValue.Str).value) ?: error("unknown page $body"),
                )
                "flag" -> Value.Flag((body as JsonValue.Bool).value)
                "level" -> Value.Level((body as JsonValue.IntNum).value.toInt())
                else -> error("unknown capability value tag $tag")
            }
        }

        private fun parseAppRef(o: JsonValue.Obj): app.maya.contracts.AppRef = app.maya.contracts.AppRef(
            pkg = (o.entries["pkg"] as? JsonValue.Str)?.value.orEmpty(),
            label = (o.entries["label"] as? JsonValue.Str)?.value.orEmpty(),
            modelId = (o.entries["modelId"] as? JsonValue.Str)?.value,
        )

        private fun parseSettingsPages(json: String): List<SettingsPage> {
            val rows = (Json.parse(json) as JsonValue.Obj).entries.getValue("pages") as JsonValue.Arr
            val pages = rows.items.map { item ->
                val id = ((item as JsonValue.Obj).entries.getValue("id") as JsonValue.Str).value
                SettingsPage.fromNameOrNull(id) ?: error("unknown settings page $id")
            }
            return pages
        }

        private fun readResource(path: String): String {
            val stream = CapabilityRegistry::class.java.getResourceAsStream(path)
                ?: error("missing classpath resource $path")
            return stream.use { it.readBytes().toString(Charsets.UTF_8) }
        }

        private fun JsonValue.Obj.str(key: String): String = (entries.getValue(key) as JsonValue.Str).value
    }
}
