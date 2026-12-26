package app.maya.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioIOTest {
    private fun pcmOf(vararg samples: Int): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) buf.putShort(s.toShort())
        return buf.array()
    }

    private fun readSamples(pcm: ByteArray): List<Int> {
        val buf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        return List(pcm.size / 2) { buf.short.toInt() }
    }

    @Test
    fun boostsMildSpeechEvenWithClickSpike() {
        val mild = ShortArray(99) { if (it % 2 == 0) 1500 else -1500 }
        val input = pcmOf(22000, *mild.map { it.toInt() }.toIntArray())
        val (out, stats) = AudioIO.analyzeAndNormalizePcm16(input)
        assertEquals(22000, stats.peak)
        assertTrue(stats.gain > 2.0)
        val samples = readSamples(out)
        assertEquals(32767, samples[0])
        assertTrue(samples[1] > 3000)
    }

    @Test
    fun respectsSixteenTimesGainCapAndPeakLimitOnQuietAudio() {
        val input = pcmOf(300, -300, 300, -300)
        val (out, stats) = AudioIO.analyzeAndNormalizePcm16(input)
        assertEquals(16.0, stats.gain, 0.01)
        assertEquals(listOf(4800, -4800, 4800, -4800), readSamples(out))

        val spikyQuiet = ShortArray(200) { if (it == 0) 2246 else if (it % 2 == 0) 150 else -150 }
        val (spikyOut, spikyStats) = AudioIO.analyzeAndNormalizePcm16(pcmOf(*spikyQuiet.map { it.toInt() }.toIntArray()))
        assertTrue(spikyStats.gain > 8.0)
        assertTrue(spikyStats.gain <= 28000.0 / 2246.0 + 0.01)
        assertTrue(readSamples(spikyOut).maxOf { kotlin.math.abs(it) } <= 28001)

        val lowBtSpeech = ShortArray(200) { if (it == 0) 1400 else if (it % 2 == 0) 20 else -20 }
        val (_, lowStats) = AudioIO.analyzeAndNormalizePcm16(pcmOf(*lowBtSpeech.map { it.toInt() }.toIntArray()))
        assertTrue(lowStats.rms in 95.0..115.0)
        assertTrue(lowStats.gain > 8.0)
    }

    @Test
    fun leavesLoudAudioAndNoiseFloorUntouched() {
        val loud = pcmOf(26000, -25000, 1000)
        val (loudOut, loudStats) = AudioIO.analyzeAndNormalizePcm16(loud)
        assertEquals(1.0, loudStats.gain, 0.001)
        assertEquals(readSamples(loud), readSamples(loudOut))

        val hiss = pcmOf(80, -120, 40)
        val (hissOut, hissStats) = AudioIO.analyzeAndNormalizePcm16(hiss)
        assertEquals(1.0, hissStats.gain, 0.001)
        assertEquals(readSamples(hiss), readSamples(hissOut))
    }

    @Test
    fun handlesShortMinValueSafely() {
        val edge = pcmOf(Short.MIN_VALUE.toInt(), 500)
        val (out, stats) = AudioIO.analyzeAndNormalizePcm16(edge)
        assertEquals(32767, stats.peak)
        assertEquals(1.0, stats.gain, 0.001)
        assertTrue(readSamples(out)[0] == Short.MIN_VALUE.toInt())
    }

    @Test
    fun capsPreRollBufferToMostRecentBytes() {
        val buf = java.io.ByteArrayOutputStream()
        AudioIO.appendPreRoll(buf, byteArrayOf(1, 2, 3, 4), 4, maxBytes = 6)
        AudioIO.appendPreRoll(buf, byteArrayOf(5, 6, 7, 8), 4, maxBytes = 6)
        assertEquals(listOf<Byte>(3, 4, 5, 6, 7, 8), buf.toByteArray().toList())
    }

    @Test
    fun detectsActiveCallAudioModes() {
        assertTrue(AudioIO.isCallAudioMode(android.media.AudioManager.MODE_IN_CALL))
        assertTrue(AudioIO.isCallAudioMode(android.media.AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(AudioIO.isCallAudioMode(android.media.AudioManager.MODE_RINGTONE))
        assertEquals(false, AudioIO.isCallAudioMode(android.media.AudioManager.MODE_NORMAL))
    }
}
