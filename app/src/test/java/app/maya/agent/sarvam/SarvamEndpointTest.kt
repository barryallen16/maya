package app.maya.agent.sarvam

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class SarvamEndpointTest {
    @After
    fun backToPublicApi() {
        SarvamEndpoint.configure(null)
    }

    private fun capturing(seen: AtomicReference<Request?>): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            seen.set(chain.request())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"translated_text":"hello"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    @Test
    fun defaultsToThePublicApi() {
        assertEquals("https://api.sarvam.ai", SarvamEndpoint.baseUrl)
        assertEquals(SarvamEndpoint.DEFAULT_BASE_URL, SarvamClient.DEFAULT_BASE_URL)
        assertFalse(SarvamEndpoint.isMock)
        assertEquals("wss://api.sarvam.ai/speech-to-text-realtime/ws", SarvamEndpoint.realtimeSttUrl())
        assertEquals("saved-key", SarvamEndpoint.keyFor("saved-key"))
    }

    @Test
    fun mockOriginRoutesRestAndSocketAndHidesTheKey() {
        assertEquals("http://10.0.2.2:8787", SarvamEndpoint.configure("http://10.0.2.2:8787/"))
        assertTrue(SarvamEndpoint.isMock)
        assertEquals("ws://10.0.2.2:8787/speech-to-text-realtime/ws", SarvamEndpoint.realtimeSttUrl())
        assertEquals("wss://10.0.2.2:8443/speech-to-text-realtime/ws", SarvamEndpoint.realtimeSttUrl("https://10.0.2.2:8443"))
        assertEquals(SarvamEndpoint.MOCK_KEY, SarvamEndpoint.keyFor("saved-key"))
    }

    @Test
    fun acceptsOnlyTheEmulatorAliasOfTheHostLoopback() {
        val rejected = listOf(
            "", "   ", "10.0.2.2:8787", "ftp://10.0.2.2:8787", "http://example.com", "https://api.sarvam.ai.example.com",
            "http://10.0.2.22:8787", "http://127.0.0.1:8787", "http://10.0.2.2:8787/v2", "http://user@10.0.2.2:8787",
            "http://10.0.2.2:8787?x=1", "http://10.0.2.2.example.com",
        )
        for (raw in rejected) {
            assertEquals(raw, SarvamEndpoint.DEFAULT_BASE_URL, SarvamEndpoint.configure(raw))
            assertFalse(raw, SarvamEndpoint.isMock)
        }
    }

    @Test
    fun outsideDebugBuildsNothingCanBeOverridden() {
        assertEquals(SarvamEndpoint.DEFAULT_BASE_URL, SarvamEndpoint.configure("http://10.0.2.2:8787", allowed = false))
        assertFalse(SarvamEndpoint.isMock)
        assertEquals("saved-key", SarvamEndpoint.keyFor("saved-key"))
    }

    @Test
    fun clientsCreatedAfterConfigureTalkToTheMockWithThePlaceholderKey() {
        SarvamEndpoint.configure("http://10.0.2.2:8787")
        val seen = AtomicReference<Request?>(null)
        SarvamClient(apiKey = SarvamEndpoint.keyFor("saved-key"), http = capturing(seen)).translate("vanakkam")
        assertEquals("http://10.0.2.2:8787/translate", seen.get()!!.url.toString())
        assertEquals(SarvamEndpoint.MOCK_KEY, seen.get()!!.header("api-subscription-key"))
    }

    @Test
    fun jsonModeRetryStaysOnTheMockWithThePlaceholderKey() {
        // The planner's JSON-mode call retries without response_format on HTTP 400; a retry that
        // escaped to the public API would spend real credits and send the saved key from a test run.
        SarvamEndpoint.configure("http://10.0.2.2:8787")
        val seen = mutableListOf<Request>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                seen.add(chain.request())
                val first = seen.size == 1
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (first) 400 else 200)
                    .message(if (first) "Bad Request" else "OK")
                    .body(
                        (if (first) """{"error":"unsupported response_format"}""" else """{"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}""")
                            .toResponseBody("application/json".toMediaType()),
                    )
                    .build()
            }
            .build()
        SarvamClient(apiKey = SarvamEndpoint.keyFor("saved-key"), http = http).chat("sys", "usr", jsonMode = true)
        assertEquals(2, seen.size)
        for (request in seen) {
            assertEquals("http://10.0.2.2:8787/v2/chat/completions", request.url.toString())
            assertEquals(SarvamEndpoint.MOCK_KEY, request.header("api-subscription-key"))
        }
    }

    @Test
    fun clearingTheOverrideRestoresThePublicApiForNewClients() {
        SarvamEndpoint.configure("http://10.0.2.2:8787")
        SarvamEndpoint.configure(null)
        val seen = AtomicReference<Request?>(null)
        SarvamClient(apiKey = SarvamEndpoint.keyFor("saved-key"), http = capturing(seen)).translate("vanakkam")
        assertEquals("https://api.sarvam.ai/translate", seen.get()!!.url.toString())
        assertEquals("saved-key", seen.get()!!.header("api-subscription-key"))
    }
}
