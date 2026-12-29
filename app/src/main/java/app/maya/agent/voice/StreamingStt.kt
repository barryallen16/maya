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

class StreamingStt(
    private val apiKey: String,
    private val mode: String = "codemix",
    private val languageCode: String = "auto",
    private val keyterms: List<String> = emptyList(),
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

    private val sendLock = Any()

    @Volatile
    private var language: String? = null

    @Volatile
    private var speechOpen = false

    @Volatile
    private var socket: WebSocket? = null
    private var startMs = 0L

    fun hasFinal(): Boolean = segments.isNotEmpty() && !speechOpen

    fun currentText(): String = segments.joinToString(" ")

    fun isFailed(): Boolean = failed.get()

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
                    "vad.speech_end" -> onLog?.invoke("speech_end ms=${System.currentTimeMillis() - startMs}")
                    "transcript.final" -> {
                        val segment = json.optString("text").trim()
                        if (segment.isNotEmpty()) {
                            segments.add(segment)
                            json.optString("language").ifBlank { null }?.let { language = it }
                        }
                        speechOpen = false
                        onLog?.invoke("final ms=${System.currentTimeMillis() - startMs} lang=${json.optString("language")} chars=${segment.length} segments=${segments.size}")
                        wake()
                    }
                    "error" -> {
                        onLog?.invoke("error code=${json.optString("code")} fatal=${json.optBoolean("is_fatal")}")
                        if (json.optBoolean("is_fatal", true)) fail()
                    }
                    "session.end" -> close()
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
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

    fun close() {
        if (closed.compareAndSet(false, true)) {
            val ws = socket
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

        fun looksTruncated(audioWavBytes: Int, text: String): Boolean =
            audioWavBytes >= 96_044 && text.trim().length <= 20

        private val client: OkHttpClient by lazy {
            SarvamClient.sharedHttpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }
    }
}
