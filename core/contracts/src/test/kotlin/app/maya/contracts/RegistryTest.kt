package app.maya.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RegistryTest {
    @Test
    fun generatedEnumsMatchPolicyRegistries() {
        val intents = readJson("policy/intents.json") as JsonValue.Obj
        val slots = (intents.entries["slots"] as JsonValue.Arr).items.map { (it as JsonValue.Str).value }
        val intentIds = (intents.entries["intents"] as JsonValue.Arr).items.map {
            ((it as JsonValue.Obj).entries["id"] as JsonValue.Str).value
        }
        assertEquals(slots, Slot.entries.map { it.name })
        assertEquals(intentIds, IntentId.entries.map { it.name })
        assertEquals(53, IntentId.entries.size)
        assertEquals(22, Slot.entries.size)

        val pages = ((readJson("policy/settings_pages.json") as JsonValue.Obj).entries["pages"] as JsonValue.Arr)
            .items.map { ((it as JsonValue.Obj).entries["id"] as JsonValue.Str).value }
        assertEquals(pages, SettingsPage.entries.map { it.name })
        assertEquals(12, SettingsPage.entries.size)

        assertNotNull(IntentId.fromNameOrNull("CALL"))
        assertNull(IntentId.fromNameOrNull("NOT_AN_INTENT"))
        assertNotNull(Slot.fromNameOrNull("RECIPIENT"))
        assertNull(Slot.fromNameOrNull("NO_SUCH_SLOT"))
        assertNotNull(SettingsPage.fromNameOrNull("ACCESSIBILITY"))
        assertNull(SettingsPage.fromNameOrNull("DOES_NOT_EXIST"))
    }

    @Test
    fun intentRowsOnlyReferenceKnownSlots() {
        val intents = (readJson("policy/intents.json") as JsonValue.Obj).entries["intents"] as JsonValue.Arr
        val known = Slot.entries.map { it.name }.toSet()
        for (item in intents.items) {
            val row = item as JsonValue.Obj
            val id = (row.entries["id"] as JsonValue.Str).value
            val required = (row.entries["requiredSlots"] as? JsonValue.Arr)?.items.orEmpty()
                .flatMap { (it as JsonValue.Arr).items }
                .map { (it as JsonValue.Str).value }
            val optional = (row.entries["optionalSlots"] as? JsonValue.Arr)?.items.orEmpty()
                .map { (it as JsonValue.Str).value }
            for (slot in required + optional) {
                assertTrue("$id references unknown slot $slot", slot in known)
            }
        }
    }

    @Test
    fun phraseRegistryIsWellFormed() {
        val rows = readJson("phrases/ids.json") as JsonValue.Arr
        val ids = rows.items.map { ((it as JsonValue.Obj).entries["id"] as JsonValue.Str).value }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue("ANSWER" in ids)
        assertTrue("LISTEN_CAP" in ids)
        for (item in rows.items) {
            val row = item as JsonValue.Obj
            val args = row.entries["args"] as JsonValue.Arr
            assertTrue(args.items.all { it is JsonValue.Str })
            val owner = (row.entries["owner"] as? JsonValue.Str)?.value.orEmpty()
            assertTrue("owner required", owner.isNotBlank())
        }
    }

    @Test
    fun telemetryRegistryUsesOnlyPrivacySafeFieldTypes() {
        val rows = readJson("telemetry/events.json") as JsonValue.Arr
        val allowedTypes = setOf("enum", "int", "long", "bool", "hash", "closed-id")
        val events = rows.items.map { ((it as JsonValue.Obj).entries["event"] as JsonValue.Str).value }
        assertEquals(12, events.size)
        assertEquals(events.size, events.toSet().size)
        val expected = setOf(
            "STATE_HIT", "STATE_UNKNOWN", "TRAP_FIRED", "HAZARD_BLOCK",
            "AGENT_CALL", "AGENT_SUCCESS", "AGENT_FAIL",
            "MILESTONE_OK", "MILESTONE_FAIL", "POSTCOND_OK", "POSTCOND_FAIL", "ESCAPE",
        )
        assertEquals(expected, events.toSet())
        for (item in rows.items) {
            val row = item as JsonValue.Obj
            val fields = row.entries["fields"] as JsonValue.Obj
            assertTrue(fields.entries.isNotEmpty())
            for ((name, type) in fields.entries) {
                assertTrue("$name must have a privacy-safe type", (type as JsonValue.Str).value in allowedTypes)
            }
            val owner = (row.entries["owner"] as? JsonValue.Str)?.value.orEmpty()
            assertTrue("owner required", owner.isNotBlank())
        }
    }

    private fun readJson(path: String): JsonValue {
        val file = File(repoRoot(), path)
        assertTrue("missing registry ${file.path}", file.isFile)
        return Json.parse(file.readText())
    }
}
