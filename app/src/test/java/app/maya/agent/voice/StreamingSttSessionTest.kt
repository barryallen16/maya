package app.maya.agent.voice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * One realtime session against a loopback WebSocket server that plays Sarvam's side of the
 * protocol, the way the debug Sarvam mock does: what reaches the server, and when awaitFinal returns.
 */
class StreamingSttSessionTest {
    /** A one-connection RFC 6455 server. Client frames are recorded; text replies come from [onText]. */
    private class FakeRealtimeServer(
        private val answerClose: Boolean = true,
        private val holdHandshake: CountDownLatch? = null,
        private val onText: (FakeRealtimeServer, String) -> Unit = { _, _ -> },
    ) : AutoCloseable {
        private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        private val out = AtomicReference<OutputStream?>()
        private var client: Socket? = null
        val port: Int get() = server.localPort
        val requestLine = AtomicReference<String?>()
        val headers = CopyOnWriteArrayList<String>()
        val audioFrames = CopyOnWriteArrayList<ByteArray>()
        val texts = CopyOnWriteArrayList<String>()
        val clientClosed = CountDownLatch(1)

        init {
            Thread({ serve() }, "fake-realtime").apply { isDaemon = true }.start()
        }

        val audio: ByteArray
            get() = ByteArrayOutputStream().apply { audioFrames.forEach { write(it) } }.toByteArray()

        fun audioBytes(): Int = audioFrames.sumOf { it.size }

        fun sendText(text: String) = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))

        fun sendClose() = sendFrame(0x8, byteArrayOf(0x03, 0xE8.toByte()))

        private fun sendFrame(opcode: Int, payload: ByteArray) {
            val o = out.get() ?: error("not connected")
            synchronized(o) {
                o.write(0x80 or opcode)
                when {
                    payload.size < 126 -> o.write(payload.size)
                    payload.size < 65_536 -> { o.write(126); o.write(payload.size shr 8); o.write(payload.size and 0xFF) }
                    else -> error("frame too large for this test server")
                }
                o.write(payload)
                o.flush()
            }
        }

        private fun serve() {
            runCatching {
                val socket = server.accept().also { client = it }
                val input = DataInputStream(socket.getInputStream())
                val lines = generateSequence { readLine(input) }.takeWhile { it.isNotEmpty() }.toList()
                requestLine.set(lines.first())
                headers.addAll(lines.drop(1))
                val key = lines.first { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }.substringAfter(':').trim()
                val accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
                )
                holdHandshake?.await(5, TimeUnit.SECONDS)
                val o = socket.getOutputStream()
                o.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
                o.flush()
                out.set(o)
                while (true) {
                    val b0 = input.readUnsignedByte()
                    val b1 = input.readUnsignedByte()
                    var len = (b1 and 0x7F).toLong()
                    if (len == 126L) len = input.readUnsignedShort().toLong()
                    if (len == 127L) len = input.readLong()
                    val mask = ByteArray(4).also { if (b1 and 0x80 != 0) input.readFully(it) }
                    val payload = ByteArray(len.toInt()).also { input.readFully(it) }
                    for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                    when (b0 and 0x0F) {
                        0x1 -> { val text = payload.toString(Charsets.UTF_8); texts.add(text); onText(this, text) }
                        0x2 -> audioFrames.add(payload)
                        0x8 -> {
                            clientClosed.countDown()
                            if (answerClose) { sendFrame(0x8, payload); socket.close() }
                        }
                    }
                }
            }
        }

        private fun readLine(input: DataInputStream): String {
            val line = StringBuilder()
            while (true) {
                val c = input.readUnsignedByte()
                if (c == '\n'.code) return line.toString().trimEnd('\r')
                line.append(c.toChar())
            }
        }

        override fun close() {
            runCatching { client?.close() }
            runCatching { server.close() }
        }
    }

    private val servers = mutableListOf<FakeRealtimeServer>()
    private val logs = CopyOnWriteArrayList<String>()

    private fun server(
        answerClose: Boolean = true,
        holdHandshake: CountDownLatch? = null,
        onText: (FakeRealtimeServer, String) -> Unit = { _, _ -> },
    ) = FakeRealtimeServer(answerClose, holdHandshake, onText).also { servers.add(it) }

    private fun sttFor(server: FakeRealtimeServer, keyterms: List<String> = emptyList()) =
        StreamingStt(apiKey = "test-key", keyterms = keyterms, onLog = { logs.add(it) }, baseUrl = "http://127.0.0.1:${server.port}")

    private fun waitFor(what: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < deadline)
            Thread.sleep(10)
        }
    }

    private fun timed(block: () -> StreamingStt.Result?): Pair<StreamingStt.Result?, Long> {
        val start = System.currentTimeMillis()
        val result = block()
        return result to System.currentTimeMillis() - start
    }

    @After
    fun closeServers() {
        servers.forEach { it.close() }
    }

    @Test
    fun opensTheMockSocketWithTheQueryAndKey() {
        val server = server()
        val stt = sttFor(server, keyterms = listOf("VJ Siddhu Vlogs"))
        stt.start()
        waitFor("handshake") { server.requestLine.get() != null }
        val line = server.requestLine.get()!!
        assertTrue(line, line.startsWith("GET /speech-to-text-realtime/ws?model=saaras:v4&"))
        assertTrue(line, line.contains("&keyterms=%5B%22VJ%20Siddhu%20Vlogs%22%5D "))
        assertTrue(server.headers.any { it.equals("API-SUBSCRIPTION-KEY: test-key", ignoreCase = true) })
        stt.close()
    }

    @Test
    fun audioQueuedBeforeTheSocketOpensArrivesFirstInOrderAndInSmallFrames() {
        val release = CountDownLatch(1)
        val server = server(holdHandshake = release)
        val stt = sttFor(server)
        stt.start()
        val first = ByteArray(4_096) { 1 }
        val second = ByteArray(1_000) { 2 }
        val third = ByteArray(7_000) { 3 }
        stt.sendAudio(first)
        stt.sendAudio(second)
        release.countDown()
        // Sent while the socket opens: it must neither overtake the queue nor stay queued.
        stt.sendAudio(third)
        waitFor("all audio") { server.audioBytes() == first.size + second.size + third.size }
        assertTrue((first + second + third).contentEquals(server.audio))
        assertTrue(server.audioFrames.map { it.size }.toString(), server.audioFrames.all { it.size <= 3_200 })
        stt.close()
    }

    @Test
    fun everyFinalSentenceIsJoinedAndTheLastOneIsForcedByEnd() {
        val server = server { s, text ->
            if (text.contains("\"end\"")) s.sendText("""{"event":"transcript.final","text":"naan late-aa varen","language":"ta-IN"}""")
        }
        val stt = sttFor(server)
        stt.start()
        waitFor("open") { logs.any { it.startsWith("open ") } }
        server.sendText("""{"event":"vad.speech_start"}""")
        server.sendText("""{"event":"transcript.final","text":"Jaya-kku message pannu","language":"ta-IN"}""")
        server.sendText("""{"event":"vad.speech_start"}""")
        waitFor("first final") { stt.currentText().isNotEmpty() }
        waitFor("second sentence open") { !stt.hasFinal() }

        val result = stt.awaitFinal(timeoutMs = 5_000L)

        assertEquals("Jaya-kku message pannu naan late-aa varen", result?.text)
        assertEquals("ta-IN", result?.language)
        assertTrue(server.texts.any { it.contains("\"end\"") })
        // Metadata only: the transcript never reaches the log.
        assertFalse(logs.toString(), logs.any { it.contains("Jaya") || it.contains("varen") })
    }

    @Test
    fun theEndOfTheSessionEndsTheWaitWithoutATranscript() {
        val server = server { s, text ->
            if (text.contains("\"end\"")) s.sendText("""{"event":"session.end","total_utterances":0}""")
        }
        val stt = sttFor(server)
        stt.start()
        waitFor("open") { logs.any { it.startsWith("open ") } }

        val (result, ms) = timed { stt.awaitFinal(timeoutMs = 5_000L) }

        assertNull(result)
        assertTrue("waited ${ms}ms", ms < 2_000L)
    }

    @Test
    fun closingFromAnotherThreadEndsTheWaitAtOnce() {
        // A server that never answers, as on a stalled mobile network.
        val server = server(answerClose = false)
        val stt = sttFor(server)
        stt.start()
        waitFor("open") { logs.any { it.startsWith("open ") } }
        Thread {
            Thread.sleep(200)
            stt.close()
        }.start()

        val (result, ms) = timed { stt.awaitFinal(timeoutMs = 5_000L) }

        assertNull(result)
        assertTrue("waited ${ms}ms", ms < 2_000L)
        assertTrue(server.clientClosed.await(2, TimeUnit.SECONDS))
        stt.sendAudio(ByteArray(320))
        assertEquals(0, server.audioBytes())
    }

    @Test
    fun aServerCloseEndsTheWait() {
        val server = server()
        val stt = sttFor(server)
        stt.start()
        waitFor("open") { logs.any { it.startsWith("open ") } }
        Thread {
            Thread.sleep(200)
            server.sendClose()
        }.start()

        val (result, ms) = timed { stt.awaitFinal(timeoutMs = 5_000L) }

        assertNull(result)
        assertTrue("waited ${ms}ms", ms < 2_000L)
    }

    @Test
    fun aFatalErrorFailsFastAndLogsOnlyItsCode() {
        val server = server()
        val stt = sttFor(server)
        stt.start()
        waitFor("open") { logs.any { it.startsWith("open ") } }
        server.sendText("""{"event":"error","code":"mock_missing_cassette","is_fatal":true,"message":"no cassette for Jaya-kku message pannu"}""")
        waitFor("failure") { stt.isFailed() }

        val (result, ms) = timed { stt.awaitFinal(timeoutMs = 5_000L) }

        assertNull(result)
        assertTrue("waited ${ms}ms", ms < 1_000L)
        assertTrue(logs.toString(), logs.contains("error code=mock_missing_cassette fatal=true"))
        assertFalse(logs.toString(), logs.any { it.contains("cassette for") })
    }

    @Test
    fun detectsCollapsedStreamingTranscriptOnLongAudio() {
        assertTrue(StreamingStt.looksTruncated(audioWavBytes = 180_076, text = "YouTube Music."))
        assertFalse(StreamingStt.looksTruncated(audioWavBytes = 60_000, text = "YouTube Music."))
        assertFalse(StreamingStt.looksTruncated(audioWavBytes = 180_076, text = "YouTube Music open panni Imagine Dragons play pannu."))
    }
}
