package app.maya.contracts

/** AudioSession state machine states. Base design §6.1 (`AudioState`). */
enum class AudioState { IDLE, ARMING, LISTENING, THINKING, SPEAKING, AWAITING_CONFIRM, IN_CALL, IN_VOIP_CALL, RINGING }

/** Acoustic output usage selected by AUD-4. Base design §6.1 (`OutputUsage`). */
enum class OutputUsage { MEDIA, VOICE_COMMUNICATION }

/** Audio route selected by AudioSession leases. Base design §6.1 (`Route`). */
enum class Route { BT_SCO, BLE_HEADSET, PHONE_MIC, WIRED, BT_A2DP_OUT, SPEAKER_OUT, EARPIECE_OUT }

/** Telephony call phase owned by the call-state listener. Base design §6.1 (`CallPhase`), §6.1 AUD-2. */
enum class CallPhase { NONE, RINGING, OFFHOOK, VOIP_CALL }

/** Purpose of a microphone capture lease. Base design §6.1 (`CapturePurpose`). */
enum class CapturePurpose { WAKE, COMMAND, YES_NO, ANSWER, IN_CALL_COMMAND, RINGING_COMMAND }

/** Exclusive microphone capture lease; only the holder releases it and double close is a no-op. Base design §6.1 AUD-1. */
interface CaptureLease : AutoCloseable {
    val purpose: CapturePurpose
    val route: Route
    val readyAtMs: Long

    /** Reads 16 kHz PCM16 with AGC into [buf], returning the number of samples read. Base design §6.1. */
    fun read(buf: ShortArray, ctx: TurnCtx): Int
}

/** Exclusive playback lease; only the holder releases it and double close is a no-op. Base design §6.1 AUD-1. */
interface PlaybackLease : AutoCloseable {
    val route: Route
    val usage: OutputUsage
}

/** Sole owner of audio routes, capture/playback leases and call phase. Base design §6.1 (`AudioSession`). */
interface AudioSession {
    fun state(): AudioState

    /** Acquires a capture lease, returning null when the route is not ready within [scoWaitMs]. Base design §6.1 AUD-3. */
    fun acquireCapture(p: CapturePurpose, ctx: TurnCtx, scoWaitMs: Int = 900): CaptureLease?

    /** Acquires a playback lease with usage chosen by AUD-4. Base design §6.1 AUD-4. */
    fun acquirePlayback(ctx: TurnCtx): PlaybackLease

    /** Hands playback off to a capture lease without re-opening a gap. Base design §6.1 AUD-5. */
    fun handOff(from: PlaybackLease, to: CapturePurpose, ctx: TurnCtx): CaptureLease?

    fun callPhase(): CallPhase

    fun addListener(l: (AudioState) -> Unit)
}

/** Cue tones played by the speaker. Base design §6.2 (`Earcon`). */
enum class Earcon { READY, LISTEN_END, THINKING, ERROR, CONFIRM_TICK }

/** Result of speaking one line. Base design §6.2 (`SpeakResult`). */
sealed interface SpeakResult {
    data object Done : SpeakResult
    data object BargedIn : SpeakResult
    data class Failed(val fellBackToCache: Boolean) : SpeakResult
}

/** Sole owner of speech output. Base design §6.2 (`Speaker`). */
interface Speaker {
    fun say(line: LineSpec, lang: Lang, lease: PlaybackLease, ctx: TurnCtx): SpeakResult
    fun earcon(e: Earcon, lease: PlaybackLease)
    fun precache(lines: List<LineSpec>)
}
