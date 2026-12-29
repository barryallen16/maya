package app.maya.platform.sarvam

import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.LlmErrorKind
import app.maya.contracts.LlmPurpose
import app.maya.contracts.LlmRequest
import app.maya.contracts.LlmResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.VisionRequest
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SarvamLlmClientTest {

    private class Recorder(
        val status: Int,
        val body: String,
        val retryAfterSeconds: Int = -1,
        val statuses: List<Int> = emptyList(),
        val bodies: List<String> = emptyList(),
    ) {
        val requests = mutableListOf<String>()
        val authHeaders = mutableListOf<String?>()
        private val lock = Any()
        private var served = 0

        fun handle(exchange: HttpExchange) {
            val body = exchange.requestBody.use { it.readBytes().toString(StandardCharsets.UTF_8) }
            authHeaders += exchange.requestHeaders.getFirst("Authorization")
            val index = synchronized(lock) { requests += body; served++ }
            val currentStatus = statuses.getOrElse(index) { status }
            val currentBody = bodies.getOrElse(index) { this.body }
            if (retryAfterSeconds >= 0) {
                exchange.responseHeaders.add("Retry-After", retryAfterSeconds.toString())
            }
            val bytes = currentBody.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(currentStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    private fun <T> withServer(recorder: Recorder, block: (String) -> T): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext(SarvamLlmClient.CHAT_PATH) { recorder.handle(it) }
        server.start()
        try {
            return block("http://127.0.0.1:${server.address.port}")
        } finally {
            server.stop(0)
        }
    }

    private class FlagCancel : CancelToken {
        @Volatile var cancelled: Boolean = false
        override val isCancelled: Boolean get() = cancelled
        override fun throwIfCancelled() { if (isCancelled) throw Cancelled() }
    }

    private fun ctx(cancelled: Boolean = false): TurnCtx = ctxFor(object : CancelToken {
        override val isCancelled: Boolean = cancelled
        override fun throwIfCancelled() { if (isCancelled) throw Cancelled() }
    })

    private fun ctxFor(cancel: CancelToken): TurnCtx = TurnCtx(
        turnId = TurnId(1L),
        epoch = 0L,
        cancel = cancel,
        clock = object : Clock {
            override fun nowMs(): Long = 0L
            override fun elapsedMs(): Long = 0L
        },
    )

    private class Cancelled : RuntimeException("cancelled")

    private val schema = """{"name":"label_command","strict":true,"schema":{"type":"object","properties":{"intents":{"type":"array"}}}}"""

    private fun request() = LlmRequest(
        stablePrefix = "SYSTEM_RULES",
        turnPart = "USER_UTTERANCE",
        schemaJson = schema,
        maxTokens = 350,
        purpose = LlmPurpose.LABEL,
    )

    private fun config(baseUrl: String, key: String? = "test-key", sleep: (Long) -> Unit = {}) =
        SarvamConfig(baseUrl = baseUrl, apiKey = { key })

    private fun client(baseUrl: String, key: String? = "test-key", sleep: (Long) -> Unit = {}) =
        SarvamLlmClient(config(baseUrl, key, sleep), JdkHttpTransport(), sleep)

    private fun blockingClient(baseUrl: String, key: String? = "test-key") =
        SarvamLlmClient(config(baseUrl, key), JdkHttpTransport())

    private val okEnvelope =
        """{"choices":[{"message":{"role":"assistant","content":"{\"intents\":[]}"}}]}"""

    @Test fun okReturnsAssistantContentFromEnvelope() {
        val rec = Recorder(200, okEnvelope)
        withServer(rec) { base ->
            val result = client(base).chatJson(request(), ctx())
            assertTrue(result is LlmResult.Ok)
            val ok = result as LlmResult.Ok
            assertEquals("""{"intents":[]}""", ok.json)
            assertTrue(ok.latencyMs >= 0)
            assertEquals(1, rec.requests.size)
        }
    }

    @Test fun okAcceptsPlainContentField() {
        val rec = Recorder(200, """{"content":"{\"answerOnly\":true}"}""")
        withServer(rec) { base ->
            val ok = client(base).chatJson(request(), ctx()) as LlmResult.Ok
            assertEquals("""{"answerOnly":true}""", ok.json)
        }
    }

    @Test fun requestBodyCarriesModelTemperatureMaxTokensSchemaAndMessages() {
        val rec = Recorder(200, okEnvelope)
        withServer(rec) { base ->
            client(base).chatJson(request(), ctx())
            val sent = rec.requests.single()
            assertTrue(sent.contains("\"model\":\"sarvam-105b-conversations\""))
            assertTrue(sent.contains("\"temperature\":0"))
            assertTrue(sent.contains("\"max_tokens\":350"))
            assertTrue(sent.contains("\"reasoning_effort\":\"none\""))
            assertTrue(sent.contains("\"type\":\"json_schema\""))
            assertTrue(sent.contains("\"SYSTEM_RULES\""))
            assertTrue(sent.contains("\"USER_UTTERANCE\""))
            assertTrue(sent.contains("\"name\":\"label_command\""))
        }
    }

    @Test fun authorizationCarriesKeyAndKeyNeverAppearsInResult() {
        val rec = Recorder(200, okEnvelope)
        withServer(rec) { base ->
            val result = client(base, "secret-key-value").chatJson(request(), ctx())
            assertEquals("Bearer secret-key-value", rec.authHeaders.single())
            assertFalse(result.toString().contains("secret-key-value"))
        }
    }

    @Test fun noAuthorizationHeaderWhenKeyAbsent() {
        val rec = Recorder(200, okEnvelope)
        withServer(rec) { base ->
            client(base, null).chatJson(request(), ctx())
            assertEquals(null, rec.authHeaders.single())
        }
    }

    @Test fun rateLimitThenOkRetriesOnce() {
        val rec = Recorder(429, """{"error":"rate"}""", statuses = listOf(429, 200), bodies = listOf("""{"error":"rate"}""", okEnvelope))
        withServer(rec) { base ->
            val waits = mutableListOf<Long>()
            val result = SarvamLlmClient(config(base), JdkHttpTransport(), { waits += it }).chatJson(request(), ctx())
            assertTrue(result is LlmResult.Ok)
            assertEquals(2, rec.requests.size)
            assertTrue(waits.isNotEmpty())
            assertTrue(waits.sum() > 0)
        }
    }

    @Test fun rateLimitAlwaysFailsAfterMaxRetries() {
        val rec = Recorder(429, """{"error":"rate"}""")
        withServer(rec) { base ->
            val waits = mutableListOf<Long>()
            val result = SarvamLlmClient(config(base), JdkHttpTransport(), { waits += it }).chatJson(request(), ctx())
            assertEquals(LlmResult.Err(LlmErrorKind.RATE_LIMIT), result)
            assertEquals(3, rec.requests.size)
            assertEquals(600L, waits.sum())
        }
    }

    @Test fun retryAfterHeaderOn429IsHonoured() {
        val rec = Recorder(429, """{"error":"rate"}""", retryAfterSeconds = 2, statuses = listOf(429, 200), bodies = listOf("""{"error":"rate"}""", okEnvelope))
        withServer(rec) { base ->
            val waits = mutableListOf<Long>()
            val result = SarvamLlmClient(config(base), JdkHttpTransport(), { waits += it }).chatJson(request(), ctx())
            assertTrue(result is LlmResult.Ok)
            assertEquals(2000L, waits.sum())
            assertEquals(2, rec.requests.size)
        }
    }

    @Test fun serverErrorMapsToServer() {
        val rec = Recorder(500, """{"error":"boom"}""")
        withServer(rec) { base ->
            assertEquals(LlmResult.Err(LlmErrorKind.SERVER), client(base).chatJson(request(), ctx()))
        }
    }

    @Test fun malformedOkBodyMapsToBadJson() {
        val rec = Recorder(200, "not json at all")
        withServer(rec) { base ->
            assertEquals(LlmResult.Err(LlmErrorKind.BAD_JSON), client(base).chatJson(request(), ctx()))
        }
    }

    @Test fun cancelledTokenReturnsCancelledWithoutCallingServer() {
        val rec = Recorder(200, okEnvelope)
        withServer(rec) { base ->
            val result = client(base).chatJson(request(), ctx(cancelled = true))
            assertEquals(LlmResult.Err(LlmErrorKind.CANCELLED), result)
            assertEquals(0, rec.requests.size)
        }
    }

    @Test fun transportFailureMapsToNetwork() {
        val client = SarvamLlmClient(
            SarvamConfig("http://127.0.0.1:1", { "k" }),
            HttpTransport { _, _, _, _, _, _ -> throw HttpTransportException() },
        )
        assertEquals(LlmResult.Err(LlmErrorKind.NETWORK), client.chatJson(request(), ctx()))
    }

    @Test fun transportCancellationMapsToCancelledNotNetwork() {
        val client = SarvamLlmClient(
            SarvamConfig("http://127.0.0.1:1", { "k" }),
            HttpTransport { _, _, _, _, _, _ -> throw java.util.concurrent.CancellationException("cancelled") },
        )
        assertEquals(LlmResult.Err(LlmErrorKind.CANCELLED), client.chatJson(request(), ctx()))
    }

    @Test fun invalidSchemaJsonMapsToBadJsonWithoutCallingTransport() {
        var called = false
        val client = SarvamLlmClient(
            SarvamConfig("http://127.0.0.1:1", { "k" }),
            HttpTransport { _, _, _, _, _, _ -> called = true; HttpReply(200, okEnvelope) },
        )
        val bad = request().copy(schemaJson = "{not json")
        assertEquals(LlmResult.Err(LlmErrorKind.BAD_JSON), client.chatJson(bad, ctx()))
        assertFalse(called)
    }

    @Test fun cancelledWhileWaitingInBackoffReturnsCancelledQuickly() {
        val rec = Recorder(429, """{"error":"rate"}""", retryAfterSeconds = 30)
        val token = FlagCancel()
        withServer(rec) { base ->
            val started = System.nanoTime()
            var result: LlmResult? = null
            val caller = Thread { result = blockingClient(base).chatJson(request(), ctxFor(token)) }
            caller.start()
            Thread.sleep(150)
            token.cancelled = true
            caller.join(5_000)
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertEquals(LlmResult.Err(LlmErrorKind.CANCELLED), result)
            assertTrue("cancel should break the backoff quickly, took ${elapsedMs}ms", elapsedMs < 1_500)
        }
    }
    @Test fun cancelledInFlightHttpRequestReturnsCancelledWellBeforeHandlerDelay() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext(SarvamLlmClient.CHAT_PATH) { exchange ->
            exchange.requestBody.use { it.readBytes() }
            Thread.sleep(2_000)
            val bytes = "{}".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        try {
            val token = FlagCancel()
            val base = "http://127.0.0.1:${server.address.port}"
            val transport = JdkHttpTransport()
            val started = System.nanoTime()
            var reply: HttpReply? = null
            val caller = Thread {
                reply = transport.post("$base${SarvamLlmClient.CHAT_PATH}", emptyMap(), "{}", 3_000, 12_000, token)
            }
            caller.start()
            Thread.sleep(150)
            token.cancelled = true
            caller.join(5_000)
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("reply should be cancelled: $reply", reply?.cancelled == true)
            assertTrue("in-flight cancel took ${elapsedMs}ms", elapsedMs < 1_000)
        } finally {
            server.stop(0)
        }
    }

    @Test fun timeoutReplyMapsToTimeout() {
        val client = SarvamLlmClient(
            SarvamConfig("http://127.0.0.1:1", { "k" }),
            HttpTransport { _, _, _, _, _, _ -> HttpReply(0, "", timedOut = true) },
        )
        assertEquals(LlmResult.Err(LlmErrorKind.TIMEOUT), client.chatJson(request(), ctx()))
    }

    @Test fun visionIsUnsupportedServerError() {
        val result = client("http://127.0.0.1:1").vision(
            VisionRequest("p", "t", ByteArray(0), "{}", 10),
            ctx(),
        )
        assertEquals(LlmResult.Err(LlmErrorKind.SERVER), result)
    }

    @Test fun configValidationRejectsBadValues() {
        assertThrows { SarvamConfig("", { "k" }) }
        assertThrows { SarvamConfig("http://x", { "k" }, connectTimeoutMs = 0) }
        assertThrows { SarvamConfig("http://x", { "k" }, readTimeoutMs = 0) }
    }

    private fun assertThrows(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("expected IllegalArgumentException", threw)
    }
}
