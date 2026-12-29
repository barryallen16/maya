package app.maya.buildlogic.codegen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ContractCodegenTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val settingsPages = listOf(
        "BATTERY_SAVER", "LOCATION", "APPS", "WIFI", "BLUETOOTH", "DISPLAY",
        "LANGUAGE", "SECURITY", "HOTSPOT", "SOUND", "DATE", "ACCESSIBILITY",
    )

    private fun settingsJson(ids: List<String> = settingsPages, extra: String = "") =
        """{"pages":[${ids.joinToString(",") { """{"id":"$it"}""" }}$extra]}"""

    private fun intentsJson(
        slots: List<String> = listOf("RECIPIENT", "CONTENT"),
        intents: String = """{"id":"CALL","risk":"CONFIRM_EACH","tier":"A","requiredSlots":[["RECIPIENT"]],"optionalSlots":[]}""",
    ) = """{"slots":[${slots.joinToString(",") { "\"$it\"" }}],"intents":[$intents]}"""

    @Test
    fun generatesExpectedEnumFilesFromRepositoryRegistries() {
        val root = repositoryRoot()
        val files = ContractCodegen.generate(
            File(root, "policy/intents.json").readText(),
            File(root, "policy/settings_pages.json").readText(),
        )
        val base = "app/maya/contracts/"
        assertEquals(setOf(base + "IntentId.kt", base + "Slot.kt", base + "SettingsPage.kt"), files.keys)
        val intentSource = files.getValue(base + "IntentId.kt")
        assertTrue(intentSource.contains("package app.maya.contracts"))
        assertTrue(intentSource.contains("enum class IntentId"))
        assertTrue(intentSource.contains("    CALL,"))
        assertTrue(intentSource.contains("    SELF_DISABLE,"))
        assertTrue(intentSource.contains("fun fromNameOrNull"))
        val slotSource = files.getValue(base + "Slot.kt")
        assertTrue(slotSource.contains("    RECIPIENT,"))
        assertTrue(slotSource.contains("    RIDE_CATEGORY,"))
        val pageSource = files.getValue(base + "SettingsPage.kt")
        assertTrue(pageSource.contains("    ACCESSIBILITY,"))
        assertTrue(pageSource.contains("generated from `policy/settings_pages.json`"))
        assertTrue("KDoc required", pageSource.contains("Base design §3.3"))
        assertEquals(files, ContractCodegen.generate(
            File(root, "policy/intents.json").readText(),
            File(root, "policy/settings_pages.json").readText(),
        ))
    }

    @Test
    fun writeIsDeterministicAndIdempotent() {
        val files = ContractCodegen.generate(intentsJson(), settingsJson())
        val outDir = tempFolder.newFolder("generated")
        val first = ContractCodegen.write(outDir, files)
        val firstBytes = first.map { it.name to it.readBytes().toList() }
        val second = ContractCodegen.write(outDir, files)
        val secondBytes = second.map { it.name to it.readBytes().toList() }
        assertEquals(firstBytes, secondBytes)
        assertEquals(files, ContractCodegen.generate(intentsJson(), settingsJson()))
    }

    @Test
    fun failsOnUnknownSlotId() {
        val json = intentsJson(
            slots = listOf("RECIPIENT"),
            intents = """{"id":"CALL","risk":"NONE","tier":"A","requiredSlots":[["MISSING"]],"optionalSlots":[]}""",
        )
        try {
            ContractCodegen.generate(json, settingsJson())
            fail("unknown slot id must fail codegen")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unknown slot id MISSING"))
        }
    }

    @Test
    fun failsOnUnknownOptionalSlotId() {
        val json = intentsJson(
            slots = listOf("RECIPIENT"),
            intents = """{"id":"CALL","risk":"NONE","tier":"A","requiredSlots":[],"optionalSlots":["NOPE"]}""",
        )
        try {
            ContractCodegen.generate(json, settingsJson())
            fail("unknown optional slot id must fail codegen")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unknown slot id NOPE"))
        }
    }

    @Test
    fun failsOnUnknownSettingsPageId() {
        val json = settingsJson(extra = """,{"id":"BOGUS"}""")
        try {
            ContractCodegen.generate(intentsJson(), json)
            fail("unknown settings page id must fail codegen")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unknown settings page id BOGUS"))
        }
    }

    @Test
    fun failsOnDuplicateIntentId() {
        val intents =
            """{"id":"CALL","risk":"NONE","tier":"A","requiredSlots":[],"optionalSlots":[]},""" +
                """{"id":"CALL","risk":"NONE","tier":"A","requiredSlots":[],"optionalSlots":[]}"""
        try {
            ContractCodegen.generate(intentsJson(intents = intents), settingsJson())
            fail("duplicate intent id must fail codegen")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("duplicate id CALL"))
        }
    }

    @Test
    fun failsOnUnknownRiskOrTier() {
        val badRisk =
            """{"id":"CALL","risk":"MAYBE","tier":"A","requiredSlots":[],"optionalSlots":[]}"""
        try {
            ContractCodegen.generate(intentsJson(intents = badRisk), settingsJson())
            fail("unknown risk must fail codegen")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unknown value MAYBE"))
        }
        val badTier =
            """{"id":"CALL","risk":"NONE","tier":"Z","requiredSlots":[],"optionalSlots":[]}"""
        try {
            ContractCodegen.generate(intentsJson(intents = badTier), settingsJson())
            fail("unknown tier must fail codegen")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unknown tier Z"))
        }
    }

    @Test
    fun appendOnlyRejectsRemovedEnumId() {
        val outDir = tempFolder.newFolder("append-only")
        val existing = File(outDir, "app/maya/contracts/IntentId.kt")
        existing.parentFile.mkdirs()
        existing.writeText(
            """
            package app.maya.contracts

            enum class IntentId {
                CALL,
                REMOVED_INTENT,
                ;
            }
            """.trimIndent(),
        )
        val files = ContractCodegen.generate(intentsJson(), settingsJson())
        try {
            ContractCodegen.write(outDir, files)
            fail("removing an id must fail the append-only check")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("append-only registry removed ids: REMOVED_INTENT"))
        }
    }

    @Test
    fun appendOnlyAcceptsNewEnumId() {
        val outDir = tempFolder.newFolder("append-only-ok")
        val existing = File(outDir, "app/maya/contracts/IntentId.kt")
        existing.parentFile.mkdirs()
        existing.writeText(
            """
            package app.maya.contracts

            enum class IntentId {
                CALL,
                ;
            }
            """.trimIndent(),
        )
        val files = ContractCodegen.generate(intentsJson(), settingsJson())
        val written = ContractCodegen.write(outDir, files)
        assertNotNull(written.firstOrNull { it.name == "IntentId.kt" })
        assertTrue(File(outDir, "app/maya/contracts/IntentId.kt").readText().contains("CALL,"))
    }

    private fun repositoryRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "policy/intents.json").isFile) return dir
            dir = dir.parentFile
        }
        error("cannot locate repository root from ${File("").absolutePath}")
    }
}
