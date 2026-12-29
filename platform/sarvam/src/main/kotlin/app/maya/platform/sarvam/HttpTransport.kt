package app.maya.platform.sarvam

import app.maya.contracts.CancelToken

/** One HTTP reply as the transport sees it. Base design §6.2, §11.2 PS1. */
data class HttpReply(
    val status: Int,
    val body: String,
    val retryAfterMs: Long? = null,
    val contentType: String? = null,
    val cancelled: Boolean = false,
    val timedOut: Boolean = false,
)

/** The single seam a Sarvam call goes through; a fake replaces it in tests without any socket. */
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

/** Raised when a transport cannot reach the host at all; carries no detail so nothing leaks into logs. */
class HttpTransportException(cause: Throwable? = null) : java.io.IOException(cause)
