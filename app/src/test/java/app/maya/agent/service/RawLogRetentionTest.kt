package app.maya.agent.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RawLogRetentionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rotatesMainLogAtThreshold() {
        val dir = tmp.newFolder("files")
        val main = File(dir, "maya_raw.log")
        main.writeText("0123456789")
        assertFalse(RawLog.rotateIfNeeded(main, maxBytes = 20L))
        assertTrue(RawLog.rotateIfNeeded(main, maxBytes = 10L))
        val prev = File(dir, "maya_raw.prev.log")
        assertTrue(prev.isFile)
        assertEquals("0123456789", prev.readText())
        assertFalse(main.exists())
    }

    @Test
    fun tracksSentMediaFilesWithoutTouchingNewerOnes() {
        val dir = tmp.newFolder("files")
        val voice = File(dir, "voice_logs").apply { mkdirs() }
        val sentClip = File(voice, "01_cmd.wav").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val zipOut = File(tmp.root, "delta.zip")

        val delta = RawLog.writeDeltaZip(dir, zipOut, metaJson = "{}")
        assertEquals(1, delta.entries)
        assertEquals(listOf(sentClip.absolutePath), delta.sentMediaFiles.map { it.absolutePath })

        val newerClip = File(voice, "02_cmd.wav").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        delta.sentMediaFiles.forEach { it.delete() }
        assertFalse(sentClip.exists())
        assertTrue(newerClip.exists())
    }

    @Test
    fun reuploadsPrevLogAfterSecondRotation() {
        val dir = tmp.newFolder("files")
        val prev = File(dir, "maya_raw.prev.log").apply {
            writeText("first")
            setLastModified(1_000_000L)
        }
        val zip1 = File(tmp.root, "z1.zip")
        val d1 = RawLog.writeDeltaZip(dir, zip1)
        assertEquals(1, d1.entries)

        val d2 = RawLog.writeDeltaZip(dir, File(tmp.root, "z2.zip"), uploadedFiles = d1.newUploadedFiles)
        assertEquals(0, d2.entries)

        prev.writeText("second")
        prev.setLastModified(2_000_000L)
        val d3 = RawLog.writeDeltaZip(dir, File(tmp.root, "z3.zip"), uploadedFiles = d1.newUploadedFiles)
        assertEquals(1, d3.entries)
    }

    @Test
    fun redactsEmailAddressesInLogPii() {
        assertEquals("Account [email] selected", redactLogPii("Account user@example.com selected"))
        assertEquals("no email here", redactLogPii("no email here"))
        assertEquals("[email] and [email]", redactLogPii("a.b+1@gmail.com and foo@sub.domain.org"))
    }
}
