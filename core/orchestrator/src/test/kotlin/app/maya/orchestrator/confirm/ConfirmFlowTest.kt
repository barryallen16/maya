package app.maya.orchestrator.confirm

import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContentMode
import app.maya.contracts.Decision
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId
import app.maya.contracts.RefuseReason
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx
import app.maya.contracts.Utterance
import app.maya.dialogue.DialogueLines
import app.maya.orchestrator.CallLog
import app.maya.orchestrator.FakeClock
import app.maya.orchestrator.RecordingOverlay
import app.maya.orchestrator.ScriptedConfirm
import app.maya.orchestrator.TestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** ConfirmFlow §6.3: card before prompt → handOff → yes/no grammar; hidden at end of every path. */
class ConfirmFlowTest {
    private val log = CallLog()
    private val overlay = RecordingOverlay(log)
    private val confirm = ScriptedConfirm(log = log)
    private val clock = FakeClock()
    private val ctx = TestSupport.ctx(clock = clock)

    private val label = LabelledIntent(
        intent = IntentId.CALL, negated = false, spans = emptyMap(), contentMode = ContentMode.NONE,
        rephrase = null, namedEntities = emptyMap(), source = LabelSource.RULE, confidence = 1f, order = 0,
    )
    private val ri = ResolvedIntent(IntentId.CALL, emptyMap(), label, false)
    private val card = ConfirmCard(
        appName = "WhatsApp",
        channel = app.maya.contracts.MessageChannel.WHATSAPP,
        recipient = "Ravi Kumar Office",
        content = "saapadu ready",
        items = listOf("curd rice", "dosa"),
        total = LineArg.Money(12000),
        payment = null,
    )
    private val spec = ConfirmSpec(
        line = LineSpec(PhraseId("POLICY_CONFIRM_GENERIC"), mapOf("Name" to LineArg.Name("Ravi"))),
        card = card,
        perTarget = true,
        readBack = listOf(app.maya.contracts.Slot.CONTENT),
        windowMs = 8000,
    )

    private val refusalLine = LineSpec(PhraseId("POLICY_REFUSE_NOT_A_CAPABILITY"))

    private fun flow(
        sos: (ResolvedIntent) -> Boolean = { false },
        redecide: (Utterance, DialogueState, TurnCtx) -> Decision = { _, _, _ ->
            Decision.Refuse(RefuseReason.NOT_A_CAPABILITY, refusalLine)
        },
    ) = ConfirmFlow(overlay, confirm, sos, redecide)

    // Card before prompt, then handOff, then listen; hidden at turn end.
    @Test
    fun cardBeforePromptThenHandOffThenListen() {
        confirm.results.add(ConfirmResult.Yes)
        val out = flow().confirm(ri, spec, TestSupport.dialogueState(), ctx)
        assertTrue(out is ConfirmOutcome.Approved)
        val seq = log.entries.filter { it != "pill" }
        assertEquals("showCard", seq[0])
        val prompt = seq.indexOf("prompt")
        assertTrue("card shown before prompt", seq.indexOf("showCard") < prompt)
        assertTrue("handOff after prompt", seq.indexOf("handOff") > prompt)
        assertTrue("listen after handOff", seq.indexOf("listen") > seq.indexOf("handOff"))
        assertEquals("hideCard", seq.last())
        assertEquals(1, overlay.shown.size)
        // The card is never truncated: the exact spec card is shown.
        assertSame(card, overlay.shown.single())
    }

    // YES approves the confirmed ResolvedIntent.
    @Test
    fun yesApproves() {
        confirm.results.add(ConfirmResult.Yes)
        val out = flow().confirm(ri, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Approved
        assertEquals(ri, out.ri)
        assertTrue(overlay.hideCount >= 1)
    }

    // NO cancels with the cancel line; hidden at turn end.
    @Test
    fun noCancelsWithCancelLine() {
        confirm.results.add(ConfirmResult.No)
        val out = flow().confirm(ri, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Cancelled
        assertEquals(DialogueLines.CANCELLED, out.line)
        assertTrue(overlay.hideCount >= 1)
    }

    // Silence is no.
    @Test
    fun silenceIsNo() {
        confirm.results.add(ConfirmResult.Silence)
        val out = flow().confirm(ri, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Cancelled
        assertEquals(DialogueLines.CANCELLED, out.line)
        assertTrue(overlay.hideCount >= 1)
    }

    // Non-SOS: Unclear re-asks once; a second Unclear is no.
    @Test
    fun nonSosSecondUnclearIsNo() {
        confirm.results.add(ConfirmResult.Unclear)
        confirm.results.add(ConfirmResult.Unclear)
        val out = flow().confirm(ri, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Cancelled
        assertEquals(DialogueLines.CANCELLED, out.line)
        assertEquals(2, confirm.calls)
        assertTrue(overlay.hideCount >= 2)
    }

    // SOS: allows a second re-ask after two unclears; a Yes then approves.
    @Test
    fun sosAllowsSecondReAsk() {
        val sos = { r: ResolvedIntent -> r.intent == IntentId.SOS }
        val sosRi = ResolvedIntent(IntentId.SOS, emptyMap(), label.copy(intent = IntentId.SOS), false)
        confirm.results.add(ConfirmResult.Unclear)
        confirm.results.add(ConfirmResult.Unclear)
        confirm.results.add(ConfirmResult.Yes)
        val out = flow(sos).confirm(sosRi, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Approved
        assertEquals(sosRi, out.ri)
        assertEquals(3, confirm.calls)
    }

    // SOS: a third Unclear is still no.
    @Test
    fun sosThirdUnclearIsNo() {
        val sos = { r: ResolvedIntent -> r.intent == IntentId.SOS }
        val sosRi = ResolvedIntent(IntentId.SOS, emptyMap(), label.copy(intent = IntentId.SOS), false)
        confirm.results.add(ConfirmResult.Unclear)
        confirm.results.add(ConfirmResult.Unclear)
        confirm.results.add(ConfirmResult.Unclear)
        val out = flow(sos).confirm(sosRi, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Cancelled
        assertEquals(DialogueLines.CANCELLED, out.line)
        assertEquals(3, confirm.calls)
    }

    // Edit re-Decides and re-confirms; the new spec is shown and a YES approves the new ri.
    @Test
    fun editReDecidesAndReConfirms() {
        val newRi = ri.copy(intent = IntentId.MESSAGE_SEND)
        val newSpec = spec.copy(card = card.copy(channel = app.maya.contracts.MessageChannel.SMS))
        var decided = 0
        val redecide: (Utterance, DialogueState, TurnCtx) -> Decision = { _, _, _ ->
            decided++
            Decision.Proceed(newRi, newSpec)
        }
        confirm.results.add(ConfirmResult.Edit(TestSupport.utterance("SMS-la")))
        confirm.results.add(ConfirmResult.Yes)
        val out = flow(redecide = redecide).confirm(ri, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Approved
        assertEquals(newRi, out.ri)
        assertEquals(1, decided)
        assertEquals(2, confirm.calls)
        assertEquals(2, overlay.shown.size)
        assertEquals(newSpec.copy(card = card.copy(channel = app.maya.contracts.MessageChannel.SMS)), confirm.specs.last())
    }

    // An edit that re-Decides to a refusal ends as Redecided (no executor).
    @Test
    fun editRedecidingToRefusalReturnsRedecided() {
        val refusal = Decision.Refuse(app.maya.contracts.RefuseReason.NOT_A_CAPABILITY, refusalLine)
        val redecide: (Utterance, DialogueState, TurnCtx) -> Decision = { _, _, _ -> refusal }
        confirm.results.add(ConfirmResult.Edit(TestSupport.utterance("never mind")))
        val out = flow(redecide = redecide).confirm(ri, spec, TestSupport.dialogueState(), ctx) as ConfirmOutcome.Redecided
        assertEquals(refusal, out.decision)
        assertEquals(1, confirm.calls)
        assertTrue(overlay.hideCount >= 1)
    }
}
