package app.maya.platform.sarvam

import app.maya.contracts.CancelToken

data class HttpReply(
    val status: Int,
    val body: String,
    val retryAfterMs: Long? = null,
    val contentType: String? = null,
    val cancelled: Boolean = false,
    val timedOut: Boolean = false,
)

fun interface HttpTransport {
    fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        cancel: CancelToken,
    ): HttpReply
}

class HttpTransportException(cause: Throwable? = null) : java.io.IOException(cause)
