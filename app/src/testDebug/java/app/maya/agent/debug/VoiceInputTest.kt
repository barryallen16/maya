package app.maya.agent.debug

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoiceInputTest {
    private fun wav(rate: Int, channels: Int, samples: ShortArray, format: Int = 1, extraChunk: Boolean = false): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { samples.forEach { putShort(it) } }.array()
        val extra = if (extraChunk) 8 + 4 else 0
        val out = ByteBuffer.allocate(44 + extra + data.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + extra + data.size).put("WAVE".toByteArray())
        out.put("fmt ".toByteArray()).putInt(16).putShort(format.toShort()).putShort(channels.toShort())
            .putInt(rate).putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        if (extraChunk) out.put("LIST".toByteArray()).putInt(4).put("INFO".toByteArray())
        out.put("data".toByteArray()).putInt(data.size).put(data)
        return out.array()
    }

    private fun samples(pcm: ByteArray): ShortArray {
        val buf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray(pcm.size / 2) { buf.getShort(it * 2) }
    }

    @Test
    fun keeps16kMonoAsIs() {
        val input = shortArrayOf(0, 100, -100, 32767, -32768)
        assertArrayEquals(input, samples(VoiceInput.readWavAs16kMono(wav(16_000, 1, input))))
    }

    @Test
    fun downmixesAndResamples48kStereo() {
        val frames = 480 // 10 ms
        val stereo = ShortArray(frames * 2) { if (it % 2 == 0) 1_000 else 3_000 }
        val out = samples(VoiceInput.readWavAs16kMono(wav(48_000, 2, stereo)))
        assertEquals(160, out.size)
        assertEquals(2_000, out[80].toInt())
    }

    @Test
    fun skipsChunksItDoesNotKnow() {
        val input = shortArrayOf(1, 2, 3, 4)
        assertArrayEquals(input, samples(VoiceInput.readWavAs16kMono(wav(16_000, 1, input, extraChunk = true))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFloatAudio() {
        VoiceInput.readWavAs16kMono(wav(16_000, 1, shortArrayOf(0, 0), format = 3))
    }
}
