package app.maya.agent.voice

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
    private fun pcm(n: Int): ByteArray = ByteArray(n) { (it * 7 + 3).toByte() }

    /** Feeds [input] in the given chunk sizes and returns every emitted piece. */
    private fun feed(assembler: PcmStreamAssembler, input: ByteArray, sizes: List<Int>): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var off = 0
        var i = 0
        while (off < input.size) {
            val n = minOf(sizes[i % sizes.size], input.size - off)
            out.add(assembler.accept(input.copyOfRange(off, off + n)))
            off += n
            i++
        }
        return out
    }

    private fun joined(parts: List<ByteArray>): ByteArray {
        val all = ByteArrayOutputStream()
        parts.forEach { all.write(it) }
        return all.toByteArray()
    }

    @Test
    fun rawPcmSplitMidSampleIsReassembledIntoWholeSamples() {
        val input = pcm(1_001)
        val parts = feed(PcmStreamAssembler(), input, listOf(3, 1, 7, 2, 513))
        assertTrue(parts.all { it.size % 2 == 0 })
        // The trailing odd byte cannot form a sample and is held back.
        assertArrayEquals(input.copyOf(1_000), joined(parts))
    }

    @Test
    fun wavHeaderSplitAcrossChunksIsStrippedAndRateRead() {
        val body = pcm(600)
        val wav = AudioIO.wrapWav(body, 22_050, 1, 16)
        val assembler = PcmStreamAssembler()
        val parts = feed(assembler, wav, listOf(2, 5, 11, 30, 100))
        assertArrayEquals(body, joined(parts))
        assertEquals(22_050, assembler.sampleRate)
    }

    @Test
    fun wavHeaderWithExtraChunkBeforeDataIsSkipped() {
        val body = pcm(64)
        val list = ByteBuffer.allocate(8 + 6).order(ByteOrder.LITTLE_ENDIAN)
            .put("LIST".toByteArray()).putInt(5).put(byteArrayOf(1, 2, 3, 4, 5, 0)).array()
        val plain = AudioIO.wrapWav(body, 24_000, 1, 16)
        // RIFF header and fmt chunk (36 bytes), then LIST (odd size, padded), then data.
        val wav = plain.copyOfRange(0, 36) + list + plain.copyOfRange(36, plain.size)
        val assembler = PcmStreamAssembler()
        assertArrayEquals(body, joined(feed(assembler, wav, listOf(9))))
        assertEquals(24_000, assembler.sampleRate)
    }

    @Test
    fun tinyFirstChunkWaitsUntilFormatIsKnown() {
        val assembler = PcmStreamAssembler()
        assertEquals(0, assembler.accept(byteArrayOf(1, 2)).size)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), assembler.accept(byteArrayOf(3, 4)))
        assertNull(assembler.sampleRate)
    }

    @Test
    fun payloadUsesStreamingFieldNamesAndRawPcm() {
        val p = StreamingTts.buildPayload("hi", "ta-IN", "gokul_ta_narration", 3.0, 24_000)
        assertEquals("ta-IN", p.getString("language_code"))
        assertFalse(p.has("target_language_code"))
        assertEquals("linear16", p.getString("output_audio_codec"))
        assertEquals(24_000, p.getInt("speech_sample_rate"))
        assertEquals(2.0, p.getDouble("pace"), 0.0)
        assertEquals("bulbul:v4-flash", p.getString("model"))
        assertEquals("gokul_ta_narration", p.getString("speaker"))
        assertFalse(StreamingTts.buildPayload("hi", "ta-IN", null, 1.0, 24_000).has("speaker"))
    }

    @Test
    fun drainedOnlyOnceEveryRealFrameHasPlayed() {
        assertFalse(StreamingTts.isDrained(playbackHeadFrames = 999, framesWritten = 1_000))
        assertTrue(StreamingTts.isDrained(playbackHeadFrames = 1_000, framesWritten = 1_000))
        assertTrue(StreamingTts.isDrained(playbackHeadFrames = 1_500, framesWritten = 1_000))
    }
}
