package app.maya.agent.sarvam

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class SarvamClientTest {
    @Test
    fun rejectsTruncatedChatReply() {
        val body = """{"choices":[{"finish_reason":"length","message":{"content":"type 1 hello"}}]}"""
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val client = SarvamClient(apiKey = "test", http = http)
        try {
            client.chat("sys", "usr", maxTokens = 64)
            fail("expected SarvamException for truncated reply")
        } catch (e: SarvamException) {
            assertEquals(502, e.statusCode)
        }
    }
}
