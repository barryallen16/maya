package app.maya.agent.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybooksTest {
    private val settings = Playbooks.parse(
        "Settings",
        """
        title: Settings
        names: settings
        words: wifi, bluetooth
        packages: com.android.settings
        - Never toggle Wi-Fi off unless asked.
          Keep exact match.
        """.trimIndent(),
    )!!

    private val whatsapp = Playbooks.parse(
        "WhatsApp",
        """
        title: WhatsApp
        names: whatsapp
        packages: com.whatsapp
        - Type into #entry.
        """.trimIndent(),
    )!!

    private val rapido = Playbooks.parse(
        "Rapido",
        """
        title: Rapido
        names: rapido
        words: auto
        packages: com.rapido.passenger
        - Confirm before booking.
        """.trimIndent(),
    )!!

    @Test
    fun parsesMultilineNotesAndPicksByNameWordThenPackageCappedAtTwo() {
        assertEquals(listOf("Never toggle Wi-Fi off unless asked. Keep exact match."), settings.notes)
        val books = Playbooks(listOf(settings, whatsapp, rapido))

        val picked = books.pick("open rapido and turn on wifi", foregroundPackage = "com.whatsapp")
        assertEquals(listOf("Rapido", "Settings"), picked.map { it.title })

        val onScreenOnly = books.pick("scroll down", foregroundPackage = "com.whatsapp")
        assertEquals(listOf("WhatsApp"), onScreenOnly.map { it.title })

        val prompt = books.forPrompt("open rapido", foregroundPackage = "com.whatsapp")!!
        assertTrue(prompt.contains("Rapido (com.rapido.passenger):"))
        assertTrue(prompt.contains("- Confirm before booking."))
        assertTrue(prompt.contains("WhatsApp (com.whatsapp):"))

        assertNull(books.forPrompt("scroll down", foregroundPackage = "com.example.other"))
    }

    @Test
    fun everyShippedPlaybookParses() {
        // App tips now come only from these assets; one that fails to parse silently drops its tips.
        val files = File("src/main/assets/playbooks").listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        assertTrue(files.size >= 7)
        val books = files.map { f ->
            val book = Playbooks.parse(f.nameWithoutExtension, f.readText())
            assertNotNull(f.name, book)
            assertTrue(f.name, book!!.packages.isNotEmpty())
            book
        }
        val all = Playbooks(books)
        assertTrue("com.whatsapp" in all.pick("scroll down", "com.whatsapp").single().packages)
        assertTrue(all.forPrompt("turn on wifi", "com.oplus.wirelesssettings")!!.contains("Never toggle Wi-Fi or Bluetooth off"))
        assertTrue(all.forPrompt("play a song", "com.google.android.youtube")!!.contains("Did you mean"))
    }

    @Test
    fun rejectsPlaybookWithoutNotesOrMatchers() {
        assertNull(Playbooks.parse("Empty", "title: Empty\nnames: empty"))
        assertNull(Playbooks.parse("NoTarget", "title: NoTarget\n- Some note."))
    }
}
