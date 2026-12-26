package app.maya.agent.voice

import app.maya.agent.sarvam.SarvamEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingSttUrlTest {
    private val query = "?model=saaras:v4&stream_type=fast&encoding=linear16&sample_rate=16000" +
        "&language_code=auto&mode=codemix&endpointing=vad&silence_duration_ms=1000&min_speech_duration_ms=200"

    @Test
    fun publicApiUrlIsUnchanged() {
        assertEquals(
            "wss://api.sarvam.ai/speech-to-text-realtime/ws$query",
            StreamingStt.realtimeUrl(SarvamEndpoint.DEFAULT_BASE_URL, "auto", "codemix", 1000, emptyList()),
        )
    }

    @Test
    fun keytermsAreEncodedAsBefore() {
        assertEquals(
            "wss://api.sarvam.ai/speech-to-text-realtime/ws$query&keyterms=%5B%22Amma%22%2C%22Jaya%22%5D",
            StreamingStt.realtimeUrl(SarvamEndpoint.DEFAULT_BASE_URL, "auto", "codemix", 1000, listOf(" Amma ", "Jaya", "  ")),
        )
    }

    @Test
    fun mockUsesAPlainSocketOnTheSameOrigin() {
        assertEquals(
            "ws://10.0.2.2:8787/speech-to-text-realtime/ws$query",
            StreamingStt.realtimeUrl("http://10.0.2.2:8787", "auto", "codemix", 1000, emptyList()),
        )
    }

    private fun keytermsOf(url: String): List<String>? {
        val raw = url.substringAfter("&keyterms=", missingDelimiterValue = "").ifEmpty { return null }
        val arr = org.json.JSONArray(java.net.URLDecoder.decode(raw, "UTF-8"))
        return List(arr.length()) { arr.getString(it) }
    }

    @Test
    fun spacesInANameAreSentAsPercent20() {
        val url = StreamingStt.realtimeUrl(SarvamEndpoint.DEFAULT_BASE_URL, "auto", "codemix", 1000, listOf("VJ Siddhu Vlogs"))
        assertTrue(url, url.endsWith("&keyterms=%5B%22VJ%20Siddhu%20Vlogs%22%5D"))
        assertFalse(url, url.contains('+'))
    }

    @Test
    fun blankKeytermsDoNotTakeTheSlotsOfRealNames() {
        val names = (1..60).map { "Name$it" }
        assertEquals(names.take(50), keytermsOf(StreamingStt.realtimeUrl(SarvamEndpoint.DEFAULT_BASE_URL, "auto", "codemix", 1000, listOf(" ", "") + names)))
    }

    @Test
    fun onlyBlankKeytermsSendNoKeytermParameter() {
        assertEquals(
            "wss://api.sarvam.ai/speech-to-text-realtime/ws$query",
            StreamingStt.realtimeUrl(SarvamEndpoint.DEFAULT_BASE_URL, "auto", "codemix", 1000, listOf(" ", "")),
        )
    }

    @Test
    fun aLongKeytermIsCutTo64Characters() {
        assertEquals(listOf("x".repeat(64)), keytermsOf(StreamingStt.realtimeUrl(SarvamEndpoint.DEFAULT_BASE_URL, "auto", "codemix", 1000, listOf("x".repeat(100)))))
    }
}
