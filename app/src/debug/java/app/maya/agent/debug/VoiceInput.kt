package app.maya.agent.debug

import android.content.Context
import app.maya.agent.service.RawLog
import app.maya.agent.voice.AudioIO
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Debug-only stand-in for the microphone. Each listening turn (the command, the answer to a yes/no
 * question, the answer to a follow-up question) reads the next audio file, paced in real time, then
 * silence. From there on the audio takes the microphone's path: Silero VAD, streaming STT and the
 * end-of-speech rules.
 *
 * Turn specs: an absolute path, a file name under `files/voice/` (internal or external app storage),
 * or `silence` (a turn in which the user says nothing).
 *
 * While a session is armed the real microphone is never used: a turn with no file left hears
 * silence. The session ends [SESSION_MS] after it was armed.
 */
object VoiceInput {
    private class Turn(val label: String, val pcm: ByteArray, val leadMs: Int, val speechEndByte: Int)

    private val turns = ConcurrentLinkedQueue<Turn>()
    private val turnIndex = AtomicInteger(0)

    @Volatile
    private var armedUntilMs = 0L

    @Volatile
    private var tailNoise = 0

    /** Queues the turns and routes the next recordings to them. Returns an error message, or null. */
    fun arm(context: Context, specs: List<String>, leadMs: Int, noiseAmplitude: Int): String? {
        val loaded = ArrayList<Turn>()
        for (spec in specs) {
            if (spec.equals("silence", ignoreCase = true)) {
                loaded.add(Turn("silence", ByteArray(0), leadMs, -1))
                continue
            }
            val file = resolve(context, spec) ?: return "not_found file=$spec"
            val pcm = runCatching { readWavAs16kMono(file.readBytes()) }.getOrElse {
                return "unreadable file=${file.name} type=${it.javaClass.simpleName}"
            }
            loaded.add(Turn(file.name, pcm, leadMs, lastVoicedByte(pcm)))
        }
        turns.clear()
        turns.addAll(loaded)
        turnIndex.set(0)
        tailNoise = noiseAmplitude.coerceIn(0, 2_000)
        armedUntilMs = System.currentTimeMillis() + SESSION_MS
        AudioIO.inputOverride = { next() }
        return null
    }

    fun clear() {
        turns.clear()
        armedUntilMs = 0L
    }

    private fun next(): AudioIO.PcmInput? {
        if (System.currentTimeMillis() > armedUntilMs) return null
        val n = turnIndex.incrementAndGet()
        val turn = turns.poll()
        if (turn == null) {
            RawLog.log("voice_input", "turn=$n source=silence reason=no_file_left")
            return PacedInput(n, Turn("silence", ByteArray(0), 0, -1), tailNoise)
        }
        val audioMs = turn.pcm.size / BYTES_PER_MS
        val speechEndMs = if (turn.speechEndByte >= 0) turn.leadMs + turn.speechEndByte / BYTES_PER_MS else -1
        RawLog.log("voice_input", "turn=$n source=${turn.label} audioMs=$audioMs leadMs=${turn.leadMs} speechEndMs=$speechEndMs left=${turns.size}")
        return PacedInput(n, turn, tailNoise)
    }

    /**
     * Delivers lead silence, the clip, then silence for as long as the recorder keeps reading, at
     * 32 bytes per millisecond like a 16 kHz microphone.
     */
    private class PacedInput(private val n: Int, private val turn: Turn, private val noise: Int) : AudioIO.PcmInput {
        private val leadBytes = turn.leadMs * BYTES_PER_MS
        private var position = 0L
        private var startNs = 0L
        private var endLogged = turn.speechEndByte < 0
        private var seed = 0x2545F491

        override fun read(buffer: ByteArray, size: Int): Int {
            val count = size - size % 2
            if (count <= 0) return 0
            if (startNs == 0L) startNs = System.nanoTime()
            var i = 0
            while (i < count) {
                val clipPos = position + i - leadBytes
                val sample = if (clipPos >= 0 && clipPos + 1 < turn.pcm.size) {
                    ((turn.pcm[clipPos.toInt() + 1].toInt() shl 8) or (turn.pcm[clipPos.toInt()].toInt() and 0xFF))
                } else {
                    dither()
                }
                buffer[i] = (sample and 0xFF).toByte()
                buffer[i + 1] = ((sample shr 8) and 0xFF).toByte()
                i += 2
            }
            position += count
            // Block until this audio would have been captured by a real microphone.
            val dueNs = startNs + position * 1_000_000L / BYTES_PER_MS
            val waitNs = dueNs - System.nanoTime()
            if (waitNs > 0) Thread.sleep(waitNs / 1_000_000L, (waitNs % 1_000_000L).toInt())
            if (!endLogged && position >= leadBytes + turn.speechEndByte) {
                endLogged = true
                val speechEndEpochMs = System.currentTimeMillis() - (position - leadBytes - turn.speechEndByte) / BYTES_PER_MS
                RawLog.log("voice_input", "speech_end turn=$n epochMs=$speechEndEpochMs")
            }
            return count
        }

        override fun close() {
            RawLog.log("voice_input", "close turn=$n deliveredMs=${position / BYTES_PER_MS}")
        }

        /** Low noise floor after the clip (0 = digital silence), so the VAD hears a quiet room. */
        private fun dither(): Int {
            if (noise <= 0) return 0
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            return (seed % (noise + 1))
        }
    }

    private fun resolve(context: Context, spec: String): File? {
        val direct = File(spec)
        if (direct.isAbsolute) return direct.takeIf { it.canRead() }
        val candidates = listOfNotNull(
            File(context.filesDir, "voice/$spec"),
            context.getExternalFilesDir("voice")?.let { File(it, spec) },
        )
        return candidates.firstOrNull { it.canRead() }
    }

    /** Last sample above a speech-like amplitude, as a byte offset, or -1 for a silent clip. */
    private fun lastVoicedByte(pcm: ByteArray): Int {
        var i = pcm.size - 2
        while (i >= 0) {
            val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
            if (abs(s) > VOICED_AMPLITUDE) return i
            i -= 2
        }
        return -1
    }

    /** PCM WAV (16-bit, any rate, any channel count) to 16 kHz mono PCM16, little endian. */
    internal fun readWavAs16kMono(bytes: ByteArray): ByteArray {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "not a WAV file" }
        var pos = 12
        var channels = 0
        var rate = 0
        var bits = 0
        var data: ByteArray? = null
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = buf.getInt(pos + 4).let { if (it < 0 || pos + 8 + it > bytes.size) bytes.size - pos - 8 else it }
            when (id) {
                "fmt " -> {
                    val format = buf.getShort(pos + 8).toInt() and 0xFFFF
                    require(format == 1 || format == 0xFFFE) { "not PCM" }
                    channels = buf.getShort(pos + 10).toInt()
                    rate = buf.getInt(pos + 12)
                    bits = buf.getShort(pos + 22).toInt()
                }
                "data" -> data = bytes.copyOfRange(pos + 8, pos + 8 + len)
            }
            pos += 8 + len + (len and 1)
        }
        val raw = requireNotNull(data) { "no data chunk" }
        require(bits == 16 && channels >= 1 && rate > 0) { "need 16-bit PCM" }
        val frames = raw.size / (2 * channels)
        val mono = ShortArray(frames)
        val src = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) sum += src.getShort((f * channels + c) * 2).toInt()
            mono[f] = (sum / channels).toShort()
        }
        val out = if (rate == SAMPLE_RATE) mono else {
            val n = (frames.toLong() * SAMPLE_RATE / rate).toInt()
            ShortArray(n) { j ->
                val x = j.toDouble() * rate / SAMPLE_RATE
                val i0 = x.toInt().coerceAtMost(frames - 1)
                val i1 = (i0 + 1).coerceAtMost(frames - 1)
                (mono[i0] + (mono[i1] - mono[i0]) * (x - i0)).toInt().toShort()
            }
        }
        val result = ByteBuffer.allocate(out.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        out.forEach { result.putShort(it) }
        return result.array()
    }

    private const val SAMPLE_RATE = 16_000
    private const val BYTES_PER_MS = 32
    private const val VOICED_AMPLITUDE = 500
    private const val SESSION_MS = 90_000L
}
