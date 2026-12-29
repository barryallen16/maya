package app.maya.understand.rules.time

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.TierResult
import app.maya.text.NumberWords
import app.maya.understand.rules.RuleTestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** U1–U4 alarm/timer acceptance of base design §11.2. */
class AlarmTimerRulesTest {
    private fun labels(text: String, lang: Lang = Lang.EN): List<LabelledIntent> =
        RuleTestSupport.labels(text, lang)

    @Test
    fun alarmVaiIsAlarmSetWithoutTime() {
        val label = labels("alarm vai").single()
        assertEquals(IntentId.ALARM_SET, label.intent)
        assertFalse("alarm vai must leave TIME out for Missing(TIME)", Slot.TIME in label.spans)
        assertEquals(LabelSource.RULE, label.source)
        assertEquals(1.0f, label.confidence, 0.0f)
    }

    @Test
    fun goodNightIsNotAnAlarm() {
        assertEquals(TierResult.Abstain, RuleTestSupport.result("good night"))
    }

    @Test
    fun alarmVendamIsNegatedCancel() {
        val label = labels("alarm vendam").single()
        assertEquals(IntentId.ALARM_CANCEL, label.intent)
        assertTrue(label.negated)
    }

    @Test
    fun setAnAlarmForSixAmCarriesTimeSpan() {
        val text = "set an alarm for 6 am"
        val label = labels(text).single()
        assertEquals(IntentId.ALARM_SET, label.intent)
        assertEquals("6 am", label.spans.getValue(Slot.TIME).substringOf(text))
    }

    @Test
    fun cancelMySixAmAlarmCarriesTime() {
        val text = "cancel my 6 am alarm"
        val label = labels(text).single()
        assertEquals(IntentId.ALARM_CANCEL, label.intent)
        assertEquals("6 am", label.spans.getValue(Slot.TIME).substringOf(text))
    }

    @Test
    fun snoozeItIsSnooze() {
        assertEquals(IntentId.ALARM_SNOOZE, labels("snooze it").single().intent)
    }

    @Test
    fun cancelTheTimerIsTimerCancel() {
        val label = labels("cancel the timer").single()
        assertEquals(IntentId.TIMER_CANCEL, label.intent)
        assertTrue(label.spans.isEmpty())
    }

    @Test
    fun araManiTimerIsThirtyMinutesFromCoreText() {
        // §4.2: "ara mani" = 30 min via :core:text NumberWords.
        val label = labels("ara mani timer", Lang.TA).single()
        assertEquals(IntentId.TIMER_SET, label.intent)
        assertTrue(Slot.DURATION in label.spans)
        assertEquals(1_800_000L, NumberWords.parseDuration("ara mani")?.ms)
    }

    @Test
    fun tamilTimerDurationSpanIsTheSpokenWords() {
        val text = "பத்து நிமிடம் டைமர் வையு"
        val label = labels(text, Lang.TA).single()
        assertEquals(IntentId.TIMER_SET, label.intent)
        assertEquals("பத்து நிமிடம்", label.spans.getValue(Slot.DURATION).substringOf(text))
    }

    @Test
    fun hindiReminderCarriesReminderText() {
        val text = "dawai ka reminder lagao"
        val label = labels(text, Lang.HI).single()
        assertEquals(IntentId.REMINDER_SET, label.intent)
        assertEquals(ContentMode.VERBATIM, label.contentMode)
        assertEquals(text, label.spans.getValue(Slot.REMINDER_TEXT).substringOf(text))
    }

    @Test
    fun timerCancelKeepsDurationWhenSpoken() {
        val text = "cancel the 5 minute timer"
        val label = labels(text).single()
        assertEquals(IntentId.TIMER_CANCEL, label.intent)
        assertEquals("5 minute", label.spans.getValue(Slot.DURATION).substringOf(text))
    }

    @Test
    fun cancelAnAlarmWithoutAtimeStaysAlarmCancel() {
        val label = labels("cancel my alarm").single()
        assertEquals(IntentId.ALARM_CANCEL, label.intent)
        assertTrue(label.spans.isEmpty())
    }

    @Test
    fun dismissIsDecidedByRingingState() {
        // Dismiss of a ringing alarm only: a non-ringing "stop" is not ALARM_DISMISS.
        val ringing = RuleTestSupport.labelsWith("stop it", RuleTestSupport.ringingState())
        assertEquals(IntentId.ALARM_DISMISS, ringing.single().intent)
        val idle = RuleTestSupport.labelsWith("stop it", RuleTestSupport.state())
        assertTrue(idle.none { it.intent == IntentId.ALARM_DISMISS })
    }

    @Test
    fun snoozeIsDecidedByRingingState() {
        val ringing = RuleTestSupport.labelsWith("snooze it", RuleTestSupport.ringingState())
        assertEquals(IntentId.ALARM_SNOOZE, ringing.single().intent)
    }
}
