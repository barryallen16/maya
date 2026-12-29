package app.maya.platform.sarvam

import app.maya.contracts.CancelToken
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

class JdkHttpTransport(private val pollMs: Long = CANCEL_POLL_MS) : HttpTransport {
    override fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        cancel: CancelToken,
    ): HttpReply {
        if (cancel.isCancelled) return HttpReply(0, "", cancelled = true)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            for ((k, v) in headers) setRequestProperty(k, v)
        }
        val outcome = AtomicReference<HttpReply?>(null)
        val failure = AtomicReference<Throwable?>(null)
        val worker = Thread {
            try {
                outcome.set(exchange(conn, body, cancel))
            } catch (e: Throwable) {
                failure.set(e)
            } finally {
                conn.disconnect()
            }
        }
        worker.isDaemon = true
        worker.start()
        try {
            while (worker.isAlive) {
                worker.join(pollMs)
                if (cancel.isCancelled) {
                    conn.disconnect()
                    worker.join(pollMs)
                    return HttpReply(0, "", cancelled = true)
                }
            }
        } catch (e: InterruptedException) {
            conn.disconnect()
            Thread.currentThread().interrupt()
            return HttpReply(0, "", cancelled = true)
        }
        failure.get()?.let { throw it }
        return outcome.get() ?: HttpReply(0, "", cancelled = true)
    }

    private fun exchange(conn: HttpURLConnection, body: String, cancel: CancelToken): HttpReply {
        try {
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readBytes().toString(StandardCharsets.UTF_8) }.orEmpty()
            if (cancel.isCancelled) return HttpReply(status, text, cancelled = true)
            return HttpReply(
                status = status,
                body = text,
                retryAfterMs = parseRetryAfterMs(conn.getHeaderField("Retry-After")),
                contentType = conn.contentType,
            )
        } catch (e: SocketTimeoutException) {
            return HttpReply(0, "", timedOut = true)
        } catch (e: IOException) {
            if (cancel.isCancelled) return HttpReply(0, "", cancelled = true)
            throw HttpTransportException(e)
        }
    }

    private companion object {
        const val CANCEL_POLL_MS = 20L
    }
}

fun parseRetryAfterMs(raw: String?): Long? {
    val text = raw?.trim() ?: return null
    if (text.isEmpty()) return null
    val unitMs = if (text.endsWith("ms", ignoreCase = true)) 1L else 1000L
    val digits = if (unitMs == 1L) text.dropLast(2) else text
    val value = digits.toLongOrNull() ?: return null
    return if (value < 0) null else value * unitMs
}
