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
import org.junit.Assert.fail
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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

    @Test
    fun rejectsTruncatedChatReply() {
        val body = """{"choices":[{"finish_reason":"length","message":{"content":"type 1 hello"}}]}"""
        val http = OkHttpClient.Builder()
            .addInterceptor { chain -> ok(chain.request(), body) }
            .build()
        val client = SarvamClient(apiKey = "test", http = http)
        try {
            client.chat("sys", "usr", maxTokens = 64)
            fail("expected SarvamException for truncated reply")
        } catch (e: SarvamException) {
            assertEquals(502, e.statusCode)
        }
    }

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

    @Test
    fun throwsAfterThreeSocketTimeouts() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, _ -> throw SocketTimeoutException("timeout") }
        val client = SarvamClient(apiKey = "test", http = http)
        assertThrows(SocketTimeoutException::class.java) { client.translate("hi") }
        assertEquals(3, attempts.get())
    }

    @Test
    fun unknownHostFailsFastWithoutRetry() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, _ -> throw UnknownHostException("api.sarvam.ai") }
        val client = SarvamClient(apiKey = "test", http = http)
        assertThrows(UnknownHostException::class.java) { client.translate("hi") }
        assertEquals(1, attempts.get())
    }

    @Test
    fun cancelledAfterFirstIoFailureThrows499WithoutRetry() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { _, _ -> throw SocketTimeoutException("timeout") }
        val client = SarvamClient(apiKey = "test", http = http, isCancelled = { attempts.get() > 0 })
        val e = assertThrows(SarvamException::class.java) { client.translate("hi") }
        assertEquals(499, e.statusCode)
        assertEquals(1, attempts.get())
    }

    @Test
    fun sharesMaxAttemptsAcrossIoAndHttpFailuresAndDoesNotRetry401() {
        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, attempt ->
            when (attempt) {
                1 -> throw SocketTimeoutException("timeout")
                2 -> errorResponse(chain.request(), 500, "Internal Server Error")
                else -> ok(chain.request())
            }
        }
        assertEquals("hello", SarvamClient(apiKey = "test", http = http).translate("hi"))
        assertEquals(3, attempts.get())

        val authAttempts = AtomicInteger(0)
        val authHttp = stubHttp(authAttempts) { chain, _ -> errorResponse(chain.request(), 401, "Unauthorized") }
        val e = assertThrows(SarvamException::class.java) { SarvamClient(apiKey = "test", http = authHttp).translate("hi") }
        assertEquals(401, e.statusCode)
        assertEquals(1, authAttempts.get())
    }

    @Test
    fun defaultClientsShareOneOkHttpClientAndKeepInjected() {
        val first = SarvamClient(apiKey = "test")
        val second = SarvamClient(apiKey = "test")
        assertSame(first.http, second.http)

        val injected = OkHttpClient.Builder().build()
        assertSame(injected, SarvamClient(apiKey = "test", http = injected).http)
    }

    @Test
    fun prewarmSendsOneKeylessGetAndThrottlesRepeats() {
        val seen = AtomicReference<Request?>(null)
        val latch = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                seen.set(chain.request())
                latch.countDown()
                ok(chain.request(), "{}")
            }
            .build()
        val now = 4_000_000_000_000L
        assertEquals(true, SarvamClient.prewarm(http = http, nowMs = now))
        assertEquals(true, latch.await(5, TimeUnit.SECONDS))
        val request = seen.get()!!
        assertEquals("GET", request.method)
        assertEquals("/v2/models", request.url.encodedPath)
        assertEquals(null, request.header("api-subscription-key"))
        assertEquals(false, SarvamClient.prewarm(http = http, nowMs = now + 1_000L))
        assertEquals(false, SarvamClient.shouldPrewarm(lastPrewarmMs = now, nowMs = now + 19_999L))
        assertEquals(true, SarvamClient.shouldPrewarm(lastPrewarmMs = now, nowMs = now + 20_000L))
    }

    @Test
    fun jsonModeFallsBackOn400AndRespectsPrewarmCooldown() {
        val attempts = AtomicInteger(0)
        val sawResponseFormat = mutableListOf<Boolean>()
        val http = stubHttp(attempts) { chain, attempt ->
            val buf = okio.Buffer()
            chain.request().body?.writeTo(buf)
            sawResponseFormat.add(buf.readUtf8().contains("response_format"))
            if (attempt == 1) {
                errorResponse(chain.request(), 400, "unsupported response_format")
            } else {
                ok(chain.request(), """{"choices":[{"finish_reason":"stop","message":{"content":"{\"type\":\"reply\",\"spoken\":\"ok\"}"}}]}""")
            }
        }
        val client = SarvamClient(apiKey = "test", http = http)
        val out = client.chat("sys", "usr", jsonMode = true)
        assertEquals("""{"type":"reply","spoken":"ok"}""", out)
        assertEquals(listOf(true, false), sawResponseFormat)

        assertEquals(false, SarvamClient.shouldPrewarm(10_000L, 25_000L))
        assertEquals(true, SarvamClient.shouldPrewarm(10_000L, 30_000L))
    }

    // HTTP 429 is retried (no Retry-After header, so the 400 ms back-off) and the second attempt's body is returned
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

    // A lone HTTP 5xx on the first attempt is retried (the merged test only covers 500 after an IO failure)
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

    // Two transient IO failures still leave the third and last attempt free to succeed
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

    // SarvamClient.cancel() during a call (the path MayaService uses to stop speech and planner calls)
    // turns the IO failure into SarvamException(499) via call.isCanceled() and does not retry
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

    // UnknownHostException on a retry (after one transient timeout) still fails fast, with no third attempt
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
}
