package app.maya.agent.sarvam

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

class SarvamClientTest {
    private val jsonMedia = "application/json".toMediaType()

    private fun ok(request: Request, body: String = """{"translated_text":"hello"}"""): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody(jsonMedia))
            .build()
    }

    private fun errorResponse(request: Request, code: Int, message: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(message)
            .body("""{"error":"$message"}""".toResponseBody(jsonMedia))
            .build()
    }

    private fun stubHttp(attempts: AtomicInteger, block: (chain: Interceptor.Chain, attempt: Int) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain -> block(chain, attempts.incrementAndGet()) }
            .build()
    }

    // B8-T1
    @Test
    fun retriesSocketTimeoutThenSucceeds() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, attempt ->
            if (attempt == 1) throw SocketTimeoutException("timeout")
            ok(chain.request())
        }
        val client = SarvamClient(apiKey = "test", http = http)

        assertEquals("hello", client.translate("hi"))
        assertEquals(2, attempts.get())
    }

    // B8-T2
    @Test
    fun throwsAfterThreeSocketTimeouts() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, _ -> throw SocketTimeoutException("timeout") }
        val client = SarvamClient(apiKey = "test", http = http)

        assertThrows(SocketTimeoutException::class.java) { client.translate("hi") }
        assertEquals(3, attempts.get())
    }

    // B8-T3
    @Test
    fun unknownHostFailsFastWithoutRetry() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, _ -> throw UnknownHostException("api.sarvam.ai") }
        val client = SarvamClient(apiKey = "test", http = http)

        assertThrows(UnknownHostException::class.java) { client.translate("hi") }
        assertEquals(1, attempts.get())
    }

    // B8-T4
    @Test
    fun cancelledAfterFirstIoFailureThrows499WithoutRetry() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, _ -> throw SocketTimeoutException("timeout") }
        val client = SarvamClient(
            apiKey = "test",
            http = http,
            isCancelled = { attempts.get() > 0 },
        )

        val e = assertThrows(SarvamException::class.java) { client.translate("hi") }
        assertEquals(499, e.statusCode)
        assertEquals(1, attempts.get())
    }

    // B8-T5
    @Test
    fun retries429ThenSucceeds() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, attempt ->
            if (attempt == 1) errorResponse(chain.request(), 429, "Too Many Requests") else ok(chain.request())
        }
        val client = SarvamClient(apiKey = "test", http = http)

        assertEquals("hello", client.translate("hi"))
        assertEquals(2, attempts.get())
    }

    // B8-X1 — existing 5xx retry unchanged
    @Test
    fun retries500ThenSucceeds() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, attempt ->
            if (attempt == 1) errorResponse(chain.request(), 500, "Internal Server Error") else ok(chain.request())
        }
        val client = SarvamClient(apiKey = "test", http = http)

        assertEquals("hello", client.translate("hi"))
        assertEquals(2, attempts.get())
    }

    // B8-X2 — IO and HTTP retries share MAX_ATTEMPTS
    @Test
    fun sharesMaxAttemptsAcrossIoAndHttpFailures() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, attempt ->
            when (attempt) {
                1 -> throw SocketTimeoutException("timeout")
                2 -> errorResponse(chain.request(), 500, "Internal Server Error")
                else -> ok(chain.request())
            }
        }
        val client = SarvamClient(apiKey = "test", http = http)

        assertEquals("hello", client.translate("hi"))
        assertEquals(3, attempts.get())
    }

    // B8-X3 — third attempt is still allowed to succeed
    @Test
    fun succeedsOnThirdAttemptAfterTwoIoFailures() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, attempt ->
            if (attempt < 3) throw SocketTimeoutException("timeout")
            ok(chain.request())
        }
        val client = SarvamClient(apiKey = "test", http = http)

        assertEquals("hello", client.translate("hi"))
        assertEquals(3, attempts.get())
    }

    // B8-X4 — non-retryable HTTP status fails on first attempt
    @Test
    fun unauthorizedIsNotRetried() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, _ -> errorResponse(chain.request(), 401, "Unauthorized") }
        val client = SarvamClient(apiKey = "test", http = http)

        val e = assertThrows(SarvamException::class.java) { client.translate("hi") }
        assertEquals(401, e.statusCode)
        assertEquals(1, attempts.get())
    }

    // B8-X5 — call cancellation via SarvamClient.cancel() surfaces 499 and does not retry
    @Test
    fun cancelledCallThrows499WithoutRetry() {
        val attempts = AtomicInteger(0)
        var client: SarvamClient? = null
        val http = stubHttp(attempts) { _, _ ->
            client?.cancel()
            throw SocketTimeoutException("timeout")
        }
        val c = SarvamClient(apiKey = "test", http = http)
        client = c

        val e = assertThrows(SarvamException::class.java) { c.translate("hi") }
        assertEquals(499, e.statusCode)
        assertEquals(1, attempts.get())
    }

    // B8-X6 — UnknownHostException after a transient failure still surfaces without a third attempt
    @Test
    fun unknownHostAfterTransientFailureFailsFast() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, attempt ->
            if (attempt == 1) throw SocketTimeoutException("timeout")
            throw UnknownHostException("api.sarvam.ai")
        }
        val client = SarvamClient(apiKey = "test", http = http)

        assertThrows(UnknownHostException::class.java) { client.translate("hi") }
        assertEquals(2, attempts.get())
    }

    // D1-T1 — default http is one lazily-created client shared by all instances
    @Test
    fun defaultClientsShareOneOkHttpClient() {
        val first = SarvamClient(apiKey = "test")
        val second = SarvamClient(apiKey = "test")

        assertSame(first.http, second.http)
    }

    // D1-X1 — an injected client is kept instead of the shared default
    @Test
    fun injectedClientIsPreserved() {
        val injected = OkHttpClient.Builder().build()
        val client = SarvamClient(apiKey = "test", http = injected)

        assertSame(injected, client.http)
    }
}
