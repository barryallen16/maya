package app.maya.understand.eot

import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-timestamp tests for [EotPolicy].
 *
 * Timeline: `onSpeechEnd(t)` is VAD `speech_end` (after ≥ [EotTunables.vadSilenceMs] of silence);
 * the classifier wait starts at [t] and [EotPolicy.tick] answers [EotAction.Wait] until [t] + wait.
 * The EOT replay acceptance (median ≤ 1.0 s, 0/13 hesitation cuts) is `blocked:K0.8`: the reference
 * transcripts and weights are not in the repo yet.
 */
class EotPolicyTest {
    private fun waitMs(action: EotAction): Int =
        (action as? EotAction.Wait)?.waitMs ?: throw AssertionError("expected Wait, was $action")

    private fun policy(
        prob: Float = 0f,
        looksUnfinished: Boolean = false,
        tunables: EotTunables = EotTunables.DEFAULT,
    ) = EotPolicy(
        classifier = EotClassifier { prob },
        unfinished = UnfinishedDetector { looksUnfinished },
        tunables = tunables,
    )

    @Test
    fun vadSilenceEndsSpeechAtSpeechEndEventAfter300ms() {
        // The caller drives VAD: speech_end arrives once 300 ms of silence has been observed.
        val p = policy(prob = 1f)
        p.listenStart(0)
        assertEquals(EotAction.KeepListening, p.onSpeechStart(100))
        assertEquals(300, waitMs(p.tick(400)))
        assertEquals(EotAction.KeepListening, p.onSpeechEnd(1_300, "open maps"))
        assertEquals(600, waitMs(p.tick(1_300)))
        assertEquals(599, waitMs(p.tick(1_301)))
        assertEquals(EotAction.Complete("open maps"), p.tick(1_900))
    }

    @Test
    fun completePathAtProbabilityBoundary() {
        val p = policy(prob = 0.5f)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "send it")
        assertEquals(600, waitMs(p.tick(1_300)))
        assertEquals(1, waitMs(p.tick(1_899)))
        assertEquals(EotAction.Complete("send it"), p.tick(1_900))
    }

    @Test
    fun completeWaitFollowsTunablesNotHardcoded() {
        val p = policy(prob = 1f, tunables = EotTunables(completeMs = 1_000))
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "call amma")
        assertEquals(1_000, waitMs(p.tick(1_300)))
        assertEquals(1, waitMs(p.tick(2_299)))
        assertEquals(EotAction.Complete("call amma"), p.tick(2_300))
    }

    @Test
    fun unfinishedWaitIs2200ms() {
        val p = policy(prob = 0.9f, looksUnfinished = true)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "call amma")
        assertEquals(2_200, waitMs(p.tick(1_300)))
        assertEquals(1, waitMs(p.tick(3_499)))
        assertEquals(EotAction.Complete("call amma"), p.tick(3_500))
    }

    @Test
    fun lowProbabilityIsUnfinished() {
        val p = policy(prob = 0.049f)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "amma")
        assertEquals(2_200, waitMs(p.tick(1_300)))
        assertEquals(EotAction.Complete("amma"), p.tick(3_500))
    }

    @Test
    fun probabilityExactly005IsUnsure() {
        val p = policy(prob = 0.05f)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "amma")
        assertEquals(1_000, waitMs(p.tick(1_300)))
        assertEquals(EotAction.Complete("amma"), p.tick(2_300))
    }

    @Test
    fun unsureWaitIs1000ms() {
        val p = policy(prob = 0.3f)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "amma")
        assertEquals(1_000, waitMs(p.tick(1_300)))
        assertEquals(1, waitMs(p.tick(2_299)))
        assertEquals(EotAction.Complete("amma"), p.tick(2_300))
    }

    @Test
    fun resumedSpeechAccumulatesTextAndNeverCutsToIdle() {
        val p = policy(prob = 1f)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "send it to")
        assertEquals(600, waitMs(p.tick(1_300)))
        assertEquals(EotAction.Resumed, p.onSpeechStart(1_500))
        assertEquals(EotAction.KeepListening, p.onSpeechEnd(2_000, "amma"))
        assertEquals(600, waitMs(p.tick(2_000)))
        assertEquals(EotAction.Complete("send it to amma"), p.tick(2_600))
    }

    @Test
    fun speechEndWithoutTextKeepsListeningAndNeverCutsSilently() {
        val p = policy(prob = 0f, looksUnfinished = false)
        p.listenStart(0)
        p.onSpeechStart(0)
        assertEquals(EotAction.KeepListening, p.onSpeechEnd(1_300, ""))
        assertEquals(2_200, waitMs(p.tick(1_300)))
        assertEquals(EotAction.Complete(""), p.tick(3_500))
    }

    @Test
    fun hardCapAt15sEmitsListenCapNeverSilent() {
        val p = policy(prob = 0.95f, looksUnfinished = true)
        p.listenStart(0)
        assertEquals(EotAction.KeepListening, p.onSpeechStart(0))
        assertEquals(EotAction.Cap(EotAction.LISTEN_CAP), p.tick(15_000))
        assertEquals(LineSpec(PhraseId("LISTEN_CAP")), EotAction.LISTEN_CAP)
        assertEquals(EotAction.Cap(EotAction.LISTEN_CAP), p.onSpeechStart(16_000))
    }

    @Test
    fun shortAnswerProfileCompleteAfter300msInside4sWindow() {
        val tunables = EotTunables.DEFAULT.shortAnswer()
        assertTrue(tunables.shortAnswer)
        assertEquals(300, tunables.completeMs)
        assertEquals(4_000, tunables.shortAnswerWindowMs)
        val p = policy(prob = 1f, tunables = tunables)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "yes")
        assertEquals(300, waitMs(p.tick(1_300)))
        assertEquals(1, waitMs(p.tick(1_599)))
        assertEquals(EotAction.Complete("yes"), p.tick(1_600))
    }

    @Test
    fun shortAnswerWindowSurfacesRemainingAndUsedAndExpiresToComplete() {
        // UNSURE (classifier 0.3) waits 1 s, so the 4 s window is what finally expires.
        val p = policy(prob = 0.3f, tunables = EotTunables.DEFAULT.shortAnswer())
        p.listenStart(0)
        assertEquals(4_000, p.remainingConfirmWindowMs(0))
        assertEquals(0, p.usedConfirmWindowMs(0))
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "yes")
        // The window opens on the speech decision: 4 s from t = 1_300.
        assertEquals(1_000, waitMs(p.tick(1_300)))
        assertEquals(3_700, p.remainingConfirmWindowMs(1_600))
        assertEquals(300, p.usedConfirmWindowMs(1_600))
        // The 1 s UNSURE wait would complete at 2_300; expiry must take the same documented action
        // when the window ends first.
        val q = policy(prob = 0.3f, tunables = EotTunables.DEFAULT.shortAnswer())
        q.listenStart(0)
        q.onSpeechStart(0)
        q.onSpeechEnd(1_300, "yes")
        assertEquals(1_000, waitMs(q.tick(1_300)))
        assertEquals(0, q.remainingConfirmWindowMs(5_300))
        assertEquals(4_000, q.usedConfirmWindowMs(5_300))
        assertEquals(EotAction.Complete("yes"), q.tick(5_300))
        assertTrue(q.isComplete)
    }

    @Test
    fun capIsEnforcedOnEventTransitionsNotOnlyTick() {
        val p = policy(prob = 0.95f, looksUnfinished = true)
        p.listenStart(0)
        assertEquals(EotAction.KeepListening, p.onSpeechStart(0))
        assertEquals(EotAction.Cap(EotAction.LISTEN_CAP), p.onSpeechStart(15_000))
        val q = policy(prob = 0.95f, looksUnfinished = true)
        q.listenStart(0)
        assertEquals(EotAction.Cap(EotAction.LISTEN_CAP), q.onSpeechEnd(15_000, "late"))
    }

    @Test
    fun tickAfterCompleteRepeatsTerminalActionWithoutRestarting() {
        val p = policy(prob = 1f)
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "open maps")
        assertEquals(EotAction.Complete("open maps"), p.tick(1_900))
        assertTrue(p.isComplete)
        // Further ticks keep the terminal action instead of re-entering the wait.
        assertEquals(EotAction.Complete("open maps"), p.tick(2_500))
        assertEquals(EotAction.Complete("open maps"), p.tick(3_000))
        // Only a new speech start resumes.
        assertEquals(EotAction.Resumed, p.onSpeechStart(3_100))
    }

    @Test
    fun tickBeforeListenStartReturnsTheVadSilenceWaitAndStartsNothing() {
        val p = policy(prob = 1f)
        assertEquals(EotAction.Wait(300), p.tick(0))
        assertEquals(EotAction.Wait(300), p.tick(1_000))
        assertEquals(EotAction.Wait(300), p.tick(20_000))
        assertFalse(p.isComplete)
    }

    @Test
    fun tunablesRejectOutOfRangeValues() {
        val cases: List<Pair<String, () -> EotTunables>> = listOf(
            "too small complete" to { EotTunables(completeMs = 599) },
            "too large complete" to { EotTunables(completeMs = 1_001) },
            "too small unsure" to { EotTunables(unsureMs = 999) },
            "too large unsure" to { EotTunables(unsureMs = 2_001) },
            "too small unfinished" to { EotTunables(unfinishedMs = 2_199) },
            "too large unfinished" to { EotTunables(unfinishedMs = 3_001) },
            "non positive vad" to { EotTunables(vadSilenceMs = 0) },
            "non positive cap" to { EotTunables(capMs = 0) },
            "short answer complete outside its range" to { EotTunables(shortAnswerCompleteMs = 100) },
            "short answer window outside its range" to { EotTunables(shortAnswerWindowMs = 9_000) },
        )
        for ((name, make) in cases) {
            try {
                make()
                throw AssertionError("expected rejection for $name")
            } catch (e: IllegalArgumentException) {
                assertFalse(e.message.isNullOrBlank())
            }
        }
        assertEquals(600, EotTunables.DEFAULT.completeMs)
        assertEquals(1_000, EotTunables.DEFAULT.unsureMs)
        assertEquals(2_200, EotTunables.DEFAULT.unfinishedMs)
        assertEquals(300, EotTunables.DEFAULT.vadSilenceMs)
        assertEquals(15_000, EotTunables.DEFAULT.capMs)
    }

    @Test
    fun unwiredSeamsFallBackToUnfinished() {
        val p = EotPolicy()
        p.listenStart(0)
        p.onSpeechStart(0)
        p.onSpeechEnd(1_300, "hello")
        assertEquals(2_200, waitMs(p.tick(1_300)))
        assertTrue(p.tick(3_500) is EotAction.Complete)
    }
}
