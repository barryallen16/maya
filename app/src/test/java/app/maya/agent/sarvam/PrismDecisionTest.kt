package app.maya.agent.sarvam

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrismDecisionTest {
    @Test
    fun readsNoulFieldFromPrismResponse() {
        val decision = PrismDecision(
            mapOf("risky" to JSONObject().put("type", "noul").put("noul", 0.12)),
        )
        assertEquals(0.12, decision.probabilityYes("risky")!!, 1e-6)
    }

    @Test
    fun returnsNullWhenRiskFieldMissing() {
        val decision = PrismDecision(
            mapOf("risky" to JSONObject().put("type", "noul")),
        )
        assertNull(decision.probabilityYes("risky"))
        assertNull(PrismDecision(emptyMap()).probabilityYes("risky"))
    }
}
