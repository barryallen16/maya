package app.maya.agent.voice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recorder's end-of-speech logic, driven by an injected input paced like a microphone. */
class AudioIOInputOverrideTest {
    private class PacedPcm(private val pcm: ByteArray) : AudioIO.PcmInput {
        private var position = 0
        private var startNs = 0L
        var closed = false

        override fun read(buffer: ByteArray, size: Int): Int {
            if (startNs == 0L) startNs = System.nanoTime()
            for (i in 0 until size) buffer[i] = if (position + i < pcm.size) pcm[position + i] else 0
            position += size
            val waitNs = startNs + position * 1_000_000L / 32 - System.nanoTime()
            if (waitNs > 0) Thread.sleep(waitNs / 1_000_000L, (waitNs % 1_000_000L).toInt())
            return size
        }

        override fun close() {
            closed = true
        }
    }

    /** A square wave well above the RMS speech threshold (no VAD model without a Context). */
    private fun tone(ms: Int, amplitude: Int = 4_000): ByteArray {
        val out = ByteArray(ms * 32)
        for (i in 0 until out.size / 2) {
            val s = if ((i / 20) % 2 == 0) amplitude else -amplitude
            out[2 * i] = (s and 0xFF).toByte()
            out[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun silence(ms: Int) = ByteArray(ms * 32)

    @After
    fun reset() {
        AudioIO.inputOverride = null
    }

    @Test
    fun stopsAfterSilenceThatFollowsSpeech() {
        val input = PacedPcm(silence(200) + tone(500))
        AudioIO.inputOverride = { input }
        val chunks = mutableListOf<Int>()
        val start = System.currentTimeMillis()
        val result = AudioIO().recordWav(
            maxDurationMs = 5_000L,
            noSpeechTimeoutMs = 2_000L,
            onPcm = { chunks.add(it.size) },
            silenceStopMs = 400L,
        )
        val elapsed = System.currentTimeMillis() - start
        assertTrue(result is AudioIO.RecordResult.Audio)
        assertTrue("elapsed=$elapsed", elapsed in 1_000L..2_500L)
        assertTrue(chunks.isNotEmpty() && chunks.all { it == 4_096 })
        assertTrue(input.closed)
    }

    @Test
    fun reportsNoSpeechWhenTheUserSaysNothing() {
        val input = PacedPcm(ByteArray(0))
        AudioIO.inputOverride = { input }
        val result = AudioIO().recordWav(maxDurationMs = 5_000L, noSpeechTimeoutMs = 500L)
        assertSame(AudioIO.RecordResult.NoSpeech, result)
        assertTrue(input.closed)
    }

    @Test
    fun externalStopEndsTheTurnAtOnce() {
        AudioIO.inputOverride = { PacedPcm(tone(3_000)) }
        var reads = 0
        val result = AudioIO().recordWav(maxDurationMs = 5_000L, onPcm = { reads++ }, externalStop = { reads >= 3 })
        assertTrue(result is AudioIO.RecordResult.Audio)
        assertEquals(3, reads)
    }

    @Test
    fun noInputMeansTheMicrophonePath() {
        AudioIO.inputOverride = { null }
        // The android.jar stub reports no microphone buffer, so the real path fails cleanly here.
        assertSame(AudioIO.RecordResult.Failed, AudioIO().recordWav(maxDurationMs = 200L))
    }
}
