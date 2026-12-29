package app.maya.platform.sarvam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetryAfterParserTest {

    @Test fun parsesSeconds() {
        assertEquals(3_000L, parseRetryAfterMs("3"))
    }

    @Test fun parsesMilliseconds() {
        assertEquals(750L, parseRetryAfterMs("750ms"))
    }

    @Test fun parsesOutsideWhitespace() {
        assertEquals(2_000L, parseRetryAfterMs("  2  "))
    }

    @Test fun rejectsAbsentEmptyNegativeAndMalformed() {
        assertNull(parseRetryAfterMs(null))
        assertNull(parseRetryAfterMs(""))
        assertNull(parseRetryAfterMs("  "))
        assertNull(parseRetryAfterMs("-1"))
        assertNull(parseRetryAfterMs("soon"))
        assertNull(parseRetryAfterMs("ms"))
    }

    @Test fun usesJdkTransportToParseHeader() {
        val seen = mutableListOf<Long?>()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            ex.responseHeaders.add("Retry-After", "4")
            val bytes = "{}".toByteArray()
            ex.sendResponseHeaders(429, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val transport = JdkHttpTransport()
            val reply = transport.post(
                "http://127.0.0.1:${server.address.port}/",
                mapOf("Content-Type" to "application/json"),
                "{}",
                2_000,
                2_000,
                object : app.maya.contracts.CancelToken {
                    override val isCancelled: Boolean = false
                    override fun throwIfCancelled() = Unit
                },
            )
            seen += reply.retryAfterMs
            assertEquals(429, reply.status)
            assertEquals(4_000L, seen.single())
        } finally {
            server.stop(0)
        }
    }
}
