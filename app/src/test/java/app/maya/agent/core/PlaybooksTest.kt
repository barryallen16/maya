package app.maya.agent.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun builtInDefaultsCoverTargetAppsAndPreferLongestNameMatch() {
        val youtube = Playbooks.parse(
            "YouTube",
            """
            title: YouTube
            names: youtube
            packages: com.google.android.youtube
            - Tap Search.
            """.trimIndent(),
        )!!
        val combined = Playbooks.withDefaults(listOf(youtube, rapido))
        assertEquals(listOf("YouTube Music"), combined.pick("open youtube music", null).map { it.title })
        assertEquals(listOf("YouTube Music"), combined.pick("open yt music", null).map { it.title })
        assertEquals(listOf("Google Tasks"), combined.pick("check my packing list", null).map { it.title })
        assertEquals(listOf("Google Tasks"), combined.pick("open google tasks", null).map { it.title })
        assertEquals(listOf("Rapido"), combined.pick("open rapido", null).map { it.title })
        assertEquals(1, combined.all.count { "com.rapido.passenger" in it.packages })
        assertEquals(listOf("Confirm before booking."), combined.all.first { "com.rapido.passenger" in it.packages }.notes)
    }

    @Test
    fun loadsLocationAccuracyYoutubeMusicGoogleTasksAndRapidoPlaybooks() {
        val files = File("src/main/assets/playbooks").listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        val books = Playbooks(files.mapNotNull { Playbooks.parse(it.nameWithoutExtension, it.readText()) })
        val locPrompt = books.forPrompt("find route on rapido", "com.google.android.gms")
        assertNotNull(locPrompt)
        assertTrue(locPrompt!!.contains("Turn on"))
        assertTrue(books.forPrompt("open youtube music", "app.morphe.android.apps.youtube.music") != null)
        assertTrue(books.forPrompt("packing list", "com.google.android.apps.tasks") != null)
        assertTrue(books.forPrompt("book ride", "com.rapido.passenger")!!.contains("Cash"))
    }

    @Test
    fun googleLocationDoesNotLeakIntoCameraOrTasks() {
        val files = File("src/main/assets/playbooks").listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        val books = Playbooks(files.mapNotNull { Playbooks.parse(it.nameWithoutExtension, it.readText()) })
        val camPrompt = books.forPrompt("switch to front camera Home location", "com.oneplus.camera").orEmpty()
        assertFalse(camPrompt.contains("Location Accuracy"))
        val tasksPrompt = books.forPrompt("read tasks Home location", "com.google.android.apps.tasks").orEmpty()
        assertFalse(tasksPrompt.contains("Location Accuracy"))
        val gmsPrompt = books.forPrompt("turn on location", "com.google.android.gms").orEmpty()
        assertTrue(gmsPrompt.contains("Turn on"))
    }

    @Test
    fun loadsNammaYatriPlaybook() {
        val files = File("src/main/assets/playbooks").listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        val books = Playbooks(files.mapNotNull { Playbooks.parse(it.nameWithoutExtension, it.readText()) })
        val prompt = books.forPrompt("book auto on namma yatri", "in.juspay.nammayatri")
        assertNotNull(prompt)
        assertTrue(prompt!!.contains("in.juspay.nammayatri"))
        assertTrue(prompt.contains("#review_journey_button_cta"))
        assertTrue(prompt.contains("scn_paymentpagescreen"))
        assertTrue(prompt.contains("hand over"))
    }
}
