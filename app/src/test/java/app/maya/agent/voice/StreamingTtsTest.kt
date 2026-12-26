package app.maya.agent.voice

import app.maya.agent.sarvam.SarvamClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class StreamingTtsTest {
    private fun wavOf(sampleRate: Int, pcm: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(36 + pcm.size)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16)
        out.putShort(1)
        out.putShort(1)
        out.putInt(sampleRate)
        out.putInt(sampleRate * 2)
        out.putShort(2)
        out.putShort(16)
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(pcm.size)
        out.put(pcm)
        return out.array()
    }

    private fun oversizedRiffHeader(junkSize: Int): ByteArray {
        val out = ByteBuffer.allocate(20 + junkSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(12 + junkSize)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("JUNK".toByteArray(Charsets.US_ASCII))
        out.putInt(junkSize)
        out.put(ByteArray(junkSize))
        return out.array()
    }

    @Test
    fun stripsWavHeaderAndExtractsSampleRateAcrossOddChunks() {
        val pcm = ByteArray(18) { (it + 1).toByte() }
        val wav = wavOf(24_000, pcm)

        for (chunkSize in listOf(1, 3, 5)) {
            val assembler = PcmStreamAssembler()
            val collected = ByteArrayOutputStream()
            var offset = 0
            while (offset < wav.size) {
                val end = minOf(offset + chunkSize, wav.size)
                val out = assembler.accept(wav.copyOfRange(offset, end))
                assertEquals(0, out.size % 2)
                collected.write(out)
                offset = end
            }
            assertEquals(24_000, assembler.sampleRate)
            assertArrayEquals(pcm, collected.toByteArray())
        }
    }

    @Test
    fun carriesOddByteAcrossRawHeaderlessPcmChunks() {
        val assembler = PcmStreamAssembler()
        assertEquals(0, assembler.accept(byteArrayOf(0x11, 0x22, 0x33)).size)
        assertArrayEquals(byteArrayOf(0x11, 0x22, 0x33, 0x44), assembler.accept(byteArrayOf(0x44, 0x55)))
        assertArrayEquals(byteArrayOf(0x55, 0x66, 0x77, 0x88.toByte()), assembler.accept(byteArrayOf(0x66, 0x77, 0x88.toByte())))
        assertEquals(0, assembler.accept(byteArrayOf(0x01, 0x02, 0x03), 1).size)
        assertArrayEquals(byteArrayOf(0x01, 0x04), assembler.accept(byteArrayOf(0x04)))
        assertNull(assembler.sampleRate)
    }

    @Test
    fun flushesOversizedUnterminatedRiffHeaderAndContinuesStreaming() {
        val boundaryAssembler = PcmStreamAssembler()
        val exactLimit = oversizedRiffHeader(4_076)
        assertEquals(0, boundaryAssembler.accept(exactLimit).size)
        val tail = byteArrayOf(0x01, 0x02)
        assertArrayEquals(exactLimit + tail, boundaryAssembler.accept(tail))
        val after = byteArrayOf(0x03, 0x04)
        assertArrayEquals(after, boundaryAssembler.accept(after))
        assertNull(boundaryAssembler.sampleRate)

        val largeAssembler = PcmStreamAssembler()
        val huge = oversizedRiffHeader(5_000)
        assertArrayEquals(huge, largeAssembler.accept(huge))
        val next = byteArrayOf(0x0A, 0x0B)
        assertArrayEquals(next, largeAssembler.accept(next))
        assertNull(largeAssembler.sampleRate)
    }

    @Test
    fun buildsPayloadWithExpectedFieldsClampedPaceAndOptionalSpeaker() {
        val full = StreamingTts.buildPayload("Hello", "ta-IN", "anushka", 1.2, 24_000)
        assertEquals("Hello", full.getString("text"))
        assertEquals("ta-IN", full.getString("language_code"))
        assertFalse(full.has("target_language_code"))
        assertEquals("linear16", full.getString("output_audio_codec"))
        assertEquals(SarvamClient.MODEL_BULBUL, full.getString("model"))
        assertEquals(1.2, full.getDouble("pace"), 0.0001)
        assertEquals(24_000, full.getInt("speech_sample_rate"))
        assertEquals("anushka", full.getString("speaker"))

        val lowPace = StreamingTts.buildPayload("Hi", "en-IN", null, 0.1, 16_000)
        assertEquals(0.5, lowPace.getDouble("pace"), 0.0001)
        assertEquals(16_000, lowPace.getInt("speech_sample_rate"))
        assertFalse(lowPace.has("speaker"))

        val highPaceEmptySpeaker = StreamingTts.buildPayload("Hi", "en-IN", "", 3.5, 24_000)
        assertEquals(2.0, highPaceEmptySpeaker.getDouble("pace"), 0.0001)
        assertFalse(highPaceEmptySpeaker.has("speaker"))

        val blankSpeaker = StreamingTts.buildPayload("Hi", "en-IN", "   ", 1.0, 24_000)
        assertFalse(blankSpeaker.has("speaker"))
    }

    @Test
    fun checksIsDrainedBoundaries() {
        assertFalse(StreamingTts.isDrained(99L, 100L))
        assertTrue(StreamingTts.isDrained(100L, 100L))
        assertTrue(StreamingTts.isDrained(101L, 100L))
        assertTrue(StreamingTts.isDrained(0L, 0L))
    }
}
