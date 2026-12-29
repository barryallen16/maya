package app.maya.testkit

import app.maya.contracts.AudioSession
import app.maya.contracts.AudioState
import app.maya.contracts.CallPhase
import app.maya.contracts.CaptureLease
import app.maya.contracts.CapturePurpose
import app.maya.contracts.OutputUsage
import app.maya.contracts.PlaybackLease
import app.maya.contracts.Route
import app.maya.contracts.TurnCtx

/** Scripted capture lease that returns [samplesPerRead] zeros and records closes. */
class FakeCaptureLease(
    override val purpose: CapturePurpose,
    override val route: Route = Route.PHONE_MIC,
    override val readyAtMs: Long = 0L,
    var samplesPerRead: Int = 0,
) : CaptureLease {
    var closeCount = 0
        private set

    override fun read(buf: ShortArray, ctx: TurnCtx): Int {
        val n = minOf(samplesPerRead, buf.size)
        for (i in 0 until n) buf[i] = 0
        return n
    }

    override fun close() {
        closeCount++
    }
}

/** Scripted playback lease recording closes. */
class FakePlaybackLease(
    override val route: Route = Route.BT_A2DP_OUT,
    override val usage: OutputUsage = OutputUsage.MEDIA,
) : PlaybackLease {
    var closeCount = 0
        private set

    override fun close() {
        closeCount++
    }
}

/** Scripted audio session: deterministic routes, leases, call phase and state listeners. */
class FakeAudioSession(
    var currentState: AudioState = AudioState.IDLE,
    var captureAvailable: Boolean = true,
    var playbackRoute: Route = Route.BT_A2DP_OUT,
    var callPhaseValue: CallPhase = CallPhase.NONE,
) : AudioSession {
    val captureLeases = mutableListOf<FakeCaptureLease>()
    val capturePurposes = mutableListOf<CapturePurpose>()
    val playbackLeases = mutableListOf<FakePlaybackLease>()
    val handOffs = mutableListOf<Pair<FakePlaybackLease, CapturePurpose>>()
    val listeners = mutableListOf<(AudioState) -> Unit>()

    override fun state(): AudioState = currentState

    override fun acquireCapture(p: CapturePurpose, ctx: TurnCtx, scoWaitMs: Int): CaptureLease? {
        capturePurposes += p
        if (!captureAvailable) return null
        return FakeCaptureLease(p).also { captureLeases += it }
    }

    override fun acquirePlayback(ctx: TurnCtx): PlaybackLease =
        FakePlaybackLease(route = playbackRoute).also { playbackLeases += it }

    override fun handOff(from: PlaybackLease, to: CapturePurpose, ctx: TurnCtx): CaptureLease? {
        val lease = from as? FakePlaybackLease
        if (lease != null) handOffs += lease to to
        return acquireCapture(to, ctx)
    }

    override fun callPhase(): CallPhase = callPhaseValue

    override fun addListener(l: (AudioState) -> Unit) {
        listeners += l
    }

    fun transition(state: AudioState) {
        currentState = state
        listeners.forEach { it(state) }
    }
}
