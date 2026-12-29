package app.maya.appmodels

import app.maya.contracts.FlowId
import app.maya.contracts.ModelId
import app.maya.contracts.StateId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NammaYatriModelTest {
    private val json: String by lazy {
        javaClass.getResourceAsStream("/apps/namma_yatri.json")?.bufferedReader()?.use { it.readText() }
            ?: error("missing resource /apps/namma_yatri.json")
    }

    @Test
    fun loadsAndValidatesSchema() {
        val model = AppModelLoader.parse(json, "namma_yatri")
        assertEquals("namma_yatri", model.id)
        assertEquals(listOf("in.juspay.nammayatri"), model.packages)
        assertTrue(model.aliases.containsAll(listOf("namma yatri", "nammayatri", "ny")))
        assertEquals(64, model.modelHash.length)
        assertTrue(model.fixtures.containsAll(model.states.map { it.id }))
    }

    @Test
    fun registersWithExpectedStatesAndFlows() {
        val registry = AppModelRegistry.of(listOf(AppModelLoader.parse(json, "namma_yatri")))
        val id = ModelId("namma_yatri")
        assertTrue(registry.hasModel(id))
        assertNotNull(registry.byPackage("in.juspay.nammayatri"))
        assertTrue(registry.hasFlow(id, FlowId("read_fares")))
        assertTrue(registry.hasFlow(id, FlowId("book_ride")))
        assertTrue(registry.hasFlow(id, FlowId("book_metro")))
        assertTrue(registry.hasFlow(id, FlowId("cancel_ride")))
        for (state in listOf("login_required", "payment_sheet", "webview_promo", "home", "trip_search", "estimates", "searching", "active_ride", "cancel_sheet", "metro_home", "metro_picker", "metro_fare")) {
            assertTrue("missing state $state", registry.hasState(id, StateId(state)))
        }
    }

    @Test
    fun enforcesConfirmationAndPaymentHazards() {
        val model = AppModelLoader.parse(json, "namma_yatri")
        assertTrue("@book_ride_cta" in model.hazards.confirmBefore)
        assertTrue("@metro_pay_btn" in model.hazards.confirmBefore)
        assertTrue("@cancel_reason_submit" in model.hazards.confirmBefore)
        assertTrue("@payment_pay_btn" in model.hazards.blocked)
        assertTrue("@payment_overlay" in model.hazards.neverDismiss)
        assertTrue("tap_book" in model.hazards.irreversible)
        assertTrue("submit_cancel" in model.hazards.irreversible)
        assertFalse(model.flows.flatMap { it.steps }.any { it.target == "@payment_pay_btn" })
        assertTrue(model.flows.none { flow -> flow.steps.any { it.preState == "login_required" || it.expectState == "login_required" } })
    }
}
