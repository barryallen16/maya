package app.maya.agent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaHandoffTest {
    @Test
    fun quickMediaPlaybackActionsAreSilenced() {
        assertTrue(MediaHandoff.isPlaybackMediaAction(QuickCommand.Media("play")))
        assertTrue(MediaHandoff.isPlaybackMediaAction(QuickCommand.Media("next")))
        assertTrue(MediaHandoff.isPlaybackMediaAction(QuickCommand.Media("previous")))
        assertTrue(MediaHandoff.isPlaybackMediaAction(QuickCommand.Media(" PLAY ")))

        assertFalse(MediaHandoff.isPlaybackMediaAction(QuickCommand.Media("pause")))
        assertFalse(MediaHandoff.isPlaybackMediaAction(QuickCommand.Media("stop")))
        assertFalse(MediaHandoff.isPlaybackMediaAction(QuickCommand.Torch(true)))
        assertFalse(MediaHandoff.isPlaybackMediaAction(null))
    }

    @Test
    fun quickPlaybackSummariesAreSilencedOnlyWhenDone() {
        for (summary in listOf(
            "Play பண்றேன்.",
            "அடுத்த பாட்டு.",
            "முந்தைய பாட்டு.",
            "Playing.",
            "Next song.",
            "Previous song.",
            "Play कर रहे हैं।",
            "अगला गाना।",
            "पिछला गाना।",
        )) {
            assertTrue(summary, MediaHandoff.shouldSilenceOutcome("quick", "done", summary))
        }

        for (summary in listOf(
            "Pause பண்ணிட்டேன்.",
            "நிறுத்திட்டேன்.",
            "Paused.",
            "Stopped.",
            "Pause कर दिया।",
            "रोक दिया।",
            "Opened YouTube",
            "Volume கூட்டிட்டேன்.",
            "Torch on பண்ணிட்டேன்.",
            "Done",
        )) {
            assertFalse(summary, MediaHandoff.shouldSilenceOutcome("quick", "done", summary))
        }
    }

    @Test
    fun postTapAndYouTubePlaybackCompletionsAreSilenced() {
        assertTrue(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playing"))
        assertTrue(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playing."))
        assertTrue(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playing!"))
        assertTrue(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playing Ilaiyaraaja Hits"))
        assertTrue(MediaHandoff.shouldSilenceOutcome("agent", "done", "Now playing Believer"))
        assertTrue(MediaHandoff.shouldSilenceOutcome("plan", "done", "Playing"))
        assertTrue(MediaHandoff.shouldSilenceOutcome("plan", "done", "Playing Vennila Chandana"))
    }

    @Test
    fun nonDoneErrorsAsksAndQuestionsKeepSpeaking() {
        for (status in listOf("not_verified", "ask", "needs_input", "stopped", "denied", "not_found", "max_steps", "execute_failed", "offline", "api_error")) {
            assertFalse(status, MediaHandoff.shouldSilenceOutcome("agent", status, "Playing"))
            assertFalse(status, MediaHandoff.shouldSilenceOutcome("quick", status, "Play பண்றேன்."))
        }
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playback did not start"))
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "Play ஆகல, திரும்ப சொல்லுங்க."))
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playing?"))
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "Playing Believer?"))
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", ""))
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "   "))
    }

    @Test
    fun nonMediaPathsKeepSpeaking() {
        for (path in listOf("flow", "facts", "direct", "safety", "locked", "task")) {
            assertFalse(path, MediaHandoff.shouldSilenceOutcome(path, "done", "Playing"))
            assertFalse(path, MediaHandoff.shouldSilenceOutcome(path, "done", "Play பண்றேன்."))
        }
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "Message sent"))
        assertFalse(MediaHandoff.shouldSilenceOutcome("plan", "done", "Opened Spotify"))
        assertFalse(MediaHandoff.shouldSilenceOutcome("agent", "done", "Photo taken"))
    }
}
