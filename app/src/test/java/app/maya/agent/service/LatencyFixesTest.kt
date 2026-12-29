package app.maya.agent.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatencyFixesTest {

    @Test
    fun silenceStopFloorIsLoweredSafely() {
        assertEquals(950L, LOCAL_SILENCE_STOP_MS)
        assertTrue(LOCAL_SILENCE_STOP_MS > SHORT_SILENCE_STOP_MS)
        assertTrue(LOCAL_SILENCE_STOP_MS < UNFINISHED_SILENCE_STOP_MS)
    }

    @Test
    fun settleReturnsImmediatelyOnDryRunStoppedOrBlankTarget() {
        var slept = 0L
        var polled = 0
        assertTrue(
            settleForPackageWith(
                targetPkg = "com.whatsapp",
                currentPkg = { polled++; "other" },
                dryRun = true,
                sleep = { slept += it },
            ),
        )
        assertTrue(
            settleForPackageWith(
                targetPkg = "com.whatsapp",
                currentPkg = { polled++; "other" },
                isStopped = { true },
                sleep = { slept += it },
            ),
        )
        assertTrue(
            settleForPackageWith(
                targetPkg = null,
                currentPkg = { polled++; "other" },
                sleep = { slept += it },
            ),
        )
        assertTrue(
            settleForPackageWith(
                targetPkg = "   ",
                currentPkg = { polled++; "other" },
                sleep = { slept += it },
            ),
        )
        assertEquals(0L, slept)
        assertEquals(0, polled)
    }

    @Test
    fun settlePollsEvery50MsUntilPackageMatches() {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val sequence = ArrayDeque(listOf("com.android.launcher", "com.android.launcher", "com.whatsapp"))
        val matched = settleForPackageWith(
            targetPkg = "com.whatsapp",
            currentPkg = { sequence.removeFirstOrNull() },
            timeoutMs = PLAN_SETTLE_MS,
            sleep = {
                sleeps += it
                now += it
            },
            clockMs = { now },
        )
        assertTrue(matched)
        assertEquals(listOf(SETTLE_POLL_MS, SETTLE_POLL_MS), sleeps)
    }

    @Test
    fun settleReturnsFalseOnTimeout() {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val matched = settleForPackageWith(
            targetPkg = "com.whatsapp",
            currentPkg = { "com.android.launcher" },
            timeoutMs = 120L,
            sleep = {
                sleeps += it
                now += it
            },
            clockMs = { now },
        )
        assertFalse(matched)
        assertEquals(listOf(50L, 50L, 20L), sleeps)
    }
}
