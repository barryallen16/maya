package app.maya.understand.labeller

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.JsonValue
import app.maya.contracts.Slot
import app.maya.contracts.canonical

object LabellerResponseSchema {
    val text: String = JsonValue.obj(
        "name" to JsonValue.str("label_command"),
        "strict" to JsonValue.bool(true),
        "schema" to JsonValue.obj(
            "type" to JsonValue.str("object"),
            "additionalProperties" to JsonValue.bool(false),
            "properties" to JsonValue.obj(
                "intents" to JsonValue.obj(
                    "type" to JsonValue.str("array"),
                    "items" to JsonValue.obj(
                        "type" to JsonValue.str("object"),
                        "additionalProperties" to JsonValue.bool(false),
                        "properties" to JsonValue.obj(
                            "intent" to JsonValue.obj(
                                "type" to JsonValue.str("string"),
                                "enum" to JsonValue.Arr(
                                    IntentId.entries.map { JsonValue.str(it.name) } +
                                        JsonValue.str(LabellerResponse.UNSUPPORTED_INTENT),
                                ),
                            ),
                            "negated" to JsonValue.obj("type" to JsonValue.str("boolean")),
                            "order" to JsonValue.obj("type" to JsonValue.str("integer")),
                            "spans" to spanSchema(),
                            "contentMode" to JsonValue.obj(
                                "type" to JsonValue.str("string"),
                                "enum" to JsonValue.Arr(ContentMode.entries.map { JsonValue.str(it.name) }),
                            ),
                            "rephrase" to JsonValue.obj("type" to JsonValue.arr(JsonValue.str("string"), JsonValue.str("null"))),
                            "named" to JsonValue.obj("type" to JsonValue.str("object")),
                            "confidence" to JsonValue.obj("type" to JsonValue.str("number")),
                        ),
                        "required" to JsonValue.arr(
                            JsonValue.str("intent"), JsonValue.str("negated"), JsonValue.str("order"),
                            JsonValue.str("spans"), JsonValue.str("contentMode"), JsonValue.str("confidence"),
                        ),
                    ),
                ),
                "answerOnly" to JsonValue.obj("type" to JsonValue.str("boolean")),
                "answer" to JsonValue.obj("type" to JsonValue.arr(JsonValue.str("string"), JsonValue.str("null"))),
            ),
            "required" to JsonValue.arr(JsonValue.str("intents"), JsonValue.str("answerOnly")),
        ),
    ).canonical()

    private fun spanSchema(): JsonValue.Obj {
        val properties = LinkedHashMap<String, JsonValue>()
        for (slot in Slot.entries) {
            properties[slot.name] = JsonValue.obj(
                "type" to JsonValue.str("array"),
                "items" to JsonValue.obj("type" to JsonValue.str("integer")),
                "minItems" to JsonValue.int(2),
                "maxItems" to JsonValue.int(2),
            )
        }
        return JsonValue.obj(
            "type" to JsonValue.str("object"),
            "properties" to JsonValue.Obj(properties),
            "additionalProperties" to JsonValue.bool(false),
        )
    }
}
