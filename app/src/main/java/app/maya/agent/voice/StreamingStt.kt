package app.maya.agent.voice

import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamEndpoint
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One spoken command over Sarvam's realtime speech-to-text WebSocket (saaras:v4). Audio is
 * streamed while the user speaks, so the transcript is ready about when they stop, instead of
 * after recording, uploading and transcribing a whole WAV file.
 *
 * The server closes a sentence after a short pause; a command can span several sentences
 * ("Jaya-kku message pannu ... naan late-aa varen"), so every final sentence is kept and joined.
 *
 * Usage: [start] before recording, [sendAudio] for each PCM16 mono 16 kHz chunk, then [awaitFinal].
 * Audio sent before the socket opens is queued. [close] may be called from any thread to abort.
 */
class StreamingStt(
    private val apiKey: String,
    private val mode: String = "codemix",
    private val languageCode: String = "auto",
    private val keyterms: List<String> = emptyList(),
    // 1000 ms: at 700 ms a one-second pause inside a command split it into two sentences.
    private val silenceMs: Int = 1000,
    private val onPartial: ((String) -> Unit)? = null,
    private val onLog: ((String) -> Unit)? = null,
    /** The API origin; only debug builds can point it at the local Sarvam mock ([SarvamEndpoint]). */
    private val baseUrl: String = SarvamEndpoint.baseUrl,
) {
    data class Result(val text: String, val language: String?)

    private val opened = AtomicBoolean(false)
    private val failed = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val pending = ConcurrentLinkedQueue<ByteArray>()
    private val segments = CopyOnWriteArrayList<String>()
    private val signal = Object()

    // Orders queued audio against live sends: without it a chunk queued just after onOpen drained
    // the queue would stay unsent, or a live chunk could overtake older queued audio.
    private val sendLock = Any()

    @Volatile
    private var language: String? = null

    /** The server heard speech that has not been finalised into a sentence yet. */
    @Volatile
    private var speechOpen = false
    private val speechEnded = AtomicBoolean(false)

    @Volatile
    private var socket: WebSocket? = null
    private var startMs = 0L

    /** True once at least one sentence is final and no newer speech is still being transcribed. */
    fun hasFinal(): Boolean = segments.isNotEmpty() && !speechOpen

    /** Everything finalised so far. */
    fun currentText(): String = segments.joinToString(" ")

    fun isFailed(): Boolean = failed.get()

    /** The server's VAD has heard the end of speech at least once in this session. */
    fun speechEnded(): Boolean = speechEnded.get()

    fun start() {
        startMs = System.currentTimeMillis()
        val request = Request.Builder()
            .url(realtimeUrl(baseUrl, languageCode, mode, silenceMs, keyterms))
            .header("API-SUBSCRIPTION-KEY", apiKey)
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(sendLock) {
                    opened.set(true)
                    drain(webSocket)
                }
                onLog?.invoke("open ms=${System.currentTimeMillis() - startMs}")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (json.optString("event")) {
                    "transcript.partial" -> onPartial?.invoke(json.optString("text"))
                    "vad.speech_start" -> speechOpen = true
                    "vad.speech_end" -> {
                        speechEnded.set(true)
                        onLog?.invoke("speech_end ms=${System.currentTimeMillis() - startMs}")
                    }
                    "transcript.final" -> {
                        val segment = json.optString("text").trim()
                        if (segment.isNotEmpty()) {
                            segments.add(segment)
                            json.optString("language").ifBlank { null }?.let { language = it }
                        }
                        speechOpen = false
                        // Metadata only: transcripts are personal and stay out of the logs.
                        onLog?.invoke("final ms=${System.currentTimeMillis() - startMs} lang=${json.optString("language")} chars=${segment.length} segments=${segments.size}")
                        wake()
                    }
                    "error" -> {
                        // Code only: the message text can quote the request, and logs carry metadata.
                        onLog?.invoke("error code=${json.optString("code")} fatal=${json.optBoolean("is_fatal")}")
                        if (json.optBoolean("is_fatal", true)) fail()
                    }
                    // Nothing follows the end of the session, so a waiting awaitFinal returns now
                    // instead of at its timeout, e.g. after "end" when the user said nothing.
                    "session.end" -> close()
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                // The server is closing: answer it, which also ends any wait at once.
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onLog?.invoke("failure type=${t.javaClass.simpleName} code=${response?.code}")
                fail()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.set(true)
                wake()
            }
        })
    }

    private fun wake() {
        synchronized(signal) { signal.notifyAll() }
    }

    private fun fail() {
        failed.set(true)
        wake()
    }

    /**
     * Sends PCM16 mono 16 kHz audio. Each frame carries at most 100 ms (3,200 bytes), so frames stay
     * well under 500 ms whatever buffer size the device's recorder uses.
     */
    fun sendAudio(chunk: ByteArray) {
        if (chunk.isEmpty() || failed.get() || closed.get()) return
        var off = 0
        while (off < chunk.size) {
            val end = minOf(off + MAX_FRAME_BYTES, chunk.size)
            val slice = if (off == 0 && end == chunk.size) chunk else chunk.copyOfRange(off, end)
            synchronized(sendLock) {
                if (failed.get() || closed.get()) return
                val ws = socket
                if (ws == null || !opened.get()) {
                    pending.add(slice)
                } else {
                    drain(ws)
                    ws.send(slice.toByteString())
                }
            }
            off = end
        }
    }

    private fun drain(ws: WebSocket) {
        while (true) {
            val next = pending.poll() ?: break
            ws.send(next.toByteString())
        }
    }

    /**
     * Waits for the transcript after recording stopped. If speech is still being transcribed, ends
     * the session so the buffered audio is finalised. Returns null on failure, timeout or abort with
     * no text, so the caller can fall back to the REST upload. The session is closed on every exit.
     */
    fun awaitFinal(timeoutMs: Long): Result? {
        try {
            if (failed.get() && segments.isEmpty()) return null
            if (!hasFinal()) {
                runCatching { socket?.send(JSONObject().put("event", "end").toString()) }
                val deadline = System.currentTimeMillis() + timeoutMs
                synchronized(signal) {
                    while (!hasFinal() && !closed.get() && !failed.get()) {
                        val left = deadline - System.currentTimeMillis()
                        if (left <= 0) break
                        try {
                            signal.wait(left)
                        } catch (_: InterruptedException) {
                            // Keep the interrupt for the caller; the text so far is still returned.
                            Thread.currentThread().interrupt()
                            break
                        }
                    }
                }
            }
            val text = currentText().trim()
            return if (text.isEmpty()) null else Result(text, language)
        } finally {
            close()
        }
    }

    /** Ends the session; safe from any thread and more than once. A pending [awaitFinal] returns at once. */
    fun close() {
        if (closed.compareAndSet(false, true)) {
            val ws = socket
            // close() refuses a socket that already failed; cancel() still releases it.
            if (ws != null && !runCatching { ws.close(1000, "done") }.getOrDefault(false)) {
                runCatching { ws.cancel() }
            }
        }
        wake()
    }

    companion object {
        private const val MAX_FRAME_BYTES = 3_200
        private const val MAX_KEYTERMS = 50
        private const val MAX_KEYTERM_CHARS = 64

        /**
         * The session URL; [base] is the API origin (wss for https, ws for the debug mock's http).
         * Blank keyterms are dropped before the 50-item cap, so they cannot crowd out real names,
         * and spaces are sent as %20: every query parser reads that as a space, '+' only some.
         */
        fun realtimeUrl(base: String, languageCode: String, mode: String, silenceMs: Int, keyterms: List<String>): String =
            buildString {
                append(SarvamEndpoint.realtimeSttUrl(base))
                append("?model=saaras:v4&stream_type=fast&encoding=linear16&sample_rate=16000")
                append("&language_code=").append(languageCode)
                append("&mode=").append(mode)
                append("&endpointing=vad&silence_duration_ms=").append(silenceMs)
                append("&min_speech_duration_ms=200")
                val terms = JSONArray()
                keyterms.asSequence()
                    .map { it.trim().take(MAX_KEYTERM_CHARS) }
                    .filter { it.isNotEmpty() }
                    .take(MAX_KEYTERMS)
                    .forEach(terms::put)
                if (terms.length() > 0) {
                    append("&keyterms=").append(URLEncoder.encode(terms.toString(), "UTF-8").replace("+", "%20"))
                }
            }

        // Built from the REST client so the socket shares its dispatcher, connection pool and TLS
        // setup. A socket needs no read timeout; pings keep an idle mobile connection alive.
        private val client: OkHttpClient by lazy {
            SarvamClient.sharedHttpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }
    }
}
