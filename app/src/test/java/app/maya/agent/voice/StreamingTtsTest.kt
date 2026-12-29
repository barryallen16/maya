package app.maya.agent.voice

import app.maya.agent.sarvam.SarvamClient
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList

class StreamingTtsTest {
    private fun pcm(n: Int): ByteArray = ByteArray(n) { (it * 7 + 3).toByte() }

    private fun feed(assembler: PcmStreamAssembler, input: ByteArray, sizes: List<Int>): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var off = 0
        var i = 0
        while (off < input.size) {
            val n = minOf(sizes[i % sizes.size], input.size - off)
            out.add(assembler.accept(input.copyOfRange(off, off + n)))
            off += n
            i++
        }
        return out
    }

    private fun joined(parts: List<ByteArray>): ByteArray {
        val all = ByteArrayOutputStream()
        parts.forEach { all.write(it) }
        return all.toByteArray()
    }

    private fun wavOf(sampleRate: Int, pcm: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(36 + pcm.size)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16)
        out.putShort(1)
        out.putShort(1)
        out.putInt(sampleRate)
        out.putInt(sampleRate * 2)
        out.putShort(2)
        out.putShort(16)
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(pcm.size)
        out.put(pcm)
        return out.array()
    }

    private fun oversizedRiffHeader(junkSize: Int): ByteArray {
        val out = ByteBuffer.allocate(20 + junkSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(12 + junkSize)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("JUNK".toByteArray(Charsets.US_ASCII))
        out.putInt(junkSize)
        out.put(ByteArray(junkSize))
        return out.array()
    }

    @Test
    fun rawPcmSplitMidSampleIsReassembledIntoWholeSamples() {
        val input = pcm(1_001)
        val parts = feed(PcmStreamAssembler(), input, listOf(3, 1, 7, 2, 513))
        assertTrue(parts.all { it.size % 2 == 0 })
        assertArrayEquals(input.copyOf(1_000), joined(parts))
    }

    @Test
    fun wavHeaderSplitAcrossChunksIsStrippedAndRateRead() {
        val body = pcm(600)
        val wav = AudioIO.wrapWav(body, 22_050, 1, 16)
        val assembler = PcmStreamAssembler()
        val parts = feed(assembler, wav, listOf(2, 5, 11, 30, 100))
        assertArrayEquals(body, joined(parts))
        assertEquals(22_050, assembler.sampleRate)
    }

    @Test
    fun wavHeaderWithExtraChunkBeforeDataIsSkipped() {
        val body = pcm(64)
        val list = ByteBuffer.allocate(8 + 6).order(ByteOrder.LITTLE_ENDIAN)
            .put("LIST".toByteArray()).putInt(5).put(byteArrayOf(1, 2, 3, 4, 5, 0)).array()
        val plain = AudioIO.wrapWav(body, 24_000, 1, 16)
        val wav = plain.copyOfRange(0, 36) + list + plain.copyOfRange(36, plain.size)
        val assembler = PcmStreamAssembler()
        assertArrayEquals(body, joined(feed(assembler, wav, listOf(9))))
        assertEquals(24_000, assembler.sampleRate)
    }

    @Test
    fun tinyFirstChunkWaitsUntilFormatIsKnown() {
        val assembler = PcmStreamAssembler()
        assertEquals(0, assembler.accept(byteArrayOf(1, 2)).size)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), assembler.accept(byteArrayOf(3, 4)))
        assertNull(assembler.sampleRate)
    }

    @Test
    fun stripsWavHeaderAndExtractsSampleRateAcrossOddChunks() {
        val pcm = ByteArray(18) { (it + 1).toByte() }
        val wav = wavOf(24_000, pcm)

        for (chunkSize in listOf(1, 3, 5)) {
            val assembler = PcmStreamAssembler()
            val collected = ByteArrayOutputStream()
            var offset = 0
            while (offset < wav.size) {
                val end = minOf(offset + chunkSize, wav.size)
                val out = assembler.accept(wav.copyOfRange(offset, end))
                assertEquals(0, out.size % 2)
                collected.write(out)
                offset = end
            }
            assertEquals(24_000, assembler.sampleRate)
            assertArrayEquals(pcm, collected.toByteArray())
        }
    }

    @Test
    fun ignoresAnImplausibleRateInTheHeader() {
        val assembler = PcmStreamAssembler()
        val body = pcm(8)
        assertArrayEquals(body, assembler.accept(AudioIO.wrapWav(body, 1_000_000, 1, 16)))
        assertNull(assembler.sampleRate)
    }

    @Test
    fun carriesOddByteAcrossRawHeaderlessPcmChunks() {
        val assembler = PcmStreamAssembler()
        assertEquals(0, assembler.accept(byteArrayOf(0x11, 0x22, 0x33)).size)
        assertArrayEquals(byteArrayOf(0x11, 0x22, 0x33, 0x44), assembler.accept(byteArrayOf(0x44, 0x55)))
        assertArrayEquals(byteArrayOf(0x55, 0x66, 0x77, 0x88.toByte()), assembler.accept(byteArrayOf(0x66, 0x77, 0x88.toByte())))
        assertEquals(0, assembler.accept(byteArrayOf(0x01, 0x02, 0x03), 1).size)
        assertArrayEquals(byteArrayOf(0x01, 0x04), assembler.accept(byteArrayOf(0x04)))
        assertNull(assembler.sampleRate)
    }

    @Test
    fun flushesOversizedUnterminatedRiffHeaderAndContinuesStreaming() {
        val boundaryAssembler = PcmStreamAssembler()
        val exactLimit = oversizedRiffHeader(4_076)
        assertEquals(0, boundaryAssembler.accept(exactLimit).size)
        val tail = byteArrayOf(0x01, 0x02)
        assertArrayEquals(exactLimit + tail, boundaryAssembler.accept(tail))
        val after = byteArrayOf(0x03, 0x04)
        assertArrayEquals(after, boundaryAssembler.accept(after))
        assertNull(boundaryAssembler.sampleRate)

        val largeAssembler = PcmStreamAssembler()
        val huge = oversizedRiffHeader(5_000)
        assertArrayEquals(huge, largeAssembler.accept(huge))
        val next = byteArrayOf(0x0A, 0x0B)
        assertArrayEquals(next, largeAssembler.accept(next))
        assertNull(largeAssembler.sampleRate)
    }

    @Test
    fun payloadUsesStreamingFieldNamesAndRawPcm() {
        val p = StreamingTts.buildPayload("hi", "ta-IN", "gokul_ta_narration", 3.0, 24_000)
        assertEquals("ta-IN", p.getString("language_code"))
        assertFalse(p.has("target_language_code"))
        assertEquals("linear16", p.getString("output_audio_codec"))
        assertEquals(24_000, p.getInt("speech_sample_rate"))
        assertEquals(2.0, p.getDouble("pace"), 0.0)
        assertEquals("bulbul:v4-flash", p.getString("model"))
        assertEquals("gokul_ta_narration", p.getString("speaker"))
        assertFalse(StreamingTts.buildPayload("hi", "ta-IN", null, 1.0, 24_000).has("speaker"))
    }

    @Test
    fun buildsPayloadWithExpectedFieldsClampedPaceAndOptionalSpeaker() {
        val full = StreamingTts.buildPayload("Hello", "ta-IN", "anushka", 1.2, 24_000)
        assertEquals("Hello", full.getString("text"))
        assertEquals("ta-IN", full.getString("language_code"))
        assertFalse(full.has("target_language_code"))
        assertEquals("linear16", full.getString("output_audio_codec"))
        assertEquals(SarvamClient.MODEL_BULBUL, full.getString("model"))
        assertEquals(1.2, full.getDouble("pace"), 0.0001)
        assertEquals(24_000, full.getInt("speech_sample_rate"))
        assertEquals("anushka", full.getString("speaker"))

        val lowPace = StreamingTts.buildPayload("Hi", "en-IN", null, 0.1, 16_000)
        assertEquals(0.5, lowPace.getDouble("pace"), 0.0001)
        assertEquals(16_000, lowPace.getInt("speech_sample_rate"))
        assertFalse(lowPace.has("speaker"))

        val highPaceEmptySpeaker = StreamingTts.buildPayload("Hi", "en-IN", "", 3.5, 24_000)
        assertEquals(2.0, highPaceEmptySpeaker.getDouble("pace"), 0.0001)
        assertFalse(highPaceEmptySpeaker.has("speaker"))

        val blankSpeaker = StreamingTts.buildPayload("Hi", "en-IN", "   ", 1.0, 24_000)
        assertFalse(blankSpeaker.has("speaker"))
    }

    @Test
    fun drainedOnlyOnceEveryRealFrameHasPlayed() {
        assertFalse(StreamingTts.isDrained(playbackHeadFrames = 999, framesWritten = 1_000))
        assertTrue(StreamingTts.isDrained(playbackHeadFrames = 1_000, framesWritten = 1_000))
        assertTrue(StreamingTts.isDrained(playbackHeadFrames = 1_500, framesWritten = 1_000))
        assertTrue(StreamingTts.isDrained(playbackHeadFrames = 0, framesWritten = 0))
    }

    @Test
    fun requestGoesToTheGivenOriginAndAnErrorIsLoggedAsMetadataOnly() {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val seen = CopyOnWriteArrayList<String>()
        server.createContext("/text-to-speech/stream") { ex ->
            val body = JSONObject(ex.requestBody.readBytes().toString(Charsets.UTF_8))
            seen.add("${ex.requestMethod} ${ex.requestURI.path} key=${ex.requestHeaders.getFirst("api-subscription-key")} text=${body.getString("text")}")
            val reply = """{"error":"cannot speak: Jaya-kku message pannu"}""".toByteArray()
            ex.sendResponseHeaders(503, reply.size.toLong())
            ex.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val logs = CopyOnWriteArrayList<String>()
            val tts = StreamingTts(apiKey = "test-key", baseUrl = "http://127.0.0.1:${server.address.port}", onLog = { logs.add(it) })
            var firstAudioCalls = 0
            val result = tts.speak("Jaya-kku message pannu", beforeFirstAudio = { firstAudioCalls++ })

            assertNull(result.pcm)
            assertFalse(result.startedAudio)
            assertEquals(0, firstAudioCalls)
            assertEquals(listOf("POST /text-to-speech/stream key=test-key text=Jaya-kku message pannu"), seen)
            assertEquals(1, logs.size)
            assertTrue(logs[0], logs[0].matches(Regex("http=503 ms=\\d+")))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun stopBeforeSpeakingSendsNothing() {
        val tts = StreamingTts(apiKey = "test-key", baseUrl = "http://127.0.0.1:9")
        tts.stop()
        val result = tts.speak("hello")
        assertNull(result.pcm)
        assertFalse(result.startedAudio)
        assertEquals(-1L, result.firstAudioMs)
    }

    @Test
    fun preRollBytesComputesEvenByteCountForBtMs() {
        assertEquals(15_360, StreamingTts.preRollBytes(24_000, 320))
        assertEquals(0, StreamingTts.preRollBytes(24_000, 0))
        assertEquals(0, StreamingTts.preRollBytes(0, 320))
    }

    @Test
    fun timesOutBeforeFirstAudioAndLogsTimeout() {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/text-to-speech/stream") { ex ->
            runCatching { Thread.sleep(1_200L) }
            val reply = ByteArray(0)
            runCatching {
                ex.sendResponseHeaders(200, reply.size.toLong())
                ex.responseBody.close()
            }
        }
        server.start()
        try {
            val logs = CopyOnWriteArrayList<String>()
            val tts = StreamingTts(
                apiKey = "test-key",
                baseUrl = "http://127.0.0.1:${server.address.port}",
                firstAudioTimeoutMs = 200L,
                onLog = { logs.add(it) },
            )
            val result = tts.speak("hi")
            assertNull(result.pcm)
            assertFalse(result.startedAudio)
            assertEquals(-1L, result.firstAudioMs)
            assertTrue(logs.toString(), logs.any { it.contains("first_audio_timeout ms=200") })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun ioExceptionFallsBackCleanlyWithoutStartingAudio() {
        val logs = CopyOnWriteArrayList<String>()
        val tts = StreamingTts(
            apiKey = "test-key",
            baseUrl = "http://127.0.0.1:1",
            onLog = { logs.add(it) },
        )
        var beforeFirstAudioCalled = false
        val result = tts.speak("hello", beforeFirstAudio = { beforeFirstAudioCalled = true })
        assertNull(result.pcm)
        assertFalse(result.startedAudio)
        assertFalse(beforeFirstAudioCalled)
        assertEquals(-1L, result.firstAudioMs)
    }

    @Test
    fun cloneStreamRejectsUnsupportedLanguageWithoutCallingServer() {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val seen = CopyOnWriteArrayList<String>()
        server.createContext("/voices/clone/stream") { ex ->
            seen.add(ex.requestURI.path)
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.close()
        }
        server.start()
        try {
            val logs = CopyOnWriteArrayList<String>()
            val tts = StreamingTts(
                apiKey = "test-key",
                baseUrl = "http://127.0.0.1:${server.address.port}",
                onLog = { logs.add(it) },
            )
            val result = tts.speak("hello", languageCode = "ur-IN", speaker = "svc-test-voice", useCloneEndpoint = true)
            assertNull(result.pcm)
            assertFalse(result.startedAudio)
            assertTrue(seen.isEmpty())
            assertTrue(logs.contains("clone_unsupported_lang"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cloneStreamSplitsLongTextOver1000CharsAndOmitsPace() {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val bodies = CopyOnWriteArrayList<String>()
        server.createContext("/voices/clone/stream") { ex ->
            bodies.add(ex.requestBody.readBytes().toString(Charsets.UTF_8))
            ex.sendResponseHeaders(503, 0)
            ex.responseBody.close()
        }
        server.start()
        try {
            val tts = StreamingTts(
                apiKey = "test-key",
                baseUrl = "http://127.0.0.1:${server.address.port}",
            )
            val first = tts.speak("a".repeat(120), languageCode = "ta-IN", speaker = "svc-test-voice", pace = 1.5, useCloneEndpoint = true)
            assertNull(first.pcm)
            assertEquals(1, bodies.size)
            assertFalse(bodies[0].contains("name=\"pace\""))
            assertTrue(bodies[0].contains("name=\"language_code\""))
            assertTrue(bodies[0].contains("ta-IN"))

            val longChunks = SarvamClient.chunkTextForClone("${"a".repeat(650)}. ${"b".repeat(650)}.")
            assertEquals(2, longChunks.size)
            assertTrue(longChunks.all { it.length <= SarvamClient.CLONE_MAX_CHARS })
        } finally {
            server.stop(0)
        }
    }
}
