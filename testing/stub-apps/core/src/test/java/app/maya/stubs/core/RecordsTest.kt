package app.maya.stubs.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The record format the runner parses, and the provider's --where filter. */
class RecordsTest {
    @Test fun jsonRoundTripsThroughOrgJson() {
        val text = "line1\n\"quoted\" \\ tab\t நான் 🙏 \u2028 \u0001"
        val line = Json.write(
            linkedMapOf(
                "seq" to 3L, "type" to "sent", "text" to text, "n" to 1.5, "ok" to true, "none" to null,
                "list" to listOf(1, "a", null), "nested" to mapOf("k" to arrayOf("x", "y")),
            ),
        )
        assertFalse(line.contains('\n'))
        val o = JSONObject(line)
        assertEquals(3, o.getInt("seq"))
        assertEquals(text, o.getString("text"))
        assertEquals(1.5, o.getDouble("n"), 0.0)
        assertTrue(o.getBoolean("ok"))
        assertTrue(o.isNull("none"))
        assertEquals(3, o.getJSONArray("list").length())
        assertEquals("y", (o.getJSONObject("nested").get("k") as JSONArray).getString(1))
    }

    @Test fun nonFiniteNumbersStayValidJson() {
        JSONObject(Json.write(mapOf("a" to Double.NaN, "b" to Float.POSITIVE_INFINITY)))
    }

    @Test fun filterParsesTypeAndSeq() {
        assertEquals(EventFilter("sent", null), EventFilter.parse("type=sent"))
        assertEquals(EventFilter("sent", null), EventFilter.parse("type = 'sent'"))
        assertEquals(EventFilter("play", 4), EventFilter.parse("type=\"play\" AND seq>4"))
        assertEquals(EventFilter(null, null), EventFilter.parse(null))
        val f = EventFilter.parse("seq>2")
        assertFalse(f.matches(2, "intent"))
        assertTrue(f.matches(3, "intent"))
    }

    @Test fun fieldReadsTopLevelValues() {
        val line = Json.write(linkedMapOf("seq" to 12L, "time" to 1L, "type" to "sent", "text" to "say \"type\":\"x\""))
        assertEquals("12", EventFilter.field(line, "seq"))
        assertEquals("sent", EventFilter.field(line, "type"))
        assertNull(EventFilter.field(line, "missing"))
    }

    @Test fun youtubeResultsAreStableAndLabelledLikeYouTube() {
        val a = YouTubeCatalog.results("ilaiyaraaja songs")
        assertEquals(a, YouTubeCatalog.results("ilaiyaraaja songs"))
        assertEquals(5, a.size)
        assertEquals("Ilaiyaraaja Songs - Official Video", a[0].title)
        assertEquals(
            "Ilaiyaraaja Songs - Official Video - 4 minutes, 2 seconds - Go to channel - Sona Music Studio - 1M views - 2 years ago - play video",
            a[0].contentDescription,
        )
        assertEquals(5, a.map { it.id }.toSet().size)
        assertTrue(a.all { it.id.length == 11 })
    }

    @Test fun durationsAndCounts() {
        assertEquals("4 minutes, 2 seconds", YouTubeCatalog.spokenDuration(242))
        assertEquals("1 hour, 2 minutes, 5 seconds", YouTubeCatalog.spokenDuration(3725))
        assertEquals("1 minute", YouTubeCatalog.spokenDuration(60))
        assertEquals("0 seconds", YouTubeCatalog.spokenDuration(0))
        assertEquals("1:02:05", YouTubeCatalog.clockDuration(3725))
        assertEquals("4:02", YouTubeCatalog.clockDuration(242))
        assertEquals("1M", YouTubeCatalog.compactCount(1_000_000))
        assertEquals("23M", YouTubeCatalog.compactCount(23_400_000))
        assertEquals("5.6M", YouTubeCatalog.compactCount(5_600_000))
        assertEquals("870K", YouTubeCatalog.compactCount(870_000))
        assertEquals("450", YouTubeCatalog.compactCount(450))
    }

    @Test fun otherCatalogsUseTheQuery() {
        assertEquals("Biryani Point", SwiggyCatalog.results("biryani")[0].name)
        assertTrue(SwiggyCatalog.results("biryani")[0].contentDescription.startsWith("Biryani Point, 4.3 stars, 30-35 mins"))
        assertEquals("Anirudh Hits", SpotifyCatalog.results("anirudh hits")[0].title)
        assertEquals("Song • Studio Collective", SpotifyCatalog.results("x")[0].subtitle)
        assertEquals("T Nagar Bus Stand", MapsCatalog.results("t nagar")[1].name)
        assertEquals(MapsCatalog.route("Airport"), MapsCatalog.route("Airport"))
    }
}
