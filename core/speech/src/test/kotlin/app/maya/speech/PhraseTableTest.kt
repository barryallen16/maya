package app.maya.speech

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class PhraseTableTest {

    private val table = PhraseTable.load()

    @Test
    fun rendersEnglishWithTypedArgs() {
        val spec = LineSpec(PhraseId("POLICY_REFUSE_NOT_INSTALLED"), mapOf("name" to LineArg.Name("WhatsApp")))
        val out = table.render(spec, Lang.EN)
        assertEquals("WhatsApp is not installed.", out.tts)
        assertEquals("WhatsApp is not installed.", out.display)
        assertEquals("en-IN", out.ttsLang)
    }

    @Test
    fun rendersTamilWithTypedArgs() {
        val spec = LineSpec(PhraseId("POLICY_ASK_SLOT"), mapOf("slot" to LineArg.Name("CONTACT")))
        val out = table.render(spec, Lang.TA)
        assertEquals("ta-IN", out.ttsLang)
        assertTrue(out.tts.contains("CONTACT"))
        assertTrue(out.tts.contains("எது"))
    }

    @Test
    fun rendersHindiWithTypedArgs() {
        val spec = LineSpec(
            PhraseId("POLICY_ASK_HEARD_NOT_FOUND"),
            mapOf("slot" to LineArg.Name("CONTACT"), "heard" to LineArg.Verbatim("ravi")),
        )
        val out = table.render(spec, Lang.HI)
        assertEquals("hi-IN", out.ttsLang)
        assertTrue(out.tts.contains("ravi"))
        assertTrue(out.tts.contains("नहीं मिला"))
    }

    @Test
    fun rendersNumAndMoneyAndDuration() {
        val spec = LineSpec(
            PhraseId("POLICY_CLARIFY_CHOICE"),
            mapOf("slot" to LineArg.Name("CONTACT"), "n" to LineArg.Num(2)),
        )
        assertEquals("I found 2 choices for CONTACT. Which one do you mean?", table.render(spec, Lang.EN).tts)
    }

    @Test
    fun wrongArgTypeIsRejected() {
        val spec = LineSpec(PhraseId("POLICY_REFUSE_NOT_INSTALLED"), mapOf("name" to LineArg.Num(3)))
        assertRejected(spec, Lang.EN, "POLICY_REFUSE_NOT_INSTALLED: name: ")
    }

    @Test
    fun missingArgIsRejected() {
        val spec = LineSpec(PhraseId("POLICY_REFUSE_NOT_INSTALLED"))
        assertRejected(spec, Lang.EN, "POLICY_REFUSE_NOT_INSTALLED: Name: missing")
    }

    @Test
    fun unknownIdIsRejected() {
        val spec = LineSpec(PhraseId("NO_SUCH_PHRASE"))
        assertRejected(spec, Lang.EN, "NO_SUCH_PHRASE: id:")
    }

    @Test
    fun checkCompleteDetectsMissingLangRows() {
        val registry = readRegistry() as JsonValue.Arr
        val ids = registry.items.map { ((it as JsonValue.Obj).entries["id"] as JsonValue.Str).value }
        assertEquals(ids.sorted(), table.ids())
        assertEquals(emptyList<String>(), table.checkComplete())
        val partial = PhraseTable(
            mapOf(("POLICY_REFUSE_LOCKED" to Lang.EN) to PhraseEntry("POLICY_REFUSE_LOCKED", Lang.EN, "x", "x", "en-IN")),
            mapOf("POLICY_REFUSE_LOCKED" to PhraseArgs("POLICY_REFUSE_LOCKED", emptyList(), "policy")),
        )
        assertEquals(listOf("POLICY_REFUSE_LOCKED: TA", "POLICY_REFUSE_LOCKED: HI"), partial.checkComplete())
        assertEquals(listOf("POLICY_REFUSE_LOCKED"), partial.missingIn(Lang.TA))
    }

    @Test
    fun replyLanguageIsTurnLanguageNotDeviceLocale() {
        val spec = LineSpec(PhraseId("POLICY_REFUSE_LOCKED"))
        assertEquals("en-IN", table.render(spec, Lang.EN).ttsLang)
        assertEquals("ta-IN", table.render(spec, Lang.TA).ttsLang)
        assertEquals("hi-IN", table.render(spec, Lang.HI).ttsLang)
    }

    @Test
    fun registryMirrorMatchesRepoRegistry() {
        val mirror = PhraseTable.load().ids().sorted()
        val repo = readRegistry().let { root ->
            (root as JsonValue.Arr).items.map { ((it as JsonValue.Obj).entries["id"] as JsonValue.Str).value }.sorted()
        }
        assertEquals(repo, mirror)
    }

    @Test
    fun everyRegistryIdExistsInEveryLang() {
        for (lang in Lang.entries) assertEquals("missing rows for ${lang.name}", emptyList<String>(), table.missingIn(lang))
        assertEquals(emptyList<String>(), table.checkComplete())
    }

    @Test
    fun classpathRegistryMirrorIsByteIdenticalToRepoRegistry() {
        val repo = repoRoot().resolve("phrases/ids.json")
        val mirror = repoRoot().resolve("core/speech/src/main/resources/phrases/ids.json")
        assertEquals(repo.readText(), mirror.readText())
    }

    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "phrases/ids.json").isFile) return dir
            dir = dir.parentFile
        }
        error("cannot locate repo root")
    }

    private fun readRegistry(): JsonValue {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "phrases/ids.json").isFile) return Json.parse(File(dir, "phrases/ids.json").readText())
            dir = dir.parentFile
        }
        error("cannot locate repo root")
    }

    private fun assertRejected(spec: LineSpec, lang: Lang, prefix: String) {
        try {
            table.render(spec, lang)
            fail("expected IllegalArgumentException for ${spec.id.v}")
        } catch (e: IllegalArgumentException) {
            assertTrue("${e.message} must start with $prefix", e.message!!.startsWith(prefix))
        }
    }
}
