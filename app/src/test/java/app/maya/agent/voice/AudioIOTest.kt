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
    fun capsMildSpeechGainAtMaxNormalizePeakWithoutClipping() {
        val mild = ShortArray(99) { if (it % 2 == 0) 1500 else -1500 }
        val input = pcmOf(22000, *mild.map { it.toInt() }.toIntArray())
        val (out, stats) = AudioIO.analyzeAndNormalizePcm16(input)
        assertEquals(22000, stats.peak)
        assertEquals(28000.0 / 22000.0, stats.gain, 0.001)
        val samples = readSamples(out)
        assertTrue(samples.maxOf { kotlin.math.abs(it) } <= 28000)
        assertTrue(samples[1] > 1800)
    }

    @Test
    fun neverClipsOnRealVoiceLogPeaks() {
        val case1 = IntArray(46) { if (it == 0) 26075 else 610 }
        val (out1, stats1) = AudioIO.analyzeAndNormalizePcm16(pcmOf(*case1))
        assertTrue("case1 rms=${stats1.rms} peak=${stats1.peak} gain=${stats1.gain}", readSamples(out1).maxOf { kotlin.math.abs(it) } <= 28000)
        assertEquals(28000.0 / 26075.0, stats1.gain, 0.001)

        val case2 = IntArray(130) { if (it == 0) 11776 else 185 }
        val (out2, stats2) = AudioIO.analyzeAndNormalizePcm16(pcmOf(*case2))
        assertTrue("case2 rms=${stats2.rms} peak=${stats2.peak} gain=${stats2.gain}", readSamples(out2).maxOf { kotlin.math.abs(it) } <= 28000)
        assertEquals(28000.0 / 11776.0, stats2.gain, 0.001)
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
        assertEquals(false, AudioIO.isCallAudioMode(android.media.AudioManager.MODE_IN_COMMUNICATION, ownScoActive = true))
        assertTrue(AudioIO.isCallAudioMode(android.media.AudioManager.MODE_IN_CALL, ownScoActive = true))
        assertTrue(AudioIO.isCallAudioMode(android.media.AudioManager.MODE_RINGTONE, ownScoActive = true))
        assertTrue(AudioIO.isCallAudioMode(android.media.AudioManager.MODE_RINGTONE))
        assertEquals(false, AudioIO.isCallAudioMode(android.media.AudioManager.MODE_NORMAL))
    }

    @Test
    fun usesLowerSpeechThresholdsForBluetoothMic() {
        assertEquals(350.0, AudioIO.speechThresholdRms(btRouted = false), 0.01)
        assertEquals(150.0, AudioIO.speechThresholdRms(btRouted = true), 0.01)
        assertEquals(0.50f, AudioIO.speechThresholdVad(btRouted = false), 0.001f)
        assertEquals(0.35f, AudioIO.speechThresholdVad(btRouted = true), 0.001f)
    }

    @Test
    fun softwareAgcBoostsQuietBtSpeechSmoothlyWithoutClipping() {
        val quiet = pcmOf(*IntArray(200) { if (it % 2 == 0) 350 else -350 })
        val (out1, gain1) = AudioIO.applySoftwareAgcChunk(quiet, quiet.size, currentGain = 1.0)
        assertTrue("gain1=$gain1", gain1 > 4.0)
        assertTrue(AudioIO.rmsPcm16(out1, out1.size) > 1500.0)
        assertTrue(readSamples(out1).maxOf { kotlin.math.abs(it) } <= 28000)

        val (out2, gain2) = AudioIO.applySoftwareAgcChunk(quiet, quiet.size, currentGain = gain1)
        assertTrue("gain2=$gain2 gain1=$gain1", gain2 > gain1)
        assertTrue(AudioIO.rmsPcm16(out2, out2.size) > AudioIO.rmsPcm16(out1, out1.size))
        assertTrue(readSamples(out2).maxOf { kotlin.math.abs(it) } <= 28000)

        val spiky = IntArray(200) { if (it == 0) 5000 else if (it % 2 == 0) 313 else -313 }
        val spikyPcm = pcmOf(*spiky)
        val (spikyOut, spikyGain) = AudioIO.applySoftwareAgcChunk(spikyPcm, spikyPcm.size, currentGain = 10.0)
        assertTrue("spikyGain=$spikyGain", spikyGain <= 28000.0 / 5000.0 + 0.01)
        assertTrue(readSamples(spikyOut).maxOf { kotlin.math.abs(it) } <= 28000)

        val edge = pcmOf(Short.MIN_VALUE.toInt(), 300)
        val (edgeOut, _) = AudioIO.applySoftwareAgcChunk(edge, edge.size, currentGain = 8.0)
        assertEquals(Short.MIN_VALUE.toInt(), readSamples(edgeOut)[0])
    }

    @Test
    fun softwareAgcLeavesNoiseFloorUntouchedAndDecaysGain() {
        val hiss = pcmOf(*IntArray(100) { if (it % 2 == 0) 40 else -40 })
        val (out, gain) = AudioIO.applySoftwareAgcChunk(hiss, hiss.size, currentGain = 1.0)
        assertEquals(1.0, gain, 0.001)
        assertEquals(readSamples(hiss), readSamples(out))

        val (_, decayed) = AudioIO.applySoftwareAgcChunk(hiss, hiss.size, currentGain = 6.0)
        assertTrue("decayed=$decayed", decayed in 4.0..5.9)
    }

    @Test
    fun releaseBtMicIsSafeWithoutContext() {
        val audio = AudioIO()
        audio.releaseBtMic(null)
        audio.stopRecording()
        audio.releaseBtMic(null)
    }

    @Test
    fun recordWavCallsOnStopWhenCancelledImmediately() {
        val prev = AudioIO.inputOverride
        AudioIO.inputOverride = {
            object : AudioIO.PcmInput {
                override fun read(buffer: ByteArray, size: Int): Int = 0
            }
        }
        try {
            val audio = AudioIO()
            var reason: String? = null
            val res = audio.recordWav(
                isCancelled = { false },
                onReady = { audio.stopRecording() },
                onStop = { reason = it },
            )
            assertEquals(AudioIO.RecordResult.Cancelled, res)
            assertEquals("cancelled", reason)
        } finally {
            AudioIO.inputOverride = prev
        }
    }

    @Test
    fun recordWavReturnsCancelledNotNoSpeechWhenStoppedDuringLoop() {
        val prev = AudioIO.inputOverride
        lateinit var audio: AudioIO
        var reads = 0
        AudioIO.inputOverride = {
            object : AudioIO.PcmInput {
                override fun read(buffer: ByteArray, size: Int): Int {
                    reads++
                    if (reads == 2) audio.stopRecording()
                    return minOf(size, 64)
                }
            }
        }
        try {
            audio = AudioIO()
            var reason: String? = null
            var stats: String? = null
            val res = audio.recordWav(
                isCancelled = { false },
                onStats = { stats = it },
                onStop = { reason = it },
            )
            assertEquals(AudioIO.RecordResult.Cancelled, res)
            assertEquals("cancelled", reason)
            assertTrue("stats=$stats", stats?.contains("reason=cancelled") == true)
            assertTrue("stats=$stats", stats?.contains("byFlag=true") == true)
        } finally {
            AudioIO.inputOverride = prev
        }
    }
}
