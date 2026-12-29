package app.maya.buildlogic.codegen

import java.io.File

/**
 * Deterministic generator for the closed contract enums in `:core:contracts`.
 *
 * Sources of truth: `policy/intents.json` (`IntentId` and `Slot`) and
 * `policy/settings_pages.json` (`SettingsPage`). Generated files carry no timestamps,
 * preserve registry order, and reject unknown slot references and unknown settings page ids.
 */
object ContractCodegen {
    const val GENERATED_PACKAGE = "app.maya.contracts"

    private val identifier = Regex("[A-Z][A-Z0-9_]*")
    private val risks = setOf("NONE", "CONFIRM_EACH", "REFUSE")
    private val tiers = setOf("A", "B", "C")

    // Closed SettingsPage values from base design §3.3.
    private val knownSettingsPages = linkedSetOf(
        "BATTERY_SAVER",
        "LOCATION",
        "APPS",
        "WIFI",
        "BLUETOOTH",
        "DISPLAY",
        "LANGUAGE",
        "SECURITY",
        "HOTSPOT",
        "SOUND",
        "DATE",
        "ACCESSIBILITY",
    )

    /** Returns generated source paths (relative to the generated source root) mapped to file contents. */
    fun generate(intentsJson: String, settingsPagesJson: String): Map<String, String> {
        val intentsRoot = parseRoot(intentsJson, "policy/intents.json")
        val slots = parseSlots(intentsRoot)
        val intents = parseIntents(intentsRoot, slots)
        val pages = parseSettingsPages(settingsPagesJson)
        val basePath = GENERATED_PACKAGE.replace('.', '/') + "/"
        return linkedMapOf(
            basePath + "IntentId.kt" to renderEnum(
                name = "IntentId",
                ids = intents,
                doc = "Closed intent ids generated from `policy/intents.json`. Base design §3.3, §4.5.",
                source = "policy/intents.json",
            ),
            basePath + "Slot.kt" to renderEnum(
                name = "Slot",
                ids = slots,
                doc = "Closed slot ids generated from `policy/intents.json`. Base design §3.3, §4.1.",
                source = "policy/intents.json",
            ),
            basePath + "SettingsPage.kt" to renderEnum(
                name = "SettingsPage",
                ids = pages,
                doc = "Closed settings pages generated from `policy/settings_pages.json`. Base design §3.3, §5.7.",
                source = "policy/settings_pages.json",
            ),
        )
    }

    /**
     * Writes generated sources, skipping files whose bytes already match (idempotent).
     * When a generated enum file already exists, ids present in the previous file must remain
     * (append-only registry check), otherwise generation fails.
     */
    fun write(outputDir: File, files: Map<String, String>): List<File> {
        outputDir.mkdirs()
        val written = ArrayList<File>()
        for ((relativePath, content) in files) {
            val target = File(outputDir, relativePath)
            if (target.isFile) {
                val previous = target.readText()
                val removed = enumIds(previous).filterNot { it in enumIds(content) }
                if (removed.isNotEmpty()) {
                    throw IllegalArgumentException(
                        "${target.name}: append-only registry removed ids: ${removed.joinToString()}",
                    )
                }
            }
            target.parentFile.mkdirs()
            if (!target.isFile || target.readText() != content) target.writeText(content)
            written += target
        }
        return written
    }

    private fun parseRoot(json: String, source: String): CodegenJson.Obj {
        val parsed = CodegenJsonParser.parse(json)
        return parsed as? CodegenJson.Obj
            ?: throw IllegalArgumentException("$source: root must be a JSON object")
    }

    private fun parseSlots(root: CodegenJson.Obj): List<String> {
        val array = root.values["slots"] as? CodegenJson.Arr
            ?: throw IllegalArgumentException("policy/intents.json: slots: required array")
        val slots = ArrayList<String>()
        for (item in array.values) {
            val id = (item as? CodegenJson.Str)?.value
                ?: throw IllegalArgumentException("policy/intents.json: slots: expected string id")
            requireIdentifier(id, "policy/intents.json: slots")
            if (id in slots) throw IllegalArgumentException("policy/intents.json: slots: duplicate id $id")
            slots += id
        }
        if (slots.isEmpty()) throw IllegalArgumentException("policy/intents.json: slots: non-empty required")
        return slots
    }

    private fun parseIntents(root: CodegenJson.Obj, slots: List<String>): List<String> {
        val array = root.values["intents"] as? CodegenJson.Arr
            ?: throw IllegalArgumentException("policy/intents.json: intents: required array")
        val slotSet = slots.toSet()
        val intents = ArrayList<String>()
        for (item in array.values) {
            val row = item as? CodegenJson.Obj
                ?: throw IllegalArgumentException("policy/intents.json: intents: expected object")
            val id = (row.values["id"] as? CodegenJson.Str)?.value
                ?: throw IllegalArgumentException("policy/intents.json: intents: missing id")
            requireIdentifier(id, "policy/intents.json: intents")
            if (id in intents) throw IllegalArgumentException("policy/intents.json: intents: duplicate id $id")
            validateRisk(row, id)
            val tier = row.values["tier"]
            if (tier != null && tier != CodegenJson.Null) {
                val value = (tier as? CodegenJson.Str)?.value
                    ?: throw IllegalArgumentException("policy/intents.json: $id: tier: expected string or null")
                if (value !in tiers) throw IllegalArgumentException("policy/intents.json: $id: tier: unknown tier $value")
            }
            validateSlotGroups(row.values["requiredSlots"], id, slotSet)
            validateSlotList(row.values["optionalSlots"], id, slotSet)
            intents += id
        }
        if (intents.isEmpty()) throw IllegalArgumentException("policy/intents.json: intents: non-empty required")
        return intents
    }

    private fun validateRisk(row: CodegenJson.Obj, id: String) {
        val risk = (row.values["risk"] as? CodegenJson.Str)?.value
            ?: throw IllegalArgumentException("policy/intents.json: $id: risk: required string")
        if (risk !in risks) throw IllegalArgumentException("policy/intents.json: $id: risk: unknown value $risk")
        val speakerRisk = row.values["riskWhenSpeakerOn"]
        if (speakerRisk != null && speakerRisk != CodegenJson.Null) {
            val value = (speakerRisk as? CodegenJson.Str)?.value
                ?: throw IllegalArgumentException("policy/intents.json: $id: riskWhenSpeakerOn: expected string")
            if (value !in risks) {
                throw IllegalArgumentException("policy/intents.json: $id: riskWhenSpeakerOn: unknown value $value")
            }
        }
    }

    private fun validateSlotGroups(value: CodegenJson?, id: String, slots: Set<String>) {
        if (value == null || value == CodegenJson.Null) return
        val groups = value as? CodegenJson.Arr
            ?: throw IllegalArgumentException("policy/intents.json: $id: requiredSlots: expected array")
        for (group in groups.values) {
            val slotArray = group as? CodegenJson.Arr
                ?: throw IllegalArgumentException("policy/intents.json: $id: requiredSlots: expected array of arrays")
            if (slotArray.values.isEmpty()) {
                throw IllegalArgumentException("policy/intents.json: $id: requiredSlots: empty any-of group")
            }
            for (slot in slotArray.values) {
                val name = (slot as? CodegenJson.Str)?.value
                    ?: throw IllegalArgumentException("policy/intents.json: $id: requiredSlots: expected slot id")
                if (name !in slots) {
                    throw IllegalArgumentException("policy/intents.json: $id: requiredSlots: unknown slot id $name")
                }
            }
        }
    }

    private fun validateSlotList(value: CodegenJson?, id: String, slots: Set<String>) {
        if (value == null || value == CodegenJson.Null) return
        val array = value as? CodegenJson.Arr
            ?: throw IllegalArgumentException("policy/intents.json: $id: optionalSlots: expected array")
        for (slot in array.values) {
            val name = (slot as? CodegenJson.Str)?.value
                ?: throw IllegalArgumentException("policy/intents.json: $id: optionalSlots: expected slot id")
            if (name !in slots) {
                throw IllegalArgumentException("policy/intents.json: $id: optionalSlots: unknown slot id $name")
            }
        }
    }

    private fun parseSettingsPages(json: String): List<String> {
        val root = parseRoot(json, "policy/settings_pages.json")
        val array = root.values["pages"] as? CodegenJson.Arr
            ?: throw IllegalArgumentException("policy/settings_pages.json: pages: required array")
        val pages = ArrayList<String>()
        for (item in array.values) {
            val row = item as? CodegenJson.Obj
                ?: throw IllegalArgumentException("policy/settings_pages.json: pages: expected object")
            val id = (row.values["id"] as? CodegenJson.Str)?.value
                ?: throw IllegalArgumentException("policy/settings_pages.json: pages: missing id")
            requireIdentifier(id, "policy/settings_pages.json: pages")
            if (id !in knownSettingsPages) {
                throw IllegalArgumentException("policy/settings_pages.json: pages: unknown settings page id $id")
            }
            if (id in pages) throw IllegalArgumentException("policy/settings_pages.json: pages: duplicate id $id")
            pages += id
        }
        val missing = knownSettingsPages.filterNot { it in pages }
        if (missing.isNotEmpty()) {
            throw IllegalArgumentException(
                "policy/settings_pages.json: pages: missing closed ids ${missing.joinToString()}",
            )
        }
        return pages
    }

    private fun requireIdentifier(id: String, where: String) {
        if (!identifier.matches(id)) throw IllegalArgumentException("$where: invalid id '$id'")
    }

    private fun renderEnum(name: String, ids: List<String>, doc: String, source: String): String = buildString {
        append("// Generated by build-logic/codegen from ").append(source).append(". Do not edit by hand.\n")
        append("package ").append(GENERATED_PACKAGE).append("\n\n")
        append("/** ").append(doc).append(" */\n")
        append("enum class ").append(name).append(" {\n")
        for (id in ids) append("    ").append(id).append(",\n")
        append("    ;\n\n")
        append("    companion object {\n")
        append("        private val byName: Map<String, ").append(name).append("> = entries.associateBy { it.name }\n\n")
        append("        /** Returns the [").append(name).append("] whose registry id equals [name], or null when unknown. */\n")
        append("        fun fromNameOrNull(name: String): ").append(name).append("? = byName[name]\n")
        append("    }\n")
        append("}\n")
    }

    private fun enumIds(source: String): List<String> {
        val start = source.indexOf("enum class ")
        if (start < 0) return emptyList()
        val open = source.indexOf('{', start)
        val end = source.indexOf(';', open + 1)
        if (open < 0 || end < 0) return emptyList()
        return source.substring(open + 1, end)
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && identifier.matches(it) }
    }
}
