package app.maya.agent.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamEndpoint
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class StreamingTts(
    private val apiKey: String,
    private val http: OkHttpClient = SarvamClient.sharedHttpClient,
    private val baseUrl: String = SarvamEndpoint.baseUrl,
    private val onLog: ((String) -> Unit)? = null,
    private val firstAudioTimeoutMs: Long = FIRST_AUDIO_TIMEOUT_MS,
) {
    class Result(val pcm: ByteArray?, val sampleRate: Int, val startedAudio: Boolean, val firstAudioMs: Long)

    private val lock = Any()

    @Volatile
    private var call: Call? = null

    @Volatile
    private var track: AudioTrack? = null

    @Volatile
    private var stopped = false

    fun stop() {
        stopped = true
        call?.cancel()
        synchronized(lock) { track?.let { runCatching { it.pause(); it.flush(); it.stop() } } }
    }

    fun speak(
        text: String,
        languageCode: String = SarvamClient.DEFAULT_TTS_LANGUAGE,
        speaker: String? = SarvamClient.DEFAULT_SPEAKER,
        pace: Double = 1.0,
        btPreRollMs: Int = 0,
        useCloneEndpoint: Boolean = false,
        isCancelled: () -> Boolean = { false },
        beforeFirstAudio: () -> Unit = {},
    ): Result {
        val start = System.currentTimeMillis()
        fun aborted() = stopped || isCancelled()
        fun result(pcm: ByteArray?, rate: Int, started: Boolean, firstMs: Long) = Result(pcm, rate, started, firstMs)
        if (aborted()) return result(null, SAMPLE_RATE, false, -1)

        val isClone = useCloneEndpoint && !speaker.isNullOrBlank()
        val normalizedCloneLang = if (isClone) SarvamClient.normalizeCloneLanguage(languageCode) else null
        if (isClone && normalizedCloneLang == null) {
            onLog?.invoke("clone_unsupported_lang")
            return result(null, SAMPLE_RATE, false, -1)
        }
        val chunks = if (isClone) SarvamClient.chunkTextForClone(text) else listOf(text)
        if (chunks.isEmpty()) return result(null, SAMPLE_RATE, false, -1)

        val whole = ByteArrayOutputStream()
        var audioTrack: AudioTrack? = null
        var framesWritten = 0L
        var firstAudioMs = -1L
        var rate = SAMPLE_RATE
        val timedOut = AtomicBoolean(false)
        val firstAudioSeen = AtomicBoolean(false)
        var timeoutTask: ScheduledFuture<*>? = null
        try {
            for (chunkText in chunks) {
                if (aborted()) return result(null, rate, audioTrack != null, firstAudioMs)
                val request = if (isClone) {
                    val body = MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("voice_id", speaker!!)
                        .addFormDataPart("text", chunkText)
                        .addFormDataPart("language_code", normalizedCloneLang!!)
                        .build()
                    Request.Builder()
                        .url("$baseUrl/voices/clone/stream")
                        .header("api-subscription-key", apiKey)
                        .post(body)
                        .build()
                } else {
                    Request.Builder()
                        .url("$baseUrl/text-to-speech/stream")
                        .header("api-subscription-key", apiKey)
                        .post(buildPayload(chunkText, languageCode, speaker, pace, SAMPLE_RATE).toString().toRequestBody(JSON_MEDIA))
                        .build()
                }
                val c = http.newCall(request)
                call = c
                if (firstAudioTimeoutMs > 0L && !firstAudioSeen.get()) {
                    timeoutTask?.cancel(false)
                    timeoutTask = TIMEOUT_SCHEDULER.schedule(
                        {
                            if (!aborted() && !firstAudioSeen.get()) {
                                timedOut.set(true)
                                onLog?.invoke("first_audio_timeout ms=$firstAudioTimeoutMs")
                                c.cancel()
                            }
                        },
                        firstAudioTimeoutMs,
                        TimeUnit.MILLISECONDS,
                    )
                }
                val response = try {
                    c.execute()
                } catch (e: IOException) {
                    timeoutTask?.cancel(false)
                    call = null
                    if (!timedOut.get()) {
                        onLog?.invoke("connect_failed type=${e.javaClass.simpleName} ms=${System.currentTimeMillis() - start}")
                    }
                    return result(null, rate, audioTrack != null, firstAudioMs)
                } catch (t: Throwable) {
                    timeoutTask?.cancel(false)
                    call = null
                    throw t
                }
                val assembler = PcmStreamAssembler()
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        onLog?.invoke("http=${resp.code} ms=${System.currentTimeMillis() - start}")
                        return result(null, rate, audioTrack != null, firstAudioMs)
                    }
                    val input = resp.body?.byteStream() ?: return result(null, rate, audioTrack != null, firstAudioMs)
                    val buf = ByteArray(READ_BUFFER_BYTES)
                    while (true) {
                        if (aborted()) return result(null, rate, audioTrack != null, firstAudioMs)
                        val n = input.read(buf)
                        if (n < 0) break
                        val pcm = assembler.accept(buf, n)
                        if (pcm.isEmpty()) continue
                        whole.write(pcm)
                        val t = audioTrack ?: run {
                            rate = assembler.sampleRate ?: SAMPLE_RATE
                            beforeFirstAudio()
                            if (aborted()) return result(null, rate, false, -1)
                            val opened = openTrack(rate) ?: return result(null, rate, false, -1)
                            synchronized(lock) {
                                if (aborted()) {
                                    runCatching { opened.release() }
                                    return result(null, rate, false, -1)
                                }
                                audioTrack = opened
                                track = opened
                                opened.play()
                                firstAudioSeen.set(true)
                            }
                            firstAudioMs = System.currentTimeMillis() - start
                            timeoutTask?.cancel(false)
                            onLog?.invoke("first_audio ms=$firstAudioMs rate=$rate preRollMs=$btPreRollMs")
                            val preRollLen = preRollBytes(rate, btPreRollMs)
                            if (preRollLen > 0) {
                                if (!writeFully(opened, ByteArray(preRollLen), ::aborted)) return result(null, rate, true, firstAudioMs)
                                framesWritten += preRollLen / 2
                            }
                            onLog?.invoke("audible_start ms=${System.currentTimeMillis() - start} preRollMs=$btPreRollMs")
                            opened
                        }
                        if (!writeFully(t, pcm, ::aborted)) return result(null, rate, true, firstAudioMs)
                        framesWritten += pcm.size / 2
                    }
                }
            }
            val t = audioTrack ?: return result(null, rate, false, -1)
            writeFully(t, ByteArray(t.bufferSizeInFrames * 2), ::aborted)
            val deadline = System.currentTimeMillis() + minOf(framesWritten * 1000L / rate + DRAIN_MARGIN_MS, MAX_DRAIN_WAIT_MS)
            while (!aborted() && System.currentTimeMillis() < deadline) {
                if (isDrained(t.playbackHeadPosition.toLong() and 0xFFFFFFFFL, framesWritten)) break
                try {
                    Thread.sleep(DRAIN_POLL_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            val complete = !aborted()
            onLog?.invoke("done ms=${System.currentTimeMillis() - start} frames=$framesWritten complete=$complete")
            return result(if (complete) whole.toByteArray() else null, rate, true, firstAudioMs)
        } catch (e: IOException) {
            if (!timedOut.get() || firstAudioSeen.get()) {
                onLog?.invoke("read_failed type=${e.javaClass.simpleName} started=${audioTrack != null}")
            }
            return result(null, rate, audioTrack != null, firstAudioMs)
        } finally {
            timeoutTask?.cancel(false)
            audioTrack?.let { t ->
                synchronized(lock) { track = null }
                runCatching { t.pause() }
                runCatching { t.flush() }
                runCatching { t.release() }
            }
            call = null
        }
    }

    private fun openTrack(sampleRate: Int): AudioTrack? = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val bufferBytes = maxOf(minBuf, sampleRate * 2 * TRACK_BUFFER_MS / 1000)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferBytes)
            .build()
        if (t.state != AudioTrack.STATE_INITIALIZED) {
            t.release()
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { t.setStartThresholdInFrames(minOf(t.bufferSizeInFrames, sampleRate * START_THRESHOLD_MS / 1000)) }
        }
        t
    }.getOrNull()

    private fun writeFully(t: AudioTrack, pcm: ByteArray, aborted: () -> Boolean): Boolean {
        var off = 0
        while (off < pcm.size) {
            if (aborted()) return false
            val n = t.write(pcm, off, pcm.size - off)
            if (n <= 0) return false
            off += n
        }
        return true
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        const val BT_PRE_ROLL_MS = 350
        const val FIRST_AUDIO_TIMEOUT_MS = 2_500L
        private val TIMEOUT_SCHEDULER = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "maya-tts-timeout").apply { isDaemon = true }
        }
        private const val READ_BUFFER_BYTES = 4_096
        private const val TRACK_BUFFER_MS = 400
        private const val START_THRESHOLD_MS = 80
        private const val DRAIN_MARGIN_MS = 1_500L
        private const val MAX_DRAIN_WAIT_MS = 4_000L
        private const val DRAIN_POLL_MS = 20L
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun preRollBytes(sampleRate: Int, ms: Int): Int {
            if (sampleRate <= 0 || ms <= 0) return 0
            return (sampleRate * 2L * ms / 1000L).toInt() and -2
        }

        fun buildPayload(text: String, languageCode: String, speaker: String?, pace: Double, sampleRate: Int): JSONObject =
            JSONObject()
                .put("text", text)
                .put("language_code", languageCode)
                .put("model", SarvamClient.MODEL_BULBUL)
                .put("pace", pace.coerceIn(0.5, 2.0))
                .put("speech_sample_rate", sampleRate)
                .put("output_audio_codec", "linear16")
                .apply { if (!speaker.isNullOrBlank()) put("speaker", speaker) }

        fun isDrained(playbackHeadFrames: Long, framesWritten: Long): Boolean = playbackHeadFrames >= framesWritten
    }
}

class PcmStreamAssembler {
    var sampleRate: Int? = null
        private set

    private var headerDecided = false
    private val headerBuffer = ByteArrayOutputStream()
    private var carry: Int = -1

    fun accept(chunk: ByteArray, length: Int = chunk.size): ByteArray {
        var data = chunk.copyOf(length)
        if (!headerDecided) {
            headerBuffer.write(data)
            val buffered = headerBuffer.toByteArray()
            if (buffered.size < 4) return EMPTY
            if (!startsWith(buffered, 0, "RIFF")) {
                headerDecided = true
                data = buffered
            } else {
                val dataStart = findDataStart(buffered)
                when {
                    dataStart != null -> {
                        headerDecided = true
                        data = buffered.copyOfRange(dataStart, buffered.size)
                    }
                    buffered.size > MAX_HEADER_BYTES -> {
                        headerDecided = true
                        data = buffered
                    }
                    else -> return EMPTY
                }
            }
            headerBuffer.reset()
        }
        return align(data)
    }

    private fun align(data: ByteArray): ByteArray {
        val total = data.size + if (carry >= 0) 1 else 0
        if (total == 0) return EMPTY
        val out = ByteArray(total - total % 2)
        var src = 0
        var dst = 0
        if (carry >= 0 && out.isNotEmpty()) {
            out[dst++] = carry.toByte()
            carry = -1
        }
        while (dst < out.size) out[dst++] = data[src++]
        if (src < data.size) carry = data[src].toInt() and 0xFF
        return out
    }

    private fun findDataStart(b: ByteArray): Int? {
        if (b.size < 12) return null
        var pos = 12
        while (pos + 8 <= b.size) {
            val size = le32(b, pos + 4)
            val body = pos + 8
            if (startsWith(b, pos, "data")) return body
            if (startsWith(b, pos, "fmt ") && size >= 8) {
                if (body + 8 > b.size) return null
                val parsed = le32(b, body + 4).toInt()
                if (parsed in 8_000..48_000) sampleRate = parsed
            }
            if (size >= MAX_HEADER_BYTES.toLong()) return null
            val next = body + size + (size and 1L)
            if (next > MAX_HEADER_BYTES) return null
            pos = next.toInt()
        }
        return null
    }

    private fun startsWith(b: ByteArray, at: Int, tag: String): Boolean =
        at + 4 <= b.size && (0 until 4).all { b[at + it] == tag[it].code.toByte() }

    private fun le32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or
            ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

    private companion object {
        val EMPTY = ByteArray(0)
        const val MAX_HEADER_BYTES = 4_096
    }
}
