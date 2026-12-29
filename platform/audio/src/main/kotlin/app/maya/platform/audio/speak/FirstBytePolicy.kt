package app.maya.platform.audio.speak

import app.maya.contracts.SpeakResult

object FirstBytePolicy {
    const val TIMEOUT_MS: Long = 1500

    fun decide(
        cacheHit: Boolean,
        firstByteWithinTimeoutMs: Long,
        timeoutMs: Long = TIMEOUT_MS,
    ): FirstByteAction = when {
        firstByteWithinTimeoutMs <= timeoutMs -> FirstByteAction.FromRest
        cacheHit -> FirstByteAction.PlayCached
        else -> FirstByteAction.Fail(fellBackToCache = false)
    }

    fun toSpeakResult(
        cacheHit: Boolean,
        firstByteWithinTimeoutMs: Long,
        timeoutMs: Long = TIMEOUT_MS,
    ): SpeakResult = when (decide(cacheHit, firstByteWithinTimeoutMs, timeoutMs)) {
        FirstByteAction.FromRest -> SpeakResult.Done
        FirstByteAction.PlayCached -> SpeakResult.Failed(fellBackToCache = true)
        is FirstByteAction.Fail -> SpeakResult.Failed(fellBackToCache = false)
    }
}
