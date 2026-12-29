package app.maya.appmodels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppModelLoaderTest {
    private val minimal = """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "aliases": ["demo"],
          "selectors": {
            "home_bar": "id:home_bar",
            "drop_field": "id:drop_field",
            "done_btn": "id:done_btn",
            "fare_row": "id:fare_row"
          },
          "states": [
            {
              "id": "home",
              "allOf": [{ "selector": "@home_bar" }]
            },
            {
              "id": "trip",
              "allOf": [{ "selector": "@drop_field" }],
              "noneOf": [{ "selector": "id:done_btn" }]
            },
            {
              "id": "fare",
              "anyOf": [
                [{ "selector": "@fare_row" }],
                [{ "selector": "id:fare_list" }]
              ]
            }
          ],
          "traps": [
            {
              "id": "dismiss_popup",
              "whenState": "home",
              "match": { "selector": "id:popup_ok" },
              "action": "tap",
              "target": "id:popup_ok"
            }
          ],
          "noUiHandlers": [],
          "overlays": { "sheet_open": "id:sheet" },
          "pii": ["id:profile_card"],
          "allowedHandoffPackages": ["com.demo.other"],
          "gestureOnly": ["id:fare_row"],
          "vocabularies": { "qs_tiles": ["Wi-Fi", "Torch"] },
          "parsers": [
            {
              "id": "fare_parser",
              "appliesTo": "@fare_row",
              "pattern": "^(?<category>.+?) ride\\. Estimated fare ₹(?<fare>[\\d,]+)(?<selected>Selected|Not selected)\\.$",
              "types": { "category": "text", "fare": "money", "selected": "text" }
            }
          ],
          "inputs": { "@drop_field": { "strategies": ["a11y_ime"], "minChars": 2, "verify": "fare_parser" } },
          "hazards": {
            "blocked": ["id:bargain_btn"],
            "confirmBefore": ["@done_btn"],
            "irreversible": [],
            "neverDismiss": ["id:pay_sheet"],
            "requireYesFor": []
          },
          "fixtures": ["home", "trip", "fare", "fare.0", "fare.1", "alternative"],
          "unverifiedVariants": ["alternative"],
          "variants": [
            {
              "key": "alternative",
              "markers": [{ "selector": "id:alt_row" }],
              "selectorsOverride": { "fare_row": "id:alt_fare_row" }
            }
          ],
          "flows": [
            {
              "id": "read_fares",
              "description": "Read fares and stop before booking.",
              "slots": [
                { "name": "to", "required": true, "type": "string" },
                { "name": "mode", "required": false, "type": "enum", "values": ["auto", "bike"] }
              ],
              "utteranceExamples": ["check fare"],
              "entryStates": ["home", "trip"],
              "steps": [
                { "id": "open", "op": "open_app", "expectState": "home", "timeoutMs": 6000 },
                { "id": "open_trip", "op": "tap", "target": "@home_bar", "skipIfState": "trip", "expectState": "trip" },
                { "id": "enter_drop", "op": "type", "target": "@drop_field", "value": "{to}", "tapMode": "auto" },
                { "id": "read", "op": "read_rows", "target": "@fare_row", "parser": "fare_parser", "into": "fares", "max": 4 },
                { "id": "pick", "op": "pick_row", "row": "@fare_row", "fields": ["category", "fare"], "by": { "parser": "fare_parser", "field": "category", "equals": "Auto", "matchMode": "exact" } },
                { "id": "stop", "op": "stop", "preState": "trip" }
              ],
              "milestones": [
                { "id": "at_trip", "reached": [{ "selector": "@drop_field" }], "steps": ["enter_drop"], "agentAllowed": true, "agentBudget": 2 }
              ],
              "postconditions": [
                { "id": "fare_shown", "allOf": [{ "selector": "@fare_row" }], "parser": "fare_parser", "evidence": "screen" }
              ],
              "maxStepFailures": 2
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesMinimalModelIntoTypes() {
        val model = AppModelLoader.parse(minimal)
        assertEquals("demo_app", model.id)
        assertEquals("Demo App", model.displayName)
        assertEquals(listOf("com.demo.app"), model.packages)
        assertEquals(listOf("demo"), model.aliases)
        assertNotNull(model.compiledSelectors["home_bar"])
        assertEquals(3, model.states.size)
        assertEquals(listOf("home", "trip", "fare"), model.states.map { it.id })
        assertEquals("alternative", model.variants.single().key)
        assertEquals(2, model.states.last().anyOf.size)
        assertEquals("fare_parser", model.parsers.single().id)
        assertEquals("a11y_ime", model.inputs["@drop_field"]?.strategies?.single())
        assertEquals(2, model.inputs["@drop_field"]?.minChars)
        assertEquals(listOf("id:bargain_btn"), model.hazards.blocked)
        assertEquals(listOf("@done_btn"), model.hazards.confirmBefore)
        assertEquals(listOf("home", "trip", "fare", "fare.0", "fare.1", "alternative"), model.fixtures)
        assertEquals(listOf("alternative"), model.unverifiedVariants)
        assertEquals("sheet_open", model.overlays.keys.single())
        assertEquals(listOf("id:profile_card"), model.pii)
        assertEquals(listOf("com.demo.other"), model.allowedHandoffPackages)
        assertEquals(listOf("id:fare_row"), model.gestureOnly)
        assertEquals(listOf("Wi-Fi", "Torch"), model.vocabularies["qs_tiles"])
        val flow = model.flows.single()
        assertEquals("read_fares", flow.id)
        assertEquals(6, flow.steps.size)
        assertEquals("auto", flow.steps.first { it.id == "enter_drop" }.tapMode)
        assertEquals("read_rows", flow.steps.first { it.id == "read" }.op)
        assertEquals("fare_parser", flow.steps.first { it.id == "pick" }.by?.parser)
        assertEquals("exact", flow.steps.first { it.id == "pick" }.by?.matchMode)
        assertEquals(true, flow.milestones.single().agentAllowed)
        assertEquals(2, flow.milestones.single().agentBudget)
        assertEquals("screen", flow.postconditions.single().evidence)
        assertEquals("fare_shown", flow.postconditions.single().id)
    }

    @Test
    fun modelHashIsDeterministicAcrossParses() {
        val a = AppModelLoader.parse(minimal).modelHash
        val b = AppModelLoader.parse(minimal).modelHash
        assertEquals(a, b)
        assertEquals(64, a.length)
    }

    @Test
    fun modelHashChangesWhenJsonChanges() {
        val changed = minimal.replace("Demo App", "Demo App Two")
        assertNotEquals(AppModelLoader.parse(minimal).modelHash, AppModelLoader.parse(changed).modelHash)
    }

    @Test
    fun rejectsRemovedFields() {
        for (field in listOf("schemaVersion", "safety", "successState", "successAllOf", "tree")) {
            val broken = minimal.replaceFirst("{\n", "{\n\"$field\": " + when (field) {
                "schemaVersion" -> "1"
                "tree" -> "\"raw\""
                else -> "{}"
            } + ",\n")
            val e = assertThrows(IllegalArgumentException::class.java) { AppModelLoader.parse(broken) }
            assertTrue("$field: ${e.message}", e.message!!.startsWith("demo_app: $field: "))
        }
    }

    @Test
    fun rejectsUnknownFieldInsideATrapObject() {
        val broken = minimal.replace("\"target\": \"id:popup_ok\"", "\"target\": \"id:popup_ok\", \"neverDismiss\": true")
        val e = assertThrows(IllegalArgumentException::class.java) { AppModelLoader.parse(broken) }
        assertTrue(e.message!!.startsWith("demo_app: traps.dismiss_popup.neverDismiss: "))
    }

    @Test
    fun rejectsFlowSuccessState() {
        val broken = minimal.replaceFirst("\"entryStates\"", "\"successState\": \"fare\",\n\"entryStates\"")
        val e = assertThrows(IllegalArgumentException::class.java) { AppModelLoader.parse(broken) }
        assertTrue(e.message!!.startsWith("demo_app: flows.read_fares.successState: "))
    }

    @Test
    fun errorShapeIsModelIdFieldReason() {
        val broken = minimal.replaceFirst("\"id\": \"demo_app\"", "\"id\": \"Bad Id\"")
        val e = assertThrows(IllegalArgumentException::class.java) { AppModelLoader.parse(broken) }
        val parts = e.message!!.split(": ")
        assertEquals(3, parts.size)
        assertEquals("Bad Id", parts[0])
        assertEquals("id", parts[1])
    }
}
