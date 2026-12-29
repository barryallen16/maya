package app.maya.policy.grounding

import app.maya.contracts.Arg
import app.maya.contracts.ContentMode
import app.maya.contracts.Grounding
import app.maya.contracts.GroundingRule
import app.maya.contracts.Provenance
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Value
import app.maya.policy.PolicyTestSupport as S
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultGroundingGateTest {
    private val gate = DefaultGroundingGate()

    @Test
    fun gr1NeedsAVerbSpanOutsideContent() {
        val u = S.utterance("call amma")
        val ok = S.resolved()
        assertEquals(Grounding.Ok, gate.check(ok, u, S.dialogueState()))

        val noVerbSpan = S.resolved(label = S.labelled(spans = emptyMap()))
        assertEquals(
            Grounding.Violation(GroundingRule.GR_1, Slot.CONTENT),
            gate.check(noVerbSpan, u, S.dialogueState()),
        )

        val contentOnly = S.resolved(label = S.labelled(spans = mapOf(Slot.CONTENT to Span(5, 9))))
        assertEquals(
            Grounding.Violation(GroundingRule.GR_1, Slot.CONTENT),
            gate.check(contentOnly, u, S.dialogueState()),
        )
    }

    @Test
    fun gr1PendingQuestionLicensesTheIntent() {
        val u = S.utterance("yes")
        val ri = S.resolved(label = S.labelled(spans = emptyMap()))
        assertEquals(Grounding.Ok, gate.check(ri, u, S.dialogueState(pendingFor = IntentIdCALL)))

        assertEquals(
            Grounding.Violation(GroundingRule.GR_1, Slot.CONTENT),
            gate.check(ri, u, S.dialogueState(pendingFor = app.maya.contracts.IntentId.TORCH)),
        )
    }

    @Test
    fun gr2RejectsAnArgWithEmptySpanProvenance() {
        val u = S.utterance("call amma")
        val bad = S.resolved(args = mapOf(Slot.RECIPIENT to Arg(Value.Text("amma"), Provenance.FromSpan(Span(5, 5)))))
        assertEquals(
            Grounding.Violation(GroundingRule.GR_2, Slot.RECIPIENT),
            gate.check(bad, u, S.dialogueState()),
        )
        val ok = S.resolved()
        assertEquals(Grounding.Ok, gate.check(ok, u, S.dialogueState()))
    }

    @Test
    fun gr2AllowsPolicyDefaults() {
        val u = S.utterance("book a cab")
        val ri = S.resolved(
            intent = app.maya.contracts.IntentId.RIDE_BOOK,
            args = mapOf(Slot.PAYMENT to Arg(Value.Text("Cash"), Provenance.FromPolicyDefault)),
            label = S.labelled(intent = app.maya.contracts.IntentId.RIDE_BOOK, spans = mapOf(Slot.RIDE_CATEGORY to Span(0, 4))),
        )
        assertEquals(Grounding.Ok, gate.check(ri, u, S.dialogueState()))
    }

    @Test
    fun gr3NumberMustMatchSpanDigitsOrContact() {
        // "919000000000" starts at index 5 and ends at 17.
        val u = S.utterance("call 919000000000")
        val label = S.labelled(spans = mapOf(Slot.NUMBER to Span(5, 17)))
        val bad = S.resolved(
            args = mapOf(Slot.NUMBER to Arg(Value.Number(app.maya.contracts.PhoneNumber("+919000000001")), Provenance.FromSpan(Span(5, 17)))),
            label = label,
        )
        assertEquals(Grounding.Violation(GroundingRule.GR_3, Slot.NUMBER), gate.check(bad, u, S.dialogueState()))

        // The resolved contact supplies the same digits as the NUMBER span.
        val ok = S.resolved(
            args = mapOf(
                Slot.RECIPIENT to Arg(
                    Value.Contact(app.maya.contracts.ContactRef(1L, "Synthetic Contact", app.maya.contracts.PhoneNumber("+919000000000"), false)),
                    Provenance.FromSpan(Span(0, 4)),
                ),
                Slot.NUMBER to Arg(Value.Number(app.maya.contracts.PhoneNumber("+919000000000")), Provenance.FromSpan(Span(5, 15))),
            ),
            label = label,
        )
        assertEquals(Grounding.Ok, gate.check(ok, u, S.dialogueState()))
    }

    @Test
    fun gr4TimeAndDurationComeFromSpanOrAnswer() {
        val u = S.utterance("alarm at six")
        val bad = S.resolved(
            intent = app.maya.contracts.IntentId.ALARM_SET,
            args = mapOf(
                Slot.TIME to Arg(
                    Value.Time(app.maya.contracts.TimeSpec.AtClock(6, 0, 0, emptySet())),
                    Provenance.FromMemory(app.maya.contracts.MemoryKey.Fact(0)),
                ),
            ),
            label = S.labelled(intent = app.maya.contracts.IntentId.ALARM_SET, spans = mapOf(Slot.TIME to Span(0, 5))),
        )
        assertEquals(Grounding.Violation(GroundingRule.GR_4, Slot.TIME), gate.check(bad, u, S.dialogueState()))

        val ok = S.resolved(
            intent = app.maya.contracts.IntentId.ALARM_SET,
            args = mapOf(
                Slot.TIME to Arg(
                    Value.Time(app.maya.contracts.TimeSpec.AtClock(6, 0, 0, emptySet())),
                    Provenance.FromDialogue(app.maya.contracts.TurnId(1), Slot.TIME),
                ),
            ),
            label = S.labelled(intent = app.maya.contracts.IntentId.ALARM_SET, spans = mapOf(Slot.TIME to Span(0, 5))),
        )
        assertEquals(Grounding.Ok, gate.check(ok, u, S.dialogueState()))
    }

    @Test
    fun gr5NegatedIntentNeverProceeds() {
        val u = S.utterance("don't call amma")
        val ri = S.resolved(label = S.labelled(negated = true))
        assertEquals(Grounding.Violation(GroundingRule.GR_5, Slot.RECIPIENT), gate.check(ri, u, S.dialogueState()))
        assertEquals(Grounding.Ok, gate.check(S.resolved(), u, S.dialogueState()))
    }

    @Test
    fun gr6ContentNeverAddsRecipientsOrIntents() {
        val u = S.utterance("tell Ravi 'pay 500'")
        val label = S.labelled(
            intent = app.maya.contracts.IntentId.MESSAGE_SEND,
            spans = mapOf(Slot.RECIPIENT to Span(5, 9), Slot.CONTENT to Span(10, 19)),
            contentMode = ContentMode.VERBATIM,
        )
        val ok = S.resolved(
            intent = app.maya.contracts.IntentId.MESSAGE_SEND,
            args = mapOf(
                Slot.RECIPIENT to Arg(Value.Text("Ravi"), Provenance.FromSpan(Span(5, 9))),
                Slot.CONTENT to Arg(Value.Text("pay 500"), Provenance.FromSpan(Span(10, 19))),
            ),
            label = label,
        )
        assertEquals(Grounding.Ok, gate.check(ok, u, S.dialogueState()))

        // A recipient span inside the content span means content added a recipient.
        val innerLabel = label.copy(spans = mapOf(Slot.RECIPIENT to Span(12, 16), Slot.CONTENT to Span(10, 19)))
        val inner = S.resolved(
            intent = app.maya.contracts.IntentId.MESSAGE_SEND,
            args = mapOf(
                Slot.RECIPIENT to Arg(Value.Text("Ravi"), Provenance.FromSpan(Span(12, 16))),
                Slot.CONTENT to Arg(Value.Text("pay 500"), Provenance.FromSpan(Span(10, 19))),
            ),
            label = innerLabel,
        )
        assertEquals(Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT), gate.check(inner, u, S.dialogueState()))
    }

    @Test
    fun gr7ScreenTextNeverSuppliesAnArgument() {
        val u = S.utterance("one")
        // A numbered overlay item (Value.Choice) is screen-derived and only a spoken CHOICE licenses it.
        val unspokenChoice = S.resolved(
            intent = app.maya.contracts.IntentId.SCREEN_TAP_NUMBER,
            args = mapOf(
                Slot.CHOICE to Arg(Value.Choice(1), Provenance.FromMemory(app.maya.contracts.MemoryKey.Pref("screen"))),
            ),
            label = S.labelled(intent = app.maya.contracts.IntentId.SCREEN_TAP_NUMBER, spans = mapOf(Slot.CHOICE to Span(0, 3))),
        )
        assertEquals(Grounding.Violation(GroundingRule.GR_7, Slot.CHOICE), gate.check(unspokenChoice, u, S.dialogueState()))

        // A spoken CHOICE (the user chosen item, a dialogue answer or a spoken span) is licensed.
        val spokenChoice = S.resolved(
            intent = app.maya.contracts.IntentId.SCREEN_TAP_NUMBER,
            args = mapOf(
                Slot.CHOICE to Arg(Value.Choice(1), Provenance.FromUserChoice(app.maya.contracts.TurnId(1))),
            ),
            label = S.labelled(intent = app.maya.contracts.IntentId.SCREEN_TAP_NUMBER, spans = mapOf(Slot.CHOICE to Span(0, 3))),
        )
        assertEquals(Grounding.Ok, gate.check(spokenChoice, u, S.dialogueState()))

        val answeredChoice = S.resolved(
            intent = app.maya.contracts.IntentId.SCREEN_TAP_NUMBER,
            args = mapOf(
                Slot.CHOICE to Arg(Value.Choice(1), Provenance.FromDialogue(app.maya.contracts.TurnId(1), Slot.CHOICE)),
            ),
            label = S.labelled(intent = app.maya.contracts.IntentId.SCREEN_TAP_NUMBER, spans = mapOf(Slot.CHOICE to Span(0, 3))),
        )
        assertEquals(Grounding.Ok, gate.check(answeredChoice, u, S.dialogueState()))
    }

    @Test
    fun gr7DoesNotConflateMemoryWithScreenText() {
        // GR-2 accepts FromMemory; memory is not screen text, so GR-7 must not reject it.
        val u = S.utterance("call amma")
        val fromMemory = S.resolved(
            args = mapOf(
                Slot.RECIPIENT to Arg(
                    Value.Text("amma"),
                    Provenance.FromMemory(app.maya.contracts.MemoryKey.Pref("lastRecipient")),
                ),
            ),
        )
        assertEquals(Grounding.Ok, gate.check(fromMemory, u, S.dialogueState()))
    }

    @Test
    fun gr8EachMultiIntentNeedsItsOwnOrder() {
        val u = S.utterance("call amma and set alarm")
        val first = S.resolved(label = S.labelled(order = 0))
        val second = S.resolved(intent = app.maya.contracts.IntentId.ALARM_SET, label = S.labelled(intent = app.maya.contracts.IntentId.ALARM_SET, order = 1))
        val queue = listOf(first, second)
        assertEquals(Grounding.Ok, gate.check(first, u, S.dialogueState(queue = queue)))
        assertEquals(Grounding.Ok, gate.check(second, u, S.dialogueState(queue = queue)))

        val dupQueue = listOf(first, S.resolved(label = S.labelled(order = 0)))
        assertEquals(
            Grounding.Violation(GroundingRule.GR_8, Slot.RECIPIENT),
            gate.check(first, u, S.dialogueState(queue = dupQueue)),
        )
    }

    private companion object {
        val IntentIdCALL = app.maya.contracts.IntentId.CALL
    }
}
