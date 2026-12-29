package app.maya.appmodels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Each §5.2 validation rule fails with `<modelId>: <field>: <reason>`, using the minimal fixture
 * from [AppModelLoaderTest] as the valid base.
 */
class AppModelValidationTest {
    private val base = """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "selectors": {
            "home_bar": "id:home_bar",
            "drop_field": "id:drop_field",
            "done_btn": "id:done_btn",
            "fare_row": "id:fare_row"
          },
          "states": [
            { "id": "home", "allOf": [{ "selector": "@home_bar" }] },
            { "id": "trip", "allOf": [{ "selector": "@drop_field" }] }
          ],
          "parsers": [
            {
              "id": "fare_parser",
              "appliesTo": "@fare_row",
              "pattern": "^Estimated fare (?<fare>[\\d,]+)$",
              "types": { "fare": "money" }
            }
          ],
          "hazards": { "blocked": ["id:bargain_btn"], "confirmBefore": [] },
          "fixtures": ["home", "trip"],
          "flows": [
            {
              "id": "read_fares",
              "description": "Read fares.",
              "slots": [{ "name": "to", "required": true, "type": "string" }],
              "entryStates": ["home", "trip"],
              "steps": [
                { "id": "open", "op": "open_app", "expectState": "home" },
                { "id": "read", "op": "read_rows", "target": "@fare_row", "parser": "fare_parser" }
              ],
              "postconditions": [
                { "id": "fare_shown", "allOf": [{ "selector": "@fare_row" }], "evidence": "screen" }
              ]
            }
          ]
        }
    """.trimIndent()

    private fun assertFails(json: String, prefix: String) {
        val e = assertThrows(IllegalArgumentException::class.java) { AppModelLoader.parse(json) }
        assertTrue("expected '$prefix', got '${e.message}'", e.message!!.startsWith(prefix))
    }

    @Test
    fun validBaseParses() {
        val model = AppModelLoader.parse(base)
        assertEquals("demo_app", model.id)
        assertEquals("fare_parser", model.parsers.single().id)
    }

    @Test
    fun rejectsBadParserRegex() {
        val broken = base.replaceFirst(
            "\"pattern\": \"^Estimated fare (?<fare>[\\\\d,]+)$\"",
            "\"pattern\": \"^(unclosed\"",
        )
        assertFails(broken, "demo_app: parsers.fare_parser.pattern: ")
    }

    @Test
    fun rejectsMissingPickRowParser() {
        val broken = base.replaceFirst(
            "\"op\": \"read_rows\", \"target\": \"@fare_row\", \"parser\": \"fare_parser\"",
            "\"op\": \"pick_row\", \"row\": \"@fare_row\", \"by\": { \"parser\": \"nope\", \"field\": \"fare\", \"equals\": \"100\" }",
        )
        assertFails(broken, "demo_app: flows.read_fares.steps.read.by.parser: unknown parser 'nope'")
    }

    @Test
    fun rejectsFlowWithoutPostcondition() {
        val broken = base.replace(
            ",\n      \"postconditions\": [\n" +
                "        { \"id\": \"fare_shown\", \"allOf\": [{ \"selector\": \"@fare_row\" }], \"evidence\": \"screen\" }\n" +
                "      ]",
            "",
        )
        assertFails(broken, "demo_app: flows.read_fares.postconditions: at least one postcondition is required")
    }

    @Test
    fun rejectsBlockedTargetStep() {
        val broken = base.replaceFirst(
            "\"op\": \"read_rows\", \"target\": \"@fare_row\"",
            "\"op\": \"tap\", \"target\": \"id:bargain_btn\"",
        )
        assertFails(broken, "demo_app: flows.read_fares.steps.read.target: targets blocked selector")
    }

    @Test
    fun rejectsMissingFixtureForState() {
        val broken = base.replaceFirst("\"fixtures\": [\"home\", \"trip\"]", "\"fixtures\": [\"home\"]")
        assertFails(broken, "demo_app: fixtures: missing fixture for state 'trip'")
    }

    @Test
    fun rejectsUnverifiedVariantUsedByFlow() {
        val broken = base.replaceFirst(
            "\"fixtures\": [\"home\", \"trip\"]",
            "\"fixtures\": [\"home\", \"trip\"], \"unverifiedVariants\": [\"trip\"]",
        )
        assertFails(broken, "demo_app: unverifiedVariants: flow targets unverified 'trip'")
    }

    @Test
    fun rejectsUnknownSlot() {
        val broken = base.replaceFirst(
            "{ \"id\": \"open\", \"op\": \"open_app\", \"expectState\": \"home\" }",
            "{ \"id\": \"open\", \"op\": \"open_app\", \"expectState\": \"home\", \"skipIfMissingSlot\": \"nope\" }",
        )
        assertFails(broken, "demo_app: flows.read_fares.steps.open.skipIfMissingSlot: unknown slot 'nope'")
    }

    @Test
    fun rejectsUnknownStateReference() {
        val broken = base.replaceFirst("\"entryStates\": [\"home\", \"trip\"]", "\"entryStates\": [\"home\", \"nope\"]")
        assertFails(broken, "demo_app: flows.read_fares.entryStates: unknown state 'nope'")
    }

    @Test
    fun rejectsUnknownHandlerKind() {
        val broken = base.replaceFirst(
            "\"hazards\"",
            "\"noUiHandlers\": [{ \"id\": \"h\", \"capability\": \"set_alarm\", \"kind\": \"bogus\" }],\n\"hazards\"",
        )
        assertFails(broken, "demo_app: noUiHandlers.h.kind: ")
    }

    @Test
    fun rejectsUnknownParserReference() {
        val broken = base.replaceFirst(
            "\"parser\": \"fare_parser\" }",
            "\"parser\": \"missing\" }",
        )
        assertFails(broken, "demo_app: flows.read_fares.steps.read.parser: unknown parser 'missing'")
    }

    @Test
    fun rejectsBadEvidence() {
        val broken = base.replaceFirst("\"evidence\": \"screen\"", "\"evidence\": \"guess\"")
        assertFails(broken, "demo_app: flows.read_fares.postconditions.fare_shown.evidence: ")
    }

    @Test
    fun rejectsBadTapMode() {
        val broken = base.replaceFirst(
            "\"op\": \"open_app\", \"expectState\": \"home\"",
            "\"op\": \"open_app\", \"expectState\": \"home\", \"tapMode\": \"wiggle\"",
        )
        assertFails(broken, "demo_app: flows.read_fares.steps.open.tapMode: ")
    }

    @Test
    fun rejectsBadAgentBudget() {
        val broken = base.replaceFirst(
            "\"postconditions\"",
            "\"milestones\": [{ \"id\": \"m\", \"reached\": [{ \"selector\": \"@home_bar\" }], \"steps\": [], \"agentAllowed\": true, \"agentBudget\": 5 }],\n\"postconditions\"",
        )
        assertFails(broken, "demo_app: flows.read_fares.milestones.m.agentBudget: ")
    }

    @Test
    fun rejectsMissingAnyOfAlternativeFixture() {
        val broken = base.replaceFirst(
            "{ \"id\": \"trip\", \"allOf\": [{ \"selector\": \"@drop_field\" }] }",
            "{ \"id\": \"trip\", \"anyOf\": [[{ \"selector\": \"@drop_field\" }], [{ \"selector\": \"@fare_row\" }]] }",
        ).replaceFirst("\"fixtures\": [\"home\", \"trip\"]", "\"fixtures\": [\"home\", \"trip\", \"trip.0\"]")
        assertFails(broken, "demo_app: states.trip.anyOf[1]: alternative set has no fixture")
    }

    @Test
    fun rejectsMissingVariantMarkerFixture() {
        val broken = base.replaceFirst(
            "\"fixtures\": [\"home\", \"trip\"]",
            "\"fixtures\": [\"home\", \"trip\"], \"variants\": [{ \"key\": \"other_layout\", \"markers\": [{ \"selector\": \"id:alt_row\" }] }]",
        )
        assertFails(broken, "demo_app: fixtures: missing fixture for variant 'other_layout'")
    }

    @Test
    fun rejectsBadUnknownSelectorReference() {
        val broken = base.replaceFirst("{ \"selector\": \"@home_bar\" }", "{ \"selector\": \"@nope\" }")
        assertFails(broken, "demo_app: states.home.allOf: unknown selector reference '@nope'")
    }
}
