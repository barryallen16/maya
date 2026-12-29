package app.maya.agent.core

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControlTest {
    @Test
    fun phaseComesFromTheAudioMode() {
        assertEquals(CallPhase.RINGING, CallControl.phaseOf(AudioManager.MODE_RINGTONE))
        assertEquals(CallPhase.IN_CALL, CallControl.phaseOf(AudioManager.MODE_IN_CALL))
        assertEquals(CallPhase.IN_CALL, CallControl.phaseOf(AudioManager.MODE_IN_COMMUNICATION))
        assertEquals(CallPhase.IDLE, CallControl.phaseOf(AudioManager.MODE_IN_COMMUNICATION, ownScoActive = true))
        assertEquals(CallPhase.IN_CALL, CallControl.phaseOf(AudioManager.MODE_IN_CALL, ownScoActive = true))
        assertEquals(CallPhase.RINGING, CallControl.phaseOf(AudioManager.MODE_RINGTONE, ownScoActive = true))
        assertEquals(CallPhase.IDLE, CallControl.phaseOf(AudioManager.MODE_NORMAL))
    }

    @Test
    fun parsesCallCommandsInEnglishTanglishTamilAndHindi() {
        assertEquals(CallCommand.ANSWER, CallControl.parse("Hey Maya, answer the call"))
        assertEquals(CallCommand.ANSWER, CallControl.parse("call edu"))
        assertEquals(CallCommand.ANSWER, CallControl.parse("phone uthao"))
        assertEquals(CallCommand.DECLINE, CallControl.parse("call cut pannu"))
        assertEquals(CallCommand.DECLINE, CallControl.parse("edukatha"))
        assertEquals(CallCommand.DECLINE, CallControl.parse("reject"))
        assertEquals(CallCommand.END, CallControl.parse("end call"))
        assertEquals(CallCommand.END, CallControl.parse("phone vachidu"))
        assertEquals(CallCommand.END, CallControl.parse("hang up"))
        assertEquals(CallCommand.SPEAKER, CallControl.parse("speaker podu"))
        assertEquals(CallCommand.ANSWER, CallControl.parse("கால் எடு"))
    }

    @Test
    fun ordinaryCommandsAreNotCallCommands() {
        assertNull(CallControl.parse("Vikram-kku message pannu naan late-aa varen"))
        assertNull(CallControl.parse("alarm vai"))
        assertNull(CallControl.parse("play the next song"))
        assertNull(CallControl.parse("send a message to Amma saying I will answer the call later today"))
    }

    @Test
    fun commandsFollowWhatThePhoneIsDoing() {
        assertEquals(CallCommand.DECLINE, CallControl.resolve(CallCommand.END, CallPhase.RINGING))
        assertEquals(CallCommand.ANSWER, CallControl.resolve(CallCommand.ANSWER, CallPhase.RINGING))
        assertEquals(CallCommand.END, CallControl.resolve(CallCommand.DECLINE, CallPhase.IN_CALL))
        assertNull(CallControl.resolve(CallCommand.ANSWER, CallPhase.IN_CALL))
        assertNull(CallControl.resolve(CallCommand.END, CallPhase.IDLE))
    }

    @Test
    fun findsInCallButtonsByViewIdOrLabel() {
        assertTrue(CallControl.isButtonFor(CallCommand.ANSWER, "com.android.incallui:id/answer_call", null))
        assertTrue(CallControl.isButtonFor(CallCommand.DECLINE, "com.android.incallui:id/incoming_reject", null))
        assertTrue(CallControl.isButtonFor(CallCommand.END, "com.android.incallui:id/endCall", null))
        assertTrue(CallControl.isButtonFor(CallCommand.END, null, "End"))
        assertTrue(CallControl.isButtonFor(CallCommand.DECLINE, null, "Decline"))
        assertFalse(CallControl.isButtonFor(CallCommand.ANSWER, "com.android.incallui:id/reject_call", "Decline"))
        assertFalse(CallControl.isButtonFor(CallCommand.END, null, "Send message"))
    }

    @Test
    fun picksTheCallNotificationAction() {
        assertEquals(1, CallControl.pickNotificationAction(CallCommand.ANSWER, listOf("Decline", "Answer")))
        assertEquals(0, CallControl.pickNotificationAction(CallCommand.END, listOf("Hang up", "Speaker")))
        assertEquals(1, CallControl.pickNotificationAction(CallCommand.SPEAKER, listOf("Hang up", "Speaker")))
        assertNull(CallControl.pickNotificationAction(CallCommand.ANSWER, listOf("Hang up")))
    }
}
