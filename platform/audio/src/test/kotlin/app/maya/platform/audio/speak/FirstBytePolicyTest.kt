package app.maya.platform.audio.speak

import app.maya.contracts.SpeakResult
import org.junit.Assert.assertEquals
import org.junit.Test

class FirstBytePolicyTest {
    @Test
    fun firstByteInTimeComesFromRest() {
        assertEquals(FirstByteAction.FromRest, FirstBytePolicy.decide(cacheHit = false, firstByteWithinTimeoutMs = 300))
        assertEquals(FirstByteAction.FromRest, FirstBytePolicy.decide(cacheHit = true, firstByteWithinTimeoutMs = 1500))
    }

    @Test
    fun timeoutWithCachePlaysCached() {
        assertEquals(FirstByteAction.PlayCached, FirstBytePolicy.decide(cacheHit = true, firstByteWithinTimeoutMs = 1501))
        assertEquals(FirstByteAction.PlayCached, FirstBytePolicy.decide(cacheHit = true, firstByteWithinTimeoutMs = Long.MAX_VALUE))
    }

    @Test
    fun timeoutWithoutCacheFails() {
        val action = FirstBytePolicy.decide(cacheHit = false, firstByteWithinTimeoutMs = 1501)
        assertEquals(FirstByteAction.Fail(fellBackToCache = false), action)
    }

    @Test
    fun timeoutWithCacheMapsToFailedWithFellBackToCache() {
        assertEquals(SpeakResult.Failed(fellBackToCache = true), FirstBytePolicy.toSpeakResult(cacheHit = true, firstByteWithinTimeoutMs = 2000))
    }

    @Test
    fun timeoutWithoutCacheMapsToFailedWithoutFallback() {
        assertEquals(
            SpeakResult.Failed(fellBackToCache = false),
            FirstBytePolicy.toSpeakResult(cacheHit = false, firstByteWithinTimeoutMs = 2000),
        )
    }

    @Test
    fun inTimeMapsToDone() {
        assertEquals(SpeakResult.Done, FirstBytePolicy.toSpeakResult(cacheHit = false, firstByteWithinTimeoutMs = 300))
    }

    @Test
    fun customTimeoutIsHonoured() {
        assertEquals(
            FirstByteAction.FromRest,
            FirstBytePolicy.decide(cacheHit = false, firstByteWithinTimeoutMs = 500, timeoutMs = 500),
        )
        assertEquals(
            FirstByteAction.PlayCached,
            FirstBytePolicy.decide(cacheHit = true, firstByteWithinTimeoutMs = 501, timeoutMs = 500),
        )
    }
}
