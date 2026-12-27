package app.maya.agent.core

import android.media.AudioManager

enum class CallCommand { ANSWER, DECLINE, END, SPEAKER }

/** What the phone is doing, from the audio mode, which every app may read without a permission. */
enum class CallPhase { IDLE, RINGING, IN_CALL }

/**
 * Voice control of incoming and active calls. While a call rings or runs, a spoken command may
 * only answer, decline, end or switch on the speaker: anything else could be the caller's voice
 * coming through the speaker, so it never reaches the planner or the screen agent.
 */
object CallControl {
    fun phaseOf(audioMode: Int): CallPhase = when (audioMode) {
        AudioManager.MODE_RINGTONE -> CallPhase.RINGING
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_CALL_SCREENING -> CallPhase.IN_CALL
        else -> CallPhase.IDLE
    }

    /** Commands that make sense in [phase]; "end" while ringing means decline. */
    fun resolve(cmd: CallCommand, phase: CallPhase): CallCommand? = when (phase) {
        CallPhase.RINGING -> when (cmd) {
            CallCommand.ANSWER, CallCommand.DECLINE -> cmd
            CallCommand.END -> CallCommand.DECLINE
            CallCommand.SPEAKER -> CallCommand.ANSWER
        }
        CallPhase.IN_CALL -> when (cmd) {
            CallCommand.END, CallCommand.SPEAKER -> cmd
            CallCommand.DECLINE -> CallCommand.END
            CallCommand.ANSWER -> null
        }
        CallPhase.IDLE -> null
    }

    private val SPEAKER = Regex(
        "\\b(speaker|loudspeaker|loud speaker|speakerphone)\\b|ஸ்பீக்கர்|स्पीकर",
        RegexOption.IGNORE_CASE,
    )
    private val DECLINE = Regex(
        "\\b(decline|reject|don'?t answer|do not answer|cut|cut pannu|cut panni|vendam|venam|edukatha|edukkatha|edukadhe|mat uthao|kaat do|kaato)\\b" +
            "|கட் பண்ணு|வேண்டாம்|எடுக்காத",
        RegexOption.IGNORE_CASE,
    )
    private val END = Regex(
        "\\b(end|hang up|hangup|disconnect|stop the call|vachidu|vechidu|vachudu|band karo|rakh do|rakhdo)\\b|வச்சிடு|फोन रखो|बंद करो",
        RegexOption.IGNORE_CASE,
    )
    private val ANSWER = Regex(
        "\\b(answer|pick up|pickup|accept|attend|receive|edu|eduthu|eduthudu|edunga|uthao|utha lo|uthalo)\\b|எடு|அட்டெண்ட்|उठाओ",
        RegexOption.IGNORE_CASE,
    )
    private val CALL_WORD = Regex("\\b(call|phone|kaal|fone)\\b|கால்|போன்|कॉल|फोन", RegexOption.IGNORE_CASE)

    /** Recognises a call command in English, Tanglish, Tamil script or Hindi; null when it is none. */
    fun parse(raw: String): CallCommand? {
        val text = DirectCommands.clean(raw).lowercase().trim()
        if (text.isEmpty() || text.split(Regex("\\s+")).size > MAX_WORDS) return null
        if (SPEAKER.containsMatchIn(text)) return CallCommand.SPEAKER
        // Decline before answer: "edukatha" (don't pick up) starts like "edu" (pick up).
        if (DECLINE.containsMatchIn(text)) return CallCommand.DECLINE
        if (END.containsMatchIn(text) && (CALL_WORD.containsMatchIn(text) || text.split(' ').size <= 2)) return CallCommand.END
        if (ANSWER.containsMatchIn(text)) return CallCommand.ANSWER
        return null
    }

    /**
     * Ids and labels of the in-call buttons. Ids come from the POCO F6 (HyperOS) com.android.incallui
     * package and AOSP/Google Dialer; labels are the content descriptions those apps set.
     */
    private val BUTTON_IDS = mapOf(
        CallCommand.ANSWER to listOf("answer", "answer_call", "incoming_answer", "primary_answer_call", "answer_button", "answer_and_release_button"),
        CallCommand.DECLINE to listOf("reject_call", "incoming_reject", "primary_reject_call", "decline_button", "reject"),
        CallCommand.END to listOf("endCall", "hangup", "hangup_call", "call_hangup", "primary_hang_up", "incall_end_call", "end_call_button"),
        CallCommand.SPEAKER to listOf("speaker", "speakerButton", "speaker_button", "audio_route", "speaker_deco"),
    )
    private val BUTTON_LABELS = mapOf(
        CallCommand.ANSWER to listOf("answer", "accept", "voice", "जवाब दें"),
        CallCommand.DECLINE to listOf("decline", "reject", "अस्वीकार करें"),
        CallCommand.END to listOf("end", "end call", "hang up", "समाप्त", "कट कॉल"),
        CallCommand.SPEAKER to listOf("speaker", "speakerphone", "स्पीकर"),
    )
    val CALL_UI_PACKAGES = setOf(
        "com.android.incallui", "com.xiaomi.incallui", "com.google.android.dialer", "com.android.dialer",
        "com.samsung.android.incallui", "com.android.systemui",
    )

    /** The in-call button for [cmd], matched by view id first, then by exact content description or text. */
    fun isButtonFor(cmd: CallCommand, viewId: String?, label: String?): Boolean {
        val shortId = viewId?.substringAfterLast('/')
        if (shortId != null && shortId in BUTTON_IDS.getValue(cmd)) return true
        val clean = label?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return BUTTON_LABELS.getValue(cmd).any { clean == it.lowercase() }
    }

    /** Index of the call notification action for [cmd] ("Answer"/"Voice", "Decline", "Hang up"), or null. */
    fun pickNotificationAction(cmd: CallCommand, titles: List<String>): Int? {
        val wanted = BUTTON_LABELS.getValue(cmd).map { it.lowercase() }
        return titles.indexOfFirst { it.trim().lowercase() in wanted }.takeIf { it >= 0 }
    }

    /** Spoken prompt when a call command did not fit what the phone is doing. */
    fun hint(phase: CallPhase): String = when (phase) {
        CallPhase.RINGING -> "Call வருது. Answer இல்ல decline?"
        CallPhase.IN_CALL -> "Call-ல இருக்கீங்க. End call இல்ல speaker சொல்லுங்க."
        CallPhase.IDLE -> "இப்போ call எதுவும் இல்ல."
    }

    private const val MAX_WORDS = 6
}
