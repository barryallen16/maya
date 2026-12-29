package app.maya.understand.eot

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

    fun listenStart(nowMs: Long) {
        startMs = nowMs
        finalTexts.clear()
        segmentEndMs = null
        decisionWaitMs = null
        completed = false
        capped = false
        firstDecisionMs = null
    }

    fun onSpeechStart(nowMs: Long): EotAction {
        gate(nowMs)?.let { return it }
        val resumed = decisionWaitMs != null || completed
        completed = false
        segmentEndMs = null
        decisionWaitMs = null
        startMs = startMs ?: nowMs
        return if (resumed) EotAction.Resumed else EotAction.KeepListening
    }

    fun onSpeechEnd(nowMs: Long, text: String): EotAction {
        gate(nowMs)?.let { return it }
        if (text.isNotBlank()) finalTexts += text
        segmentEndMs = nowMs
        decisionWaitMs = null
        return EotAction.KeepListening
    }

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

    fun remainingConfirmWindowMs(nowMs: Long): Int {
        if (!tunables.shortAnswer) return tunables.shortAnswerWindowMs
        val since = firstDecisionMs ?: return tunables.shortAnswerWindowMs
        return (tunables.shortAnswerWindowMs - (nowMs - since)).coerceAtLeast(0).toInt()
    }

    fun usedConfirmWindowMs(nowMs: Long): Int =
        tunables.shortAnswerWindowMs - remainingConfirmWindowMs(nowMs)

    val isComplete: Boolean get() = completed

    private fun shortAnswerWindowRemainingMs(nowMs: Long): Int =
        if (tunables.shortAnswer) remainingConfirmWindowMs(nowMs) else Int.MAX_VALUE

    private fun confirmWindowExpired(nowMs: Long): Boolean =
        tunables.shortAnswer && remainingConfirmWindowMs(nowMs) == 0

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
        const val COMPLETE_THRESHOLD: Float = 0.5f

        const val UNFINISHED_THRESHOLD: Float = 0.05f
    }
}
