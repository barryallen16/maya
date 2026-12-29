package app.maya.agent.sarvam

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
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

    @Test
    fun supportsAllTwelveCloneLanguagesAndRejectsUnsupported() {
        val supported = listOf(
            "as-IN", "bn-IN", "en-IN", "gu-IN", "hi-IN", "kn-IN",
            "ml-IN", "mr-IN", "od-IN", "pa-IN", "ta-IN", "te-IN",
        )
        for (lang in supported) {
            assertTrue(lang, SarvamClient.isCloneLanguageSupported(lang))
            assertEquals(lang, SarvamClient.normalizeCloneLanguage(lang.lowercase().replace('-', '_')))
        }
        assertEquals("od-IN", SarvamClient.normalizeCloneLanguage("or-IN"))
        assertFalse(SarvamClient.isCloneLanguageSupported("ur-IN"))
        assertFalse(SarvamClient.isCloneLanguageSupported("fr-FR"))
        assertFalse(SarvamClient.isCloneLanguageSupported(""))
        assertFalse(SarvamClient.isCloneLanguageSupported(null))

        val attempts = AtomicInteger(0)
        val http = stubHttp(attempts) { chain, _ -> ok(chain.request()) }
        val client = SarvamClient(apiKey = "test", http = http)
        val err = assertThrows(SarvamException::class.java) {
            client.synthesizeClone("hello", languageCode = "ur-IN", voiceId = "svc-test-voice")
        }
        assertEquals(400, err.statusCode)
        assertEquals(0, attempts.get())
    }

    @Test
    fun chunksLongCloneTextOnSentenceAndWhitespaceBoundaries() {
        val s1 = "A".repeat(600) + "."
        val s2 = "B".repeat(600) + "."
        val chunks = SarvamClient.chunkTextForClone("$s1 $s2")
        assertEquals(2, chunks.size)
        assertEquals(s1, chunks[0])
        assertEquals(s2, chunks[1])
        assertTrue(chunks.all { it.length <= SarvamClient.CLONE_MAX_CHARS })

        val noPunct = List(250) { "word" }.joinToString(" ")
        val spaceChunks = SarvamClient.chunkTextForClone(noPunct)
        assertTrue(spaceChunks.size >= 2)
        assertTrue(spaceChunks.all { it.length <= SarvamClient.CLONE_MAX_CHARS })
        assertEquals(noPunct, spaceChunks.joinToString(" "))

        val unbroken = "x".repeat(2_050)
        val hardChunks = SarvamClient.chunkTextForClone(unbroken)
        assertEquals(listOf(1000, 1000, 50), hardChunks.map { it.length })
    }

    @Test
    fun synthesizeCloneChunksLongTextAndJoinsWavPcm() {
        val pcm1 = ByteArray(4) { (it + 1).toByte() }
        val pcm2 = ByteArray(4) { (it + 5).toByte() }
        val wav1 = app.maya.agent.voice.AudioIO.wrapWav(pcm1, 22_050, 1, 16)
        val wav2 = app.maya.agent.voice.AudioIO.wrapWav(pcm2, 22_050, 1, 16)
        val attempts = AtomicInteger(0)
        val bodies = mutableListOf<String>()
        val http = stubHttp(attempts) { chain, attempt ->
            val buf = okio.Buffer()
            chain.request().body?.writeTo(buf)
            bodies.add(buf.readUtf8())
            val wav = if (attempt == 1) wav1 else wav2
            val encoded = Base64.getEncoder().encodeToString(wav)
            ok(chain.request(), """{"audio_b64":"$encoded"}""")
        }
        val client = SarvamClient(apiKey = "test", http = http)
        val longText = "${"a".repeat(700)}. ${"b".repeat(700)}."
        val merged = client.synthesizeClone(longText, languageCode = "ta-IN", voiceId = "svc-test-voice")
        assertEquals(2, attempts.get())
        assertTrue(bodies.all { !it.contains("name=\"pace\"") })
        val assembler = app.maya.agent.voice.PcmStreamAssembler()
        assertArrayEquals(pcm1 + pcm2, assembler.accept(merged))
        assertEquals(22_050, assembler.sampleRate)
    }

    @Test
    fun validateVoiceIdMapsResponsesWithoutLeakingVoiceId() {
        val okHttp = stubHttp(AtomicInteger(0)) { chain, _ ->
            ok(chain.request(), """{"audio_b64":"AQID"}""")
        }
        assertEquals(VoiceValidationResult.OK, SarvamClient("k", http = okHttp).validateVoiceId("svc-test-123"))

        val badVoiceHttp = stubHttp(AtomicInteger(0)) { chain, _ ->
            errorResponse(chain.request(), 400, "Voice not accessible for this subscription")
        }
        assertEquals(VoiceValidationResult.INACCESSIBLE, SarvamClient("k", http = badVoiceHttp).validateVoiceId("svc-test-123"))

        val badKeyHttp = stubHttp(AtomicInteger(0)) { chain, _ ->
            errorResponse(chain.request(), 401, "Unauthorized")
        }
        assertEquals(VoiceValidationResult.UNAUTHORIZED, SarvamClient("k", http = badKeyHttp).validateVoiceId("svc-test-123"))

        val offlineHttp = stubHttp(AtomicInteger(0)) { _, _ -> throw UnknownHostException("api.sarvam.ai") }
        assertEquals(VoiceValidationResult.NETWORK_ERROR, SarvamClient("k", http = offlineHttp).validateVoiceId("svc-test-123"))

        assertEquals(VoiceValidationResult.INVALID_FORMAT, SarvamClient("k", http = okHttp).validateVoiceId("   "))
    }
}
