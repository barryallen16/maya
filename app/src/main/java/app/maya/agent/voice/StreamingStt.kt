package app.maya.agent.voice

import app.maya.agent.sarvam.SarvamEndpoint
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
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
 * Audio sent before the socket opens is queued.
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
    private val baseUrl: String = SarvamEndpoint.baseUrl,
) {
    data class Result(val text: String, val language: String?)

    private val opened = AtomicBoolean(false)
    private val failed = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val pending = ConcurrentLinkedQueue<ByteArray>()
    private val segments = CopyOnWriteArrayList<String>()
    private val signal = Object()

    @Volatile
    private var language: String? = null

    /** The server heard speech that has not been finalised into a sentence yet. */
    @Volatile
    private var speechOpen = false
    private val speechEnded = AtomicBoolean(false)
    private var socket: WebSocket? = null
    private var startMs = 0L

    /** True once at least one sentence is final and no newer speech is still being transcribed. */
    fun hasFinal(): Boolean = segments.isNotEmpty() && !speechOpen

    /** Everything finalised so far. */
    fun currentText(): String = segments.joinToString(" ")

    fun isFailed(): Boolean = failed.get()

    fun speechEnded(): Boolean = speechEnded.get()

    fun start() {
        startMs = System.currentTimeMillis()
        val request = Request.Builder()
            .url(realtimeUrl(baseUrl, languageCode, mode, silenceMs, keyterms))
            .header("API-SUBSCRIPTION-KEY", apiKey)
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.set(true)
                onLog?.invoke("open ms=${System.currentTimeMillis() - startMs}")
                drain(webSocket)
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
                        val text1 = json.optString("text").trim()
                        if (text1.isNotEmpty()) {
                            segments.add(text1)
                            json.optString("language").ifBlank { null }?.let { language = it }
                        }
                        speechOpen = false
                        // Metadata only: transcripts are personal and stay out of the logs.
                        onLog?.invoke("final ms=${System.currentTimeMillis() - startMs} lang=${json.optString("language")} chars=${text1.length} segments=${segments.size}")
                        wake()
                    }
                    "error" -> {
                        onLog?.invoke("error code=${json.optString("code")} fatal=${json.optBoolean("is_fatal")} msg=${json.optString("message").take(160)}")
                        if (json.optBoolean("is_fatal", true)) fail()
                    }
                }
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

    /** Sends one chunk of PCM16 mono 16 kHz audio (keep chunks under 500 ms). */
    fun sendAudio(chunk: ByteArray) {
        if (failed.get() || closed.get()) return
        val ws = socket
        if (ws == null || !opened.get()) {
            pending.add(chunk)
            return
        }
        drain(ws)
        ws.send(chunk.toByteString())
    }

    private fun drain(ws: WebSocket) {
        while (true) {
            val next = pending.poll() ?: break
            ws.send(next.toByteString())
        }
    }

    /**
     * Waits for the transcript after recording stopped. If speech is still being transcribed, ends
     * the session so the buffered audio is finalised. Returns null on failure or timeout with no
     * text, so the caller can fall back to the REST upload.
     */
    fun awaitFinal(timeoutMs: Long): Result? {
        if (failed.get() && segments.isEmpty()) { close(); return null }
        if (!hasFinal()) {
            runCatching { socket?.send(JSONObject().put("event", "end").toString()) }
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(signal) {
                while (!hasFinal() && !closed.get() && !failed.get()) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    signal.wait(left)
                }
            }
        }
        close()
        val text = currentText().trim()
        return if (text.isEmpty()) null else Result(text, language)
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { socket?.close(1000, "done") }
        }
    }

    companion object {
        /** The session URL; [base] is the API origin (wss for https, ws for the debug mock's http). */
        fun realtimeUrl(base: String, languageCode: String, mode: String, silenceMs: Int, keyterms: List<String>): String =
            buildString {
                append(SarvamEndpoint.realtimeSttUrl(base))
                append("?model=saaras:v4&stream_type=fast&encoding=linear16&sample_rate=16000")
                append("&language_code=").append(languageCode)
                append("&mode=").append(mode)
                append("&endpointing=vad&silence_duration_ms=").append(silenceMs)
                append("&min_speech_duration_ms=200")
                if (keyterms.isNotEmpty()) {
                    val arr = JSONArray()
                    keyterms.take(50).forEach { t -> t.trim().take(64).takeIf { it.isNotEmpty() }?.let(arr::put) }
                    append("&keyterms=").append(URLEncoder.encode(arr.toString(), "UTF-8"))
                }
            }

        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }
    }
}
