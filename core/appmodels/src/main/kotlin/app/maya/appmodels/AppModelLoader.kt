package app.maya.appmodels

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.canonical
import app.maya.screen.selector.Selector
import app.maya.screen.selector.SelectorParser
import java.security.MessageDigest

/**
 * Parses and validates app model JSON. Base design §5.2 (compiled app models) and schema §3.
 *
 * [parse] throws [IllegalArgumentException] with `<modelId>: <field>: <reason>` on any schema or
 * validation failure; nothing is silently ignored.
 */
object AppModelLoader {
    private val ID = Regex("[a-z0-9_]+")

    /** Fields base design §5.2 removed; a model containing any of them is rejected. */
    private val REMOVED_FIELDS = setOf("schemaVersion", "safety", "successState", "successAllOf")

    /** The raw/live tree contract key is also rejected. */
    private val TREE_KEY = "tree"
    private val TREE_VALUES = setOf("raw", "live")

    private val STEP_OPS = setOf(
        "open_app", "open_link", "tap", "type", "scroll", "back", "wait_state", "assert_state",
        "read_text", "read_rows", "ask_user", "confirm", "delegate_no_ui", "stop",
        "pick_row", "scroll_until", "settle", "enter_digits", "escape", "verify", "launch_link",
    )
    private val TAP_MODES = setOf("auto", "click", "gesture")
    private val ON_FAILS = setOf("retry_once", "fallback_agent", "ask_user", "fail")
    private val HANDLER_KINDS = setOf("api", "intent", "deep_link", "notification_action", "qs_tile")
    private val PREFLIGHTS = setOf(
        "enabled_package", "resolve_activity", "notification_access", "location_enabled",
        "active_media_session",
    )
    private val TRAP_ACTIONS = setOf("tap", "back")
    private val TRAP_FIELDS = setOf("id", "whenState", "match", "action", "target", "forbidWhen", "onlyWhenSlot")
    private val PARSER_TYPES = setOf("money", "int", "duration", "text")
    private val MATCH_MODES = setOf("token", "exact", "index")
    private val EVIDENCE = setOf("screen", "media_session", "api")
    private val SLOT_TYPES = setOf("string", "int", "bool", "enum")
    private val TARGET_OPS = setOf("tap", "type", "scroll", "read_text", "read_rows", "pick_row")

    /** Parses [json], validates it against schema §3 plus the §5.2 amendments, returns the model. */
    fun parse(json: String, expectedId: String? = null): AppModel {
        val root = Json.parse(json)
        val obj = root as? JsonValue.Obj ?: fail("", "<root>", "must be a JSON object")
        val id = requireString(obj, "id", "")
        if (!ID.matches(id)) fail(id, "id", "must match [a-z0-9_]+")
        if (expectedId != null && expectedId != id) fail(id, "id", "expected '$expectedId'")
        rejectRemovedFields(obj, id)

        val displayName = requireString(obj, "displayName", id)
        val packages = requireStringList(obj, "packages", id).takeIf { it.isNotEmpty() }
            ?: fail(id, "packages", "must be non-empty")
        val aliases = optionalStringList(obj, "aliases", id)
        val selectors = stringMap(obj, "selectors", id).takeIf { it.isNotEmpty() }
            ?: fail(id, "selectors", "must be non-empty")
        val compiledSelectors = compileSelectorMap(id, selectors)

        val states = stateList(obj, "states", id, required = true)
        val traps = trapList(obj, "traps", id)
        val noUiHandlers = handlerList(obj, "noUiHandlers", id)
        val flows = flowList(obj, "flows", id)
        val variants = variantList(obj, "variants", id)
        val overlays = stringMapNullable(obj, "overlays", id)
        val pii = optionalStringList(obj, "pii", id)
        val allowedHandoffPackages = optionalStringList(obj, "allowedHandoffPackages", id)
        val gestureOnly = optionalStringList(obj, "gestureOnly", id)
        val vocabularies = vocabularies(obj, id)
        val parsers = parserList(obj, "parsers", id)
        val inputs = inputMap(obj, "inputs", id)
        val hazards = hazards(obj, "hazards", id)
        val fixtures = optionalStringList(obj, "fixtures", id)
        val unverifiedVariants = optionalStringList(obj, "unverifiedVariants", id)

        val stateIds = states.map { it.id }.toSet()
        val parserIds = parsers.map { it.id }.toSet()

        validatePredicates(id, states, traps, variants, hazards, overlays, pii, gestureOnly, inputs, selectors)
        validateReferences(id, stateIds, parserIds, traps, noUiHandlers, flows, variants, unverifiedVariants, selectors)
        validateHazards(id, flows, hazards)
        validateFixtures(id, states, variants, fixtures)

        return AppModel(
            id = id,
            displayName = displayName,
            packages = packages,
            aliases = aliases,
            selectors = selectors,
            compiledSelectors = compiledSelectors,
            states = states,
            traps = traps,
            noUiHandlers = noUiHandlers,
            flows = flows,
            variants = variants,
            overlays = overlays,
            pii = pii,
            allowedHandoffPackages = allowedHandoffPackages,
            gestureOnly = gestureOnly,
            vocabularies = vocabularies,
            parsers = parsers,
            inputs = inputs,
            hazards = hazards,
            fixtures = fixtures,
            unverifiedVariants = unverifiedVariants,
            modelHash = modelHash(root),
        )
    }

    /**
     * SHA-256 hex digest of the contracts `canonical()` JSON of the parsed model document.
     *
     * Canonical JSON sorts object keys, NFC-normalises strings and writes shortest round-trip
     * numbers, so the digest is byte-identical on the JVM and on the device. The digest covers the
     * whole document, so identical model text always yields the same hash and any change to it
     * yields a different hash.
     */
    fun modelHash(document: JsonValue): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(document.canonical().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun rejectRemovedFields(obj: JsonValue.Obj, id: String) {
        for (key in obj.entries.keys) {
            if (key in REMOVED_FIELDS) fail(id, key, "removed by base design §5.2")
            if (key == TREE_KEY) {
                val value = (obj.entries[key] as? JsonValue.Str)?.value
                if (value == null || value in TREE_VALUES) fail(id, key, "raw/live tree contract removed")
            }
        }
        (obj.entries["states"] as? JsonValue.Arr)?.items?.forEach { item ->
            val s = item as? JsonValue.Obj ?: return@forEach
            for (key in REMOVED_FIELDS) if (key in s.entries) fail(id, "states.$key", "removed by base design §5.2")
        }
    }

    // ---- typed readers -------------------------------------------------------------------------

    private fun requireString(obj: JsonValue.Obj, key: String, id: String): String =
        (obj.entries[key] as? JsonValue.Str)?.value?.trim()?.takeIf { it.isNotEmpty() }
            ?: fail(id, key, "required non-empty string")

    private fun optString(obj: JsonValue.Obj, key: String, id: String): String? {
        val v = obj.entries[key] ?: return null
        if (v is JsonValue.Null) return null
        return (v as? JsonValue.Str)?.value?.trim()
    }

    private fun requireStringList(obj: JsonValue.Obj, key: String, id: String): List<String> {
        val arr = obj.entries[key] as? JsonValue.Arr ?: fail(id, key, "required array of strings")
        return arr.items.mapIndexed { i, item ->
            (item as? JsonValue.Str)?.value?.trim()?.takeIf { it.isNotEmpty() }
                ?: fail(id, "$key[$i]", "must be a non-empty string")
        }
    }

    private fun optionalStringList(obj: JsonValue.Obj, key: String, id: String): List<String> =
        optArr(obj, key, id).mapIndexed { i, item ->
            (item as? JsonValue.Str)?.value?.trim()?.takeIf { it.isNotEmpty() }
                ?: fail(id, "$key[$i]", "must be a non-empty string")
        }

    private fun stringMap(obj: JsonValue.Obj, key: String, id: String): Map<String, String> =
        stringMapNullable(obj, key, id)

    /** Reads an already-selected JSON object as a string map; [field] is the error field prefix. */
    private fun stringMapEntries(map: JsonValue.Obj, field: String, id: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((name, raw) in map.entries) {
            out[name] = (raw as? JsonValue.Str)?.value?.trim()?.takeIf { it.isNotEmpty() }
                ?: fail(id, "$field.$name", "must be a non-empty string")
        }
        return out
    }

    private fun stringMapNullable(obj: JsonValue.Obj, key: String, id: String): Map<String, String> {
        val value = obj.entries[key] ?: return emptyMap()
        if (value is JsonValue.Null) return emptyMap()
        val map = value as? JsonValue.Obj ?: fail(id, key, "must be a JSON object")
        val out = LinkedHashMap<String, String>()
        for ((name, raw) in map.entries) {
            out[name] = (raw as? JsonValue.Str)?.value?.trim()?.takeIf { it.isNotEmpty() }
                ?: fail(id, "$key.$name", "must be a non-empty string")
        }
        return out
    }

    private fun optLong(obj: JsonValue.Obj, key: String, id: String): Long? {
        val v = obj.entries[key] ?: return null
        if (v is JsonValue.Null) return null
        return (v as? JsonValue.IntNum)?.value?.toLong() ?: fail(id, key, "must be an integer")
    }

    private fun optInt(obj: JsonValue.Obj, key: String, id: String): Int? {
        val v = optLong(obj, key, id) ?: return null
        if (v < Int.MIN_VALUE || v > Int.MAX_VALUE) fail(id, key, "must be an integer")
        return v.toInt()
    }

    private fun optBool(obj: JsonValue.Obj, key: String, id: String): Boolean? {
        val v = obj.entries[key] ?: return null
        if (v is JsonValue.Null) return null
        return (v as? JsonValue.Bool)?.value ?: fail(id, key, "must be a boolean")
    }

    private fun optObj(obj: JsonValue.Obj, key: String, id: String): JsonValue.Obj? {
        val v = obj.entries[key] ?: return null
        if (v is JsonValue.Null) return null
        return v as? JsonValue.Obj ?: fail(id, key, "must be a JSON object")
    }

    private fun optArr(obj: JsonValue.Obj, key: String, id: String): List<JsonValue> {
        val v = obj.entries[key] ?: return emptyList()
        if (v is JsonValue.Null) return emptyList()
        return (v as? JsonValue.Arr)?.items ?: fail(id, key, "must be a JSON array")
    }

    // ---- section readers -----------------------------------------------------------------------

    private fun compileSelectorMap(id: String, selectors: Map<String, String>): Map<String, Selector> =
        selectors.mapValues { (name, raw) ->
            try {
                SelectorParser.parse(raw)
            } catch (e: IllegalArgumentException) {
                fail(id, "selectors.$name", e.message ?: "invalid selector")
            }
        }

    private fun predicate(item: JsonValue, id: String, field: String): Predicate {
        val obj = item as? JsonValue.Obj ?: fail(id, field, "predicate must be an object")
        val selector = requireString(obj, "selector", id)
        val minCount = optInt(obj, "minCount", id) ?: 1
        val maxCount = optInt(obj, "maxCount", id)
        if (minCount < 0) fail(id, "$field.minCount", "must be >= 0")
        if (maxCount != null && maxCount < minCount) fail(id, "$field.maxCount", "must be >= minCount")
        return Predicate(selector, minCount, maxCount, optBool(obj, "visible", id) ?: false)
    }

    private fun predicateList(obj: JsonValue.Obj, key: String, id: String, field: String): List<Predicate> =
        optArr(obj, key, id).mapIndexed { i, item -> predicate(item, id, "$field.$key[$i]") }

    private fun stateList(obj: JsonValue.Obj, key: String, id: String, required: Boolean): List<StateDef> {
        val items = optArr(obj, key, id)
        if (required && items.isEmpty()) fail(id, key, "must be non-empty")
        val out = items.mapIndexed { i, item ->
            val s = item as? JsonValue.Obj ?: fail(id, "$key[$i]", "state must be an object")
            val sid = requireString(s, "id", id)
            val field = "$key.$sid"
            val allOf = predicateList(s, "allOf", id, field)
            val anyOf = optArr(s, "anyOf", id).mapIndexed { j, set ->
                val arr = set as? JsonValue.Arr ?: fail(id, "$field.anyOf[$j]", "must be an array of predicates")
                val set = arr.items.mapIndexed { k, p -> predicate(p, id, "$field.anyOf[$j][$k]") }
                if (set.isEmpty()) fail(id, "$field.anyOf[$j]", "alternative set must be non-empty")
                set
            }
            if (allOf.isEmpty() && anyOf.isEmpty()) fail(id, "$field.allOf", "must be non-empty unless anyOf is non-empty")
            StateDef(sid, optString(s, "activity", id), allOf, anyOf, predicateList(s, "noneOf", id, field))
        }
        val seen = HashSet<String>()
        for (s in out) if (!seen.add(s.id)) fail(id, "$key.${s.id}", "duplicate state id")
        return out
    }

    private fun trapList(obj: JsonValue.Obj, key: String, id: String): List<TrapDef> {
        val out = optArr(obj, key, id).mapIndexed { i, item ->
            val t = item as? JsonValue.Obj ?: fail(id, "$key[$i]", "trap must be an object")
            val tid = requireString(t, "id", id)
            val field = "$key.$tid"
            for (name in t.entries.keys) {
                if (name !in TRAP_FIELDS) fail(id, "$field.$name", "unknown trap field")
            }
            val action = requireString(t, "action", id)
            if (action !in TRAP_ACTIONS) fail(id, "$field.action", "must be tap or back")
            val target = optString(t, "target", id)
            if (action == "tap" && target == null) fail(id, "$field.target", "required when action is tap")
            TrapDef(
                id = tid,
                whenState = optString(t, "whenState", id),
                match = predicate(t.entries["match"] ?: fail(id, "$field.match", "required predicate"), id, "$field.match"),
                action = action,
                target = target,
                forbidWhen = optString(t, "forbidWhen", id),
                onlyWhenSlot = stringMap(t, "onlyWhenSlot", id),
            )
        }
        val seen = HashSet<String>()
        for (t in out) if (!seen.add(t.id)) fail(id, "$key.${t.id}", "duplicate trap id")
        return out
    }

    private fun handlerList(obj: JsonValue.Obj, key: String, id: String): List<NoUiHandler> {
        val out = optArr(obj, key, id).mapIndexed { i, item ->
            val h = item as? JsonValue.Obj ?: fail(id, "$key[$i]", "handler must be an object")
            val hid = requireString(h, "id", id)
            val field = "$key.$hid"
            val capability = requireString(h, "capability", id)
            val kind = requireString(h, "kind", id)
            if (kind !in HANDLER_KINDS) fail(id, "$field.kind", "must be one of $HANDLER_KINDS")
            val preflight = optArr(h, "preflight", id).mapIndexed { j, p ->
                val value = (p as? JsonValue.Str)?.value?.trim() ?: fail(id, "$field.preflight[$j]", "must be a string")
                if (value !in PREFLIGHTS) fail(id, "$field.preflight[$j]", "unknown preflight '$value'")
                value
            }
            NoUiHandler(
                id = hid,
                capability = capability,
                kind = kind,
                action = optString(h, "action", id),
                uriTemplate = optString(h, "uriTemplate", id),
                packageMode = optString(h, "packageMode", id) ?: "resolved",
                preflight = preflight,
                verify = optString(h, "verify", id),
            )
        }
        val seen = HashSet<String>()
        for (h in out) if (!seen.add(h.id)) fail(id, "$key.${h.id}", "duplicate handler id")
        return out
    }

    private fun flowList(obj: JsonValue.Obj, key: String, id: String): List<FlowDef> {
        val items = optArr(obj, key, id)
        if (items.isEmpty()) fail(id, key, "at least one flow is required")
        val out = items.mapIndexed { i, item ->
            val f = item as? JsonValue.Obj ?: fail(id, "$key[$i]", "flow must be an object")
            val fid = requireString(f, "id", id)
            val field = "$key.$fid"
            for (removed in listOf("successState", "successAllOf")) {
                if (f.entries.containsKey(removed)) fail(id, "$field.$removed", "removed by base design §5.2")
            }
            val slots = optArr(f, "slots", id).mapIndexed { j, s ->
                val so = s as? JsonValue.Obj ?: fail(id, "$field.slots[$j]", "slot must be an object")
                val name = requireString(so, "name", id)
                val type = optString(so, "type", id) ?: "string"
                if (type !in SLOT_TYPES) fail(id, "$field.slots.$name.type", "must be one of $SLOT_TYPES")
                val values = optionalStringList(so, "values", id)
                if (type == "enum" && values.isEmpty()) fail(id, "$field.slots.$name.values", "enum needs values")
                SlotDef(name, optBool(so, "required", id) ?: false, type, values)
            }
            val steps = stepList(f, field, id)
            val postconditions = postconditionList(f, field, id)
            if (postconditions.isEmpty()) fail(id, "$field.postconditions", "at least one postcondition is required")
            FlowDef(
                id = fid,
                description = requireString(f, "description", id),
                slots = slots,
                utteranceExamples = optionalStringList(f, "utteranceExamples", id),
                entryStates = optionalStringList(f, "entryStates", id),
                steps = steps,
                milestones = milestoneList(f, field, id, steps),
                postconditions = postconditions,
                maxStepFailures = optInt(f, "maxStepFailures", id) ?: 2,
            ).also { flow ->
                if (flow.maxStepFailures < 1) fail(id, "$field.maxStepFailures", "must be >= 1")
                val slotNames = slots.map { it.name }.toSet()
                for (step in steps) {
                    val missing = step.skipIfMissingSlot
                    if (missing != null && missing !in slotNames) {
                        fail(id, "$field.steps.${step.id}.skipIfMissingSlot", "unknown slot '$missing'")
                    }
                }
            }
        }
        val seen = HashSet<String>()
        for (flow in out) if (!seen.add(flow.id)) fail(id, "$key.${flow.id}", "duplicate flow id")
        return out
    }

    private fun stepList(flow: JsonValue.Obj, flowField: String, id: String): List<FlowStepDef> {
        val out = optArr(flow, "steps", id).mapIndexed { i, item ->
            val s = item as? JsonValue.Obj ?: fail(id, "$flowField.steps[$i]", "step must be an object")
            val sid = requireString(s, "id", id)
            val field = "$flowField.steps.$sid"
            val op = requireString(s, "op", id)
            if (op !in STEP_OPS) fail(id, "$field.op", "unknown op '$op'")
            val tapMode = optString(s, "tapMode", id) ?: "auto"
            if (tapMode !in TAP_MODES) fail(id, "$field.tapMode", "must be one of $TAP_MODES")
            val onFail = optString(s, "onFail", id) ?: "retry_once"
            if (onFail !in ON_FAILS) fail(id, "$field.onFail", "must be one of $ON_FAILS")
            val timeoutMs = optLong(s, "timeoutMs", id) ?: 5000L
            if (timeoutMs < 300L || timeoutMs > 15000L) fail(id, "$field.timeoutMs", "must be 300..15000")
            val by = optObj(s, "by", id)?.let { pickRowBy(it, id, "$field.by", op) }
            val target = optString(s, "target", id)
            val row = optString(s, "row", id)
            if (op in TARGET_OPS && target == null && row == null) {
                fail(id, "$field.target", "required for op '$op'")
            }
            if (op == "pick_row" && by == null && optString(s, "parser", id) == null) {
                fail(id, "$field.by", "pick_row needs a parser or by.parser")
            }
            if (op == "read_rows" && optString(s, "parser", id) == null) fail(id, "$field.parser", "read_rows needs a parser")
            val postcondition = optString(s, "postcondition", id)
            val max = optInt(s, "max", id)
            if (max != null && max < 1) fail(id, "$field.max", "must be >= 1")
            val maxMs = optInt(s, "maxMs", id)
            if (maxMs != null && maxMs < 300) fail(id, "$field.maxMs", "must be >= 300")
            val quietMs = optInt(s, "quietMs", id)
            if (quietMs != null && (quietMs < 150 || quietMs > 1500)) fail(id, "$field.quietMs", "must be 150..1500")
            FlowStepDef(
                id = sid,
                op = op,
                preState = optString(s, "preState", id),
                target = target,
                value = optString(s, "value", id),
                expectState = optString(s, "expectState", id),
                timeoutMs = timeoutMs,
                skipIfState = optString(s, "skipIfState", id),
                skipIfMissingSlot = optString(s, "skipIfMissingSlot", id),
                onFail = onFail,
                tapMode = tapMode,
                row = row,
                fields = optionalStringList(s, "fields", id),
                parser = optString(s, "parser", id),
                into = optString(s, "into", id),
                max = max,
                container = optString(s, "container", id),
                quietMs = quietMs,
                maxMs = maxMs,
                strategy = optString(s, "strategy", id),
                keypad = optString(s, "keypad", id),
                line = optString(s, "line", id),
                readBack = optBool(s, "readBack", id) ?: false,
                postcondition = postcondition,
                uriTemplate = optString(s, "uriTemplate", id),
                packageMode = optString(s, "packageMode", id),
                by = by,
            )
        }
        val seen = HashSet<String>()
        for (step in out) if (!seen.add(step.id)) fail(id, "$flowField.steps.${step.id}", "duplicate step id")
        return out
    }

    private fun pickRowBy(by: JsonValue.Obj, id: String, field: String, op: String): PickRowBy {
        if (op != "pick_row") fail(id, field, "only pick_row uses by")
        val matchMode = optString(by, "matchMode", id) ?: "token"
        if (matchMode !in MATCH_MODES) fail(id, "$field.matchMode", "must be one of $MATCH_MODES")
        return PickRowBy(
            parser = requireString(by, "parser", id),
            field = requireString(by, "field", id),
            equals = requireString(by, "equals", id),
            matchMode = matchMode,
        )
    }

    private fun milestoneList(flow: JsonValue.Obj, flowField: String, id: String, steps: List<FlowStepDef>): List<MilestoneDef> {
        val stepIds = steps.map { it.id }.toSet()
        val out = optArr(flow, "milestones", id).mapIndexed { i, item ->
            val m = item as? JsonValue.Obj ?: fail(id, "$flowField.milestones[$i]", "milestone must be an object")
            val mid = requireString(m, "id", id)
            val field = "$flowField.milestones.$mid"
            val reached = predicateList(m, "reached", id, field)
            if (reached.isEmpty()) fail(id, "$field.reached", "must be non-empty")
            val mSteps = optionalStringList(m, "steps", id)
            for (s in mSteps) if (s !in stepIds) fail(id, "$field.steps", "unknown step '$s'")
            val budget = optInt(m, "agentBudget", id) ?: 1
            if (budget < 1 || budget > 4) fail(id, "$field.agentBudget", "must be 1..4")
            MilestoneDef(mid, reached, mSteps, optBool(m, "agentAllowed", id) ?: false, budget)
        }
        val seen = HashSet<String>()
        for (m in out) if (!seen.add(m.id)) fail(id, "$flowField.milestones.${m.id}", "duplicate milestone id")
        return out
    }

    private fun postconditionList(flow: JsonValue.Obj, flowField: String, modelId: String): List<PostconditionDef> {
        val out = optArr(flow, "postconditions", modelId).mapIndexed { i, item ->
            val p = item as? JsonValue.Obj ?: fail(modelId, "$flowField.postconditions[$i]", "postcondition must be an object")
            val pid = requireString(p, "id", modelId)
            val field = "$flowField.postconditions.$pid"
            val allOf = predicateList(p, "allOf", modelId, field)
            if (allOf.isEmpty()) fail(modelId, "$field.allOf", "must be non-empty")
            val evidence = requireString(p, "evidence", modelId)
            if (evidence !in EVIDENCE) fail(modelId, "$field.evidence", "must be one of $EVIDENCE")
            PostconditionDef(pid, allOf, optString(p, "parser", modelId), evidence)
        }
        val seen = HashSet<String>()
        for (p in out) if (!seen.add(p.id)) fail(modelId, "$flowField.postconditions.${p.id}", "duplicate postcondition id")
        return out
    }

    private fun variantList(obj: JsonValue.Obj, key: String, id: String): List<VariantDef> {
        val out = optArr(obj, key, id).mapIndexed { i, item ->
            val v = item as? JsonValue.Obj ?: fail(id, "$key[$i]", "variant must be an object")
            val keyName = optString(v, "key", id) ?: optString(v, "id", id) ?: fail(id, "$key[$i].key", "required")
            val field = "$key.$keyName"
            val markers = predicateList(v, "markers", id, field)
            val oem = optString(v, "oem", id)
            val range = optString(v, "appVersionRange", id)
            if (markers.isEmpty() && oem == null && range == null) {
                fail(id, field, "needs markers, oem or appVersionRange")
            }
            val overridesObj = optObj(v, "selectorsOverride", id)
            val overrides = if (overridesObj == null) emptyMap() else stringMapEntries(overridesObj, "$field.selectorsOverride", id)
            val statesOverride = optObj(v, "statesOverride", id)?.let { stateList(it, "statesOverride", id, false) }
                ?: emptyList<StateDef>()
            for (raw in overrides.values) {
                try { SelectorParser.parse(raw) } catch (e: IllegalArgumentException) {
                    fail(id, "$field.selectorsOverride", e.message ?: "invalid selector")
                }
            }
            VariantDef(keyName, markers, oem, range, overrides, statesOverride)
        }
        val seen = HashSet<String>()
        for (v in out) if (!seen.add(v.key)) fail(id, "$key.${v.key}", "duplicate variant key")
        return out
    }

    private fun vocabularies(obj: JsonValue.Obj, id: String): Map<String, List<String>> {
        val map = optObj(obj, "vocabularies", id) ?: return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        for ((name, raw) in map.entries) {
            val arr = raw as? JsonValue.Arr ?: fail(id, "vocabularies.$name", "must be an array of strings")
            out[name] = arr.items.mapIndexed { i, item ->
                (item as? JsonValue.Str)?.value?.trim()?.takeIf { it.isNotEmpty() }
                    ?: fail(id, "vocabularies.$name[$i]", "must be a non-empty string")
            }
        }
        return out
    }

    private fun parserList(obj: JsonValue.Obj, key: String, id: String): List<ParserDef> {
        val out = optArr(obj, key, id).mapIndexed { i, item ->
            val p = item as? JsonValue.Obj ?: fail(id, "$key[$i]", "parser must be an object")
            val pid = requireString(p, "id", id)
            val field = "$key.$pid"
            val pattern = requireString(p, "pattern", id)
            val compiled = try {
                Regex(pattern)
            } catch (e: RuntimeException) {
                fail(id, "$field.pattern", e.message ?: "invalid regex")
            }
            val groups = Regex("\\(\\?<([A-Za-z][A-Za-z0-9]*)>").findAll(pattern)
                .map { it.groupValues[1] }.toSet()
            val types = stringMap(p, "types", id)
            for ((group, type) in types) {
                if (group !in groups) fail(id, "$field.types.$group", "not a named group of the pattern")
                val base = type.substringBefore(':')
                if (base !in PARSER_TYPES) fail(id, "$field.types.$group", "unknown type '$type'")
                if (base == "bool" && type.substringAfter(':', "").isBlank()) {
                    fail(id, "$field.types.$group", "bool type needs a literal, bool:<lit>")
                }
            }
            ParserDef(pid, requireString(p, "appliesTo", id), pattern, types)
        }
        val seen = HashSet<String>()
        for (p in out) if (!seen.add(p.id)) fail(id, "$key.${p.id}", "duplicate parser id")
        return out
    }

    private fun inputMap(obj: JsonValue.Obj, key: String, id: String): Map<String, InputDef> {
        val map = optObj(obj, key, id) ?: return emptyMap()
        val out = LinkedHashMap<String, InputDef>()
        for ((target, raw) in map.entries) {
            val i = raw as? JsonValue.Obj ?: fail(id, "$key.$target", "must be an object")
            val strategies = optionalStringList(i, "strategies", id)
            if (strategies.isEmpty()) fail(id, "$key.$target.strategies", "must be non-empty")
            val minChars = optInt(i, "minChars", id) ?: 1
            if (minChars < 1) fail(id, "$key.$target.minChars", "must be >= 1")
            out[target] = InputDef(strategies, minChars, optString(i, "verify", id))
        }
        return out
    }

    private fun hazards(obj: JsonValue.Obj, key: String, id: String): Hazards {
        val h = optObj(obj, key, id) ?: return Hazards(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        return Hazards(
            blocked = optionalStringList(h, "blocked", id),
            confirmBefore = optionalStringList(h, "confirmBefore", id),
            irreversible = optionalStringList(h, "irreversible", id),
            neverDismiss = optionalStringList(h, "neverDismiss", id),
            requireYesFor = optionalStringList(h, "requireYesFor", id),
        )
    }

    // ---- whole-model rules ---------------------------------------------------------------------

    private fun validatePredicates(
        id: String,
        states: List<StateDef>,
        traps: List<TrapDef>,
        variants: List<VariantDef>,
        hazards: Hazards,
        overlays: Map<String, String>,
        pii: List<String>,
        gestureOnly: List<String>,
        inputs: Map<String, InputDef>,
        selectors: Map<String, String>,
    ) {
        fun check(field: String, raw: String) {
            if (raw.startsWith("@")) {
                val name = raw.removePrefix("@")
                if (name !in selectors) fail(id, field, "unknown selector reference '@$name'")
            } else {
                try { SelectorParser.parse(raw) } catch (e: IllegalArgumentException) {
                    fail(id, field, e.message ?: "invalid selector")
                }
            }
        }
        states.forEach { s ->
            s.allOf.forEach { check("states.${s.id}.allOf", it.selector) }
            s.anyOf.forEachIndexed { i, set -> set.forEach { check("states.${s.id}.anyOf[$i]", it.selector) } }
            s.noneOf.forEach { check("states.${s.id}.noneOf", it.selector) }
        }
        traps.forEach { t ->
            check("traps.${t.id}.match", t.match.selector)
            t.target?.let { check("traps.${t.id}.target", it) }
            t.forbidWhen?.let { if (it.startsWith("@")) check("traps.${t.id}.forbidWhen", it) }
        }
        variants.forEach { v ->
            v.markers.forEach { check("variants.${v.key}.markers", it.selector) }
            v.statesOverride.forEach { s ->
                s.allOf.forEach { check("variants.${v.key}.statesOverride.${s.id}", it.selector) }
            }
        }
        hazards.blocked.forEach { check("hazards.blocked", it) }
        hazards.confirmBefore.forEach { check("hazards.confirmBefore", it) }
        hazards.neverDismiss.forEach { check("hazards.neverDismiss", it) }
        hazards.requireYesFor.forEach { check("hazards.requireYesFor", it) }
        overlays.forEach { (name, raw) -> check("overlays.$name", raw) }
        pii.forEach { check("pii", it) }
        gestureOnly.forEach { check("gestureOnly", it) }
        inputs.forEach { (sel, _) -> check("inputs.$sel", sel) }
    }

    private fun validateReferences(
        id: String,
        stateIds: Set<String>,
        parserIds: Set<String>,
        traps: List<TrapDef>,
        handlers: List<NoUiHandler>,
        flows: List<FlowDef>,
        variants: List<VariantDef>,
        unverified: List<String>,
        selectors: Map<String, String>,
    ) {
        fun checkState(field: String, state: String?) {
            if (state != null && state !in stateIds) fail(id, field, "unknown state '$state'")
        }
        fun checkSelectorRef(field: String, raw: String) {
            if (raw.startsWith("@")) {
                val name = raw.removePrefix("@")
                if (name !in selectors) fail(id, field, "unknown selector reference '$raw'")
            } else {
                try { SelectorParser.parse(raw) } catch (e: IllegalArgumentException) {
                    fail(id, field, e.message ?: "invalid selector")
                }
            }
        }
        traps.forEach { t ->
            checkState("traps.${t.id}.whenState", t.whenState)
            t.forbidWhen?.takeUnless { it.startsWith("@") }?.let { checkState("traps.${t.id}.forbidWhen", it) }
        }
        handlers.forEach { h ->
            val verify = h.verify
            if (verify != null && verify != "activity_foreground" && verify != "none" && verify !in stateIds) {
                fail(id, "noUiHandlers.${h.id}.verify", "unknown verify '$verify'")
            }
        }
        for (v in variants) {
            for (s in v.statesOverride) if (s.id !in stateIds) fail(id, "variants.${v.key}.statesOverride.${s.id}", "unknown state")
        }
        val usedStates = HashSet<String>()
        flows.forEach { flow ->
            val field = "flows.${flow.id}"
            for (s in flow.entryStates) { checkState("$field.entryStates", s); usedStates += s }
            for (m in flow.milestones) for (p in m.reached) checkSelectorRef("$field.milestones.${m.id}.reached", p.selector)
            for (p in flow.postconditions) {
                p.parser?.let { if (it !in parserIds) fail(id, "$field.postconditions.${p.id}.parser", "unknown parser '$it'") }
                for (pred in p.allOf) checkSelectorRef("$field.postconditions.${p.id}.allOf", pred.selector)
            }
            for (step in flow.steps) {
                val sf = "$field.steps.${step.id}"
                checkState("$sf.preState", step.preState)
                checkState("$sf.expectState", step.expectState)
                checkState("$sf.skipIfState", step.skipIfState)
                listOf(step.preState, step.expectState, step.skipIfState).filterNotNull().forEach { usedStates += it }
                step.parser?.let { if (it !in parserIds) fail(id, "$sf.parser", "unknown parser '$it'") }
                step.by?.parser?.let { if (it !in parserIds) fail(id, "$sf.by.parser", "unknown parser '$it'") }
                step.postcondition?.let { pc ->
                    if (flow.postconditions.none { it.id == pc }) fail(id, "$sf.postcondition", "unknown postcondition '$pc'")
                }
                step.target?.let { checkSelectorRef("$sf.target", it) }
                step.row?.let { checkSelectorRef("$sf.row", it) }
                step.container?.let { checkSelectorRef("$sf.container", it) }
            }
        }
        val knownKeys = stateIds + variants.map { it.key }.toSet()
        for (key in unverified) {
            if (key !in knownKeys) fail(id, "unverifiedVariants", "unknown state or variant '$key'")
            if (key in usedStates) fail(id, "unverifiedVariants", "flow targets unverified '$key'")
        }
    }

    private fun validateHazards(id: String, flows: List<FlowDef>, hazards: Hazards) {
        val blocked = hazards.blocked.toSet()
        for (flow in flows) for (step in flow.steps) {
            val target = step.target ?: step.row
            if (target != null && target in blocked) {
                fail(id, "flows.${flow.id}.steps.${step.id}.target", "targets blocked selector '$target'")
            }
        }
    }

    private fun validateFixtures(id: String, states: List<StateDef>, variants: List<VariantDef>, fixtures: List<String>) {
        if (fixtures.isEmpty()) fail(id, "fixtures", "at least one fixture per declared state is required")
        val covered = fixtures.toSet()
        for (state in states) {
            if (state.id !in covered) fail(id, "fixtures", "missing fixture for state '${state.id}'")
        }
        for (variant in variants) {
            if (variant.markers.isNotEmpty() && variant.key !in covered) {
                fail(id, "fixtures", "missing fixture for variant '${variant.key}'")
            }
        }
        // An anyOf alternative set needs its own fixture: fixture names use the state `<id>.<n>` or
        // the state id directly, so a single fixture never covers two alternatives.
        for (state in states) {
            if (state.anyOf.isEmpty()) continue
            for (i in state.anyOf.indices) {
                if ("${state.id}.$i" !in covered) {
                    fail(id, "states.${state.id}.anyOf[$i]", "alternative set has no fixture")
                }
            }
        }
    }

    private fun fail(modelId: String, field: String, reason: String): Nothing =
        throw IllegalArgumentException("$modelId: $field: $reason")
}
