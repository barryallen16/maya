package app.maya.screen.state

import app.maya.screen.state.StateTestFixtures.node
import app.maya.screen.state.StateTestFixtures.snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrapGuardTest {
    private val popup = TrapSpec(id = "dismiss_popup", match = "id:button2")
    private val popupSnap = snapshot(listOf(node(1, viewId = "com.example.app:id/button2", text = "No, thanks")))

    @Test
    fun firesWhenTheMarkerMatchesAndNoGuardBlocks() {
        assertEquals(TrapDecision.Fire, TrapGuard.evaluate(popupSnap, popup))
        assertEquals(TrapDecision.Skip("noMatch"), TrapGuard.evaluate(snapshot(listOf(node(1))), popup))
    }

    @Test
    fun forbidWhenBlocksTheTrap() {
        val guarded = popup.copy(forbidWhen = "id:payment_sheet")
        val snap = snapshot(
            listOf(
                node(1, viewId = "com.example.app:id/button2"),
                node(2, viewId = "com.example.app:id/payment_sheet"),
            ),
        )
        assertEquals(TrapDecision.Skip("forbidWhen"), TrapGuard.evaluate(snap, guarded))
    }

    @Test
    fun forbidWhenWithAStateIdBlocksTheTrapInThatState() {
        val guarded = popup.copy(forbidWhen = "payment_sheet")
        assertEquals(TrapDecision.Skip("forbidWhen"), TrapGuard.evaluate(popupSnap, guarded, stateId = "payment_sheet"))
        assertEquals(TrapDecision.Fire, TrapGuard.evaluate(popupSnap, guarded, stateId = "home"))
    }

    @Test
    fun onlyWhenSlotGuardsTheTrap() {
        val guarded = popup.copy(onlyWhenSlot = mapOf("keepLocationOff" to "true"))
        assertEquals(TrapDecision.Skip("onlyWhenSlot:keepLocationOff"), TrapGuard.evaluate(popupSnap, guarded, mapOf("keepLocationOff" to "false")))
        assertEquals(TrapDecision.Fire, TrapGuard.evaluate(popupSnap, guarded, mapOf("keepLocationOff" to "true")))
    }

    @Test
    fun paymentSheetIsNeverDismissedWhenAPayAmountAndTwoUpiLabelsMatch() {
        val sheet = snapshot(
            listOf(
                node(1, text = "Pay ₹240"),
                node(2, text = "UPI"),
                node(3, text = "PhonePe"),
            ),
        )
        val trap = TrapSpec(id = "dismiss_popup", match = "text:\"Pay ₹240\"")
        assertTrue(TrapGuard.isPaymentSheet(sheet))
        val decision = TrapGuard.evaluate(sheet, trap)
        assertTrue(decision is TrapDecision.NeverDismiss)
        assertTrue((decision as TrapDecision.NeverDismiss).byPaymentSheet)
    }

    @Test
    fun oneUpiLabelIsNotAPaymentSheet() {
        val sheet = snapshot(
            listOf(
                node(1, text = "Pay ₹240"),
                node(2, text = "UPI"),
            ),
        )
        assertFalse(TrapGuard.isPaymentSheet(sheet))
        val trap = TrapSpec(id = "dismiss_popup", match = "text:\"Pay ₹240\"")
        assertEquals(TrapDecision.Fire, TrapGuard.evaluate(sheet, trap))
    }

    @Test
    fun trapsStopFiringAfterThreeFires() {
        assertEquals(TrapDecision.Fire, TrapGuard.evaluate(popupSnap, popup, firesSoFar = 2))
        assertEquals(TrapDecision.Skip("maxFires"), TrapGuard.evaluate(popupSnap, popup, firesSoFar = 3))
    }
}
