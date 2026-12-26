package app.maya.stubs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The links below are built the way Maya builds them (MayaService.kt, DeepLinks.kt). */
class LinksTest {
    /** android.net.Uri.encode: keeps letters, digits and _-!.~'()*, percent-encodes UTF-8 for the rest. */
    private fun uriEncode(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (c < 0x80 && (ch.isLetterOrDigit() || ch in "_-!.~'()*")) append(ch) else append("%%%02X".format(c))
        }
    }

    @Test fun whatsappSendLinkAsMayaBuildsIt() {
        val body = "naan late-aa varen"
        val chat = WhatsAppLinks.parse("https://api.whatsapp.com/send?phone=919876543210&text=" + uriEncode(body))
        assertEquals(WhatsAppChat("919876543210", body), chat)
    }

    @Test fun whatsappKeepsTamilEmojiAndReservedCharacters() {
        val body = "நான் late-ஆ வரேன் 🙏 & 100% sure? #yes"
        assertEquals(body, WhatsAppLinks.parse("https://api.whatsapp.com/send?phone=919876543210&text=" + uriEncode(body))?.text)
    }

    @Test fun whatsappCallLinkHasNoText() {
        assertEquals(WhatsAppChat("919876543210", null), WhatsAppLinks.parse("https://api.whatsapp.com/send?phone=919876543210"))
    }

    @Test fun whatsappShortAndAppLinks() {
        assertEquals(WhatsAppChat("919876543210", "hi there"), WhatsAppLinks.parse("https://wa.me/919876543210?text=hi%20there"))
        assertEquals(WhatsAppChat("919876543210", "hi there"), WhatsAppLinks.parse("https://wa.me/+91-98765-43210?text=hi+there"))
        assertEquals(WhatsAppChat(null, "share me"), WhatsAppLinks.parse("https://wa.me/?text=share%20me"))
        assertEquals(WhatsAppChat("15551234567", "yo"), WhatsAppLinks.parse("whatsapp://send?phone=+15551234567&text=yo"))
    }

    @Test fun whatsappRejectsOtherLinks() {
        assertNull(WhatsAppLinks.parse("https://www.whatsapp.com/download"))
        assertNull(WhatsAppLinks.parse("https://example.com/send?phone=1"))
        assertNull(WhatsAppLinks.parse(""))
        assertNull(WhatsAppLinks.parse(null))
    }

    @Test fun whatsappNumbers() {
        assertTrue(WhatsAppLinks.isValidPhone("919876543210"))
        assertFalse(WhatsAppLinks.isValidPhone("12345"))
        assertFalse(WhatsAppLinks.isValidPhone(null))
        assertEquals("+91 98765 43210", WhatsAppLinks.displayNumber("919876543210"))
        assertEquals("+15551234567", WhatsAppLinks.displayNumber("15551234567"))
        assertTrue(WhatsAppLinks.samePerson("+91 98765 43210", "919876543210"))
        assertTrue(WhatsAppLinks.samePerson("09876543210", "919876543210"))
        assertFalse(WhatsAppLinks.samePerson("9876543211", "919876543210"))
    }

    @Test fun youtubeLinks() {
        assertEquals(YouTubeTarget.Search("ilaiyaraaja songs"), YouTubeLinks.parse("https://www.youtube.com/results?search_query=" + uriEncode("ilaiyaraaja songs")))
        assertEquals(YouTubeTarget.Search("a+b"), YouTubeLinks.parse("https://m.youtube.com/results?search_query=a%2Bb"))
        assertEquals(YouTubeTarget.Channel("mrbeast"), YouTubeLinks.parse("https://www.youtube.com/@mrbeast"))
        assertEquals(YouTubeTarget.Watch("dQw4w9WgXcQ"), YouTubeLinks.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10"))
        assertEquals(YouTubeTarget.Watch("abc"), YouTubeLinks.parse("https://youtu.be/abc"))
        assertEquals(YouTubeTarget.Watch("abc"), YouTubeLinks.parse("https://www.youtube.com/shorts/abc"))
        assertEquals(YouTubeTarget.Watch("abc"), YouTubeLinks.parse("vnd.youtube:abc"))
        assertEquals(YouTubeTarget.Home, YouTubeLinks.parse("https://www.youtube.com/feed/library"))
        assertEquals(YouTubeTarget.Home, YouTubeLinks.parse("https://www.youtube.com/results?search_query="))
        assertEquals(YouTubeTarget.Search("lofi"), YouTubeLinks.fromSearch(" lofi "))
        assertEquals(YouTubeTarget.Home, YouTubeLinks.fromSearch(null))
    }

    @Test fun swiggyLinks() {
        assertEquals(SwiggyTarget.Search("chicken biryani"), SwiggyLinks.parse("https://www.swiggy.com/search?query=chicken%20biryani"))
        assertEquals(SwiggyTarget.Search("dosa"), SwiggyLinks.parse("swiggy://explore?query=dosa"))
        assertEquals(SwiggyTarget.Home, SwiggyLinks.parse("https://www.swiggy.com/restaurants"))
    }

    @Test fun spotifyLinks() {
        assertEquals(SpotifyTarget.Search("anirudh hits"), SpotifyLinks.parse("https://open.spotify.com/search/anirudh%20hits"))
        assertEquals(SpotifyTarget.Search("a+b"), SpotifyLinks.parse("https://open.spotify.com/search/a+b"))
        assertEquals(SpotifyTarget.Item("track", "4uLU6hMCjMI75M1A2tKUQC"), SpotifyLinks.parse("https://open.spotify.com/intl-en/track/4uLU6hMCjMI75M1A2tKUQC?si=x"))
        assertEquals(SpotifyTarget.Search("tamil songs"), SpotifyLinks.parse("spotify:search:tamil%20songs"))
        assertEquals(SpotifyTarget.Item("artist", "123"), SpotifyLinks.parse("spotify:artist:123"))
        assertEquals(SpotifyTarget.Home, SpotifyLinks.parse("https://open.spotify.com/"))
    }

    @Test fun mapsLinks() {
        assertEquals(MapsTarget.Navigate("Chennai Central", null), MapsLinks.parse("google.navigation:q=" + uriEncode("Chennai Central")))
        assertEquals(MapsTarget.Navigate("Anna Nagar", "w"), MapsLinks.parse("google.navigation:q=Anna+Nagar&mode=w"))
        assertEquals(MapsTarget.Search("petrol bunk"), MapsLinks.parse("geo:0,0?q=petrol%20bunk"))
        assertEquals(MapsTarget.Point(13.08, 80.27), MapsLinks.parse("geo:13.08,80.27"))
        assertEquals(MapsTarget.Home, MapsLinks.parse("geo:0,0"))
        assertEquals(MapsTarget.Search("T Nagar"), MapsLinks.parse("https://maps.google.com/?q=T%20Nagar"))
        assertEquals(MapsTarget.Search("pizza"), MapsLinks.parse("https://www.google.com/maps/search/?api=1&query=pizza"))
        assertEquals(MapsTarget.Navigate("Airport", "driving"), MapsLinks.parse("https://www.google.com/maps/dir/?api=1&destination=Airport&travelmode=driving"))
        assertEquals(MapsTarget.Home, MapsLinks.parse("https://www.google.com/search?q=maps"))
    }

    @Test fun instagramLinks() {
        assertEquals(InstagramTarget.Profile("nasa"), InstagramLinks.parse("https://www.instagram.com/nasa/"))
        assertEquals(InstagramTarget.Profile("a.b_c"), InstagramLinks.parse("instagram://user?username=a.b_c"))
        assertEquals(InstagramTarget.Home, InstagramLinks.parse("https://www.instagram.com/reel/xyz/"))
        assertEquals(InstagramTarget.Home, InstagramLinks.parse(null))
    }

    @Test fun lenientParserNeverThrows() {
        for (s in listOf("%", "%zz", "https://", "geo:", ":", "a:b:c", "https://host?x=%E0%A4", "http://[::1]/x?y=1", "\u0000")) {
            LinkUri.parse(s).queryPairs()
            LinkUri.parse(s).pathSegments
        }
        assertEquals("100%", LinkUri.decode("100%", plusAsSpace = true))
        assertEquals("a b", LinkUri.decode("a+b", plusAsSpace = true))
        assertEquals("a+b", LinkUri.decode("a+b", plusAsSpace = false))
    }
}
