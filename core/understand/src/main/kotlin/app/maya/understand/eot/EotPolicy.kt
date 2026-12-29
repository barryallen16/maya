package app.maya.understand.eot

/**
 * Pure end-of-turn policy: VAD `speech_end` + complete-probability + `looksUnfinished`,
 * timestamp-driven. Base design §6.2 line 461.
 *
 * Rules: VAD silence ≥ 300 ms closes a speech segment; the segment's final text is joined with the
 * prior finals so resumed utterances accumulate. COMPLETE when classifier ≥ 0.5 and not
 * `looksUnfinished` → [EotAction.Complete] after the COMPLETE wait; UNFINISHED when
 * `looksUnfinished` or classifier < 0.05 → wait UNFINISHED; else UNSURE → wait UNSURE. Resumed
 * speech during a wait resets the clock and returns [EotAction.Resumed], never a cut to idle.
 *
 * The short-answer confirm window (tunables `shortAnswer = true`, base design §6.2 line 462):
 * COMPLETE after 0.3 s, inside a 4 s window measured from the first speech decision; once that
 * window expires the policy takes the documented short-answer completion.
 * `shortcut: the design states only the window length and takes no expiry action beyond it, so
 * expiry completes with the final text heard; revisit when the confirm-window spec adds one.`
 *
 * Hard cap: 15 s from [listenStart] → [EotAction.Cap] with `LISTEN_CAP`, never a silent cut. Every
 * event and every [tick] checks the cap first, so no transition can keep a listener open past it.
 *
 * Every decision is pure: the caller supplies `nowMs` and drives the sleeps. [tick] before
 * [listenStart] returns [EotAction.Wait] with the full VAD-silence wait and sets nothing.
 * `shortcut: EotClassifier weights and looksUnfinished are blocked:K0.8; defaults are wired when
 * the reference artifacts arrive` — unwired defaults answer 0.0 / false. The EOT replay acceptance
 * (median ≤ 1.0 s, 0/13 hesitation cuts) is `blocked:K0.8`.
 */
class EotPolicy(
    private val classifier: EotClassifier = EotClassifier.Unwired,
    private val unfinished: UnfinishedDetector = UnfinishedDetector.Unwired,
    private val tunables: EotTunables = EotTunables.DEFAULT,
) {
    private var startMs: Long? = null
    private val finalTexts = ArrayList<String>()
    private var segmentEndMs: Long? = null
    private var decisionWaitMs: Int? = null
    private var completed = false
    private var capped = false
    private var firstDecisionMs: Long? = null

    /** Starts a listen at [nowMs]; resets all state. */
    fun listenStart(nowMs: Long) {
        startMs = nowMs
        finalTexts.clear()
        segmentEndMs = null
        decisionWaitMs = null
        completed = false
        capped = false
        firstDecisionMs = null
    }

    /** VAD flagged speech at [nowMs]. Speech during the wait resumes and keeps the joined text. */
    fun onSpeechStart(nowMs: Long): EotAction {
        gate(nowMs)?.let { return it }
        val resumed = decisionWaitMs != null || completed
        completed = false
        segmentEndMs = null
        decisionWaitMs = null
        startMs = startMs ?: nowMs
        return if (resumed) EotAction.Resumed else EotAction.KeepListening
    }

    /** VAD `speech_end` at [nowMs] with the segment's final text; the decision wait starts here. */
    fun onSpeechEnd(nowMs: Long, text: String): EotAction {
        gate(nowMs)?.let { return it }
        if (text.isNotBlank()) finalTexts += text
        segmentEndMs = nowMs
        decisionWaitMs = null
        return EotAction.KeepListening
    }

    /**
     * Advances the policy at [nowMs]: [EotAction.Wait], [EotAction.Complete] or the hard cap.
     * Before [listenStart] this returns the full VAD-silence wait without starting a listen.
     * After a [EotAction.Complete] the terminal action repeats without restarting.
     */
    fun tick(nowMs: Long): EotAction {
        gate(nowMs)?.let { return it }
        if (startMs == null) return EotAction.Wait(tunables.vadSilenceMs)
        if (completed) return EotAction.Complete(lastJoined())

        val segmentEnd = segmentEndMs ?: return EotAction.Wait(minOf(tunables.vadSilenceMs, remainingUntilCap(nowMs)))
        val wait = decisionWaitMs ?: waitFor(lastJoined()).also {
            decisionWaitMs = it
            if (firstDecisionMs == null) firstDecisionMs = segmentEnd
        }
        val elapsed = nowMs - segmentEnd
        if (confirmWindowExpired(nowMs)) {
            completed = true
            return EotAction.Complete(lastJoined())
        }
        val window = shortAnswerWindowRemainingMs(nowMs)
        if (elapsed < wait) return EotAction.Wait(minOf(wait - elapsed.toInt(), window, remainingUntilCap(nowMs)))
        completed = true
        return EotAction.Complete(lastJoined())
    }

    /**
     * The short-answer confirm window still available at [nowMs]: the remaining part of
     * [EotTunables.shortAnswerWindowMs] measured from the first speech decision (the segment end
     * that opened the wait). Without a decision, or outside the short-answer profile, the full
     * window is still available and the hard cap applies instead.
     */
    fun remainingConfirmWindowMs(nowMs: Long): Int {
        if (!tunables.shortAnswer) return tunables.shortAnswerWindowMs
        val since = firstDecisionMs ?: return tunables.shortAnswerWindowMs
        return (tunables.shortAnswerWindowMs - (nowMs - since)).coerceAtLeast(0).toInt()
    }

    /** The part of the short-answer confirm window already used at [nowMs]. */
    fun usedConfirmWindowMs(nowMs: Long): Int =
        tunables.shortAnswerWindowMs - remainingConfirmWindowMs(nowMs)

    /** True once the last [tick] returned [EotAction.Complete] (terminal until a new listen). */
    val isComplete: Boolean get() = completed

    private fun shortAnswerWindowRemainingMs(nowMs: Long): Int =
        if (tunables.shortAnswer) remainingConfirmWindowMs(nowMs) else Int.MAX_VALUE

    /** True once the short-answer confirm window has expired. */
    private fun confirmWindowExpired(nowMs: Long): Boolean =
        tunables.shortAnswer && remainingConfirmWindowMs(nowMs) == 0

    /**
     * Cap gate: once [EotTunables.capMs] has elapsed since [listenStart] the listener is capped —
     * every event and [tick] returns [EotAction.Cap] with `LISTEN_CAP` from then on.
     */
    private fun gate(nowMs: Long): EotAction? {
        if (capped) return EotAction.Cap(EotAction.LISTEN_CAP)
        val start = startMs ?: return null
        if (nowMs - start >= tunables.capMs) {
            capped = true
            return EotAction.Cap(EotAction.LISTEN_CAP)
        }
        return null
    }

    private fun lastJoined(): String = finalTexts.joinToString(" ")

    private fun waitFor(text: String): Int {
        val prob = classifier.completeProbability(text).coerceIn(0f, 1f)
        val unfinishedNow = unfinished.looksUnfinished(text)
        return when {
            prob >= COMPLETE_THRESHOLD && !unfinishedNow -> tunables.completeMs
            unfinishedNow || prob < UNFINISHED_THRESHOLD -> tunables.unfinishedMs
            else -> tunables.unsureMs
        }
    }

    private fun remainingUntilCap(nowMs: Long): Int {
        val start = startMs ?: return tunables.capMs
        return (tunables.capMs - (nowMs - start)).coerceAtLeast(0).toInt()
    }

    companion object {
        /** COMPLETE when the classifier is ≥ 0.5. Base design §6.2 line 461. */
        const val COMPLETE_THRESHOLD: Float = 0.5f

        /** UNFINISHED when the classifier is < 0.05. Base design §6.2 line 461. */
        const val UNFINISHED_THRESHOLD: Float = 0.05f
    }
}
