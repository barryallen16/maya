package app.maya.platform.audio.speak

import app.maya.contracts.SpeakResult

/**
 * The 1.5 s first-byte timeout rule (base design §6.2: streaming, first audio ≈ 0.3 s,
 * 1.5 s first-byte timeout → cached line, else REST; a question is never half-heard).
 *
 * Pure decision only. Streaming transport, the cache lookup and AudioTrack playback need
 * device probes PR-8 and PR-14 and are not implemented here.
 */
object FirstBytePolicy {
    /** First-byte timeout in milliseconds (base design §6.2). */
    const val TIMEOUT_MS: Long = 1500

    /**
     * [firstByteWithinTimeoutMs] is the measured first-byte latency in milliseconds, or
     * [Long.MAX_VALUE] when no byte arrived at all. [timeoutMs] defaults to [TIMEOUT_MS].
     */
    fun decide(
        cacheHit: Boolean,
        firstByteWithinTimeoutMs: Long,
        timeoutMs: Long = TIMEOUT_MS,
    ): FirstByteAction = when {
        firstByteWithinTimeoutMs <= timeoutMs -> FirstByteAction.FromRest
        cacheHit -> FirstByteAction.PlayCached
        else -> FirstByteAction.Fail(fellBackToCache = false)
    }

    /** Maps the same decision to the Speaker contract's [SpeakResult]. */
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
