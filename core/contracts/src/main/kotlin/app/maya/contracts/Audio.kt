package app.maya.contracts

enum class AudioState { IDLE, ARMING, LISTENING, THINKING, SPEAKING, AWAITING_CONFIRM, IN_CALL, IN_VOIP_CALL, RINGING }

enum class OutputUsage { MEDIA, VOICE_COMMUNICATION }

enum class Route { BT_SCO, BLE_HEADSET, PHONE_MIC, WIRED, BT_A2DP_OUT, SPEAKER_OUT, EARPIECE_OUT }

enum class CallPhase { NONE, RINGING, OFFHOOK, VOIP_CALL }

enum class CapturePurpose { WAKE, COMMAND, YES_NO, ANSWER, IN_CALL_COMMAND, RINGING_COMMAND }

interface CaptureLease : AutoCloseable {
    val purpose: CapturePurpose
    val route: Route
    val readyAtMs: Long

    fun read(buf: ShortArray, ctx: TurnCtx): Int
}

interface PlaybackLease : AutoCloseable {
    val route: Route
    val usage: OutputUsage
}

interface AudioSession {
    fun state(): AudioState

    fun acquireCapture(p: CapturePurpose, ctx: TurnCtx, scoWaitMs: Int = 900): CaptureLease?

    fun acquirePlayback(ctx: TurnCtx): PlaybackLease

    fun handOff(from: PlaybackLease, to: CapturePurpose, ctx: TurnCtx): CaptureLease?

    fun callPhase(): CallPhase

    fun addListener(l: (AudioState) -> Unit)
}

enum class Earcon { READY, LISTEN_END, THINKING, ERROR, CONFIRM_TICK }

sealed interface SpeakResult {
    data object Done : SpeakResult
    data object BargedIn : SpeakResult
    data class Failed(val fellBackToCache: Boolean) : SpeakResult
}

interface Speaker {
    fun say(line: LineSpec, lang: Lang, lease: PlaybackLease, ctx: TurnCtx): SpeakResult
    fun earcon(e: Earcon, lease: PlaybackLease)
    fun precache(lines: List<LineSpec>)
}
