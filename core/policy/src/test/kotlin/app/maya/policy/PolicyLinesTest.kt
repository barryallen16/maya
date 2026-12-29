package app.maya.policy

import app.maya.contracts.IntentId
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.policy.PolicyTestSupport as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PolicyLinesTest {
    @Test
    fun everyPolicyPhraseIsRegisteredWithItsDeclaredArgs() {
        val rows = (Json.parse(File(S.repoRoot(), "phrases/ids.json").readText()) as JsonValue.Arr).items
            .map { (it as JsonValue.Obj).entries }
            .associate { (it.getValue("id") as JsonValue.Str).value to it }
        val expected = mapOf(
            PolicyLines.REFUSE_MONEY to emptyList(),
            PolicyLines.REFUSE_DESTRUCTIVE to emptyList(),
            PolicyLines.REFUSE_SELF_DISABLE to emptyList(),
            PolicyLines.REFUSE_NOT_A_CAPABILITY to emptyList(),
            PolicyLines.REFUSE_NEGATED to emptyList(),
            PolicyLines.REFUSE_UNGROUNDED to emptyList(),
            PolicyLines.REFUSE_NOT_SHIPPED to emptyList(),
            PolicyLines.REFUSE_NOT_INSTALLED to listOf("Name"),
            PolicyLines.REFUSE_NEEDS_GRANT to listOf("Name"),
            PolicyLines.REFUSE_NO_NETWORK to emptyList(),
            PolicyLines.REFUSE_LOCKED to emptyList(),
            PolicyLines.ASK_SLOT to listOf("Name"),
            PolicyLines.ASK_HEARD_NOT_FOUND to listOf("Name", "Verbatim"),
            PolicyLines.CLARIFY_CHOICE to listOf("Name", "Num"),
            PolicyLines.CONFIRM_GENERIC to listOf("Name"),
        )
        for ((id, args) in expected) {
            val row = rows[id.v] ?: error("policy phrase ${id.v} is missing from phrases/ids.json")
            assertEquals(id.v, "policy", (row.getValue("owner") as JsonValue.Str).value)
            val declared = (row.getValue("args") as JsonValue.Arr).items.map { (it as JsonValue.Str).value }
            assertEquals(id.v, args, declared)
        }
    }

    @Test
    fun refuseLinesAreDistinctPerReason() {
        val reasons = listOf(
            app.maya.contracts.RefuseReason.MONEY,
            app.maya.contracts.RefuseReason.DESTRUCTIVE,
            app.maya.contracts.RefuseReason.SELF_DISABLE,
            app.maya.contracts.RefuseReason.NOT_A_CAPABILITY,
            app.maya.contracts.RefuseReason.NEGATED,
            app.maya.contracts.RefuseReason.UNGROUNDED,
            app.maya.contracts.RefuseReason.NOT_SHIPPED,
            app.maya.contracts.RefuseReason.NOT_INSTALLED,
            app.maya.contracts.RefuseReason.NEEDS_GRANT,
            app.maya.contracts.RefuseReason.NO_NETWORK,
            app.maya.contracts.RefuseReason.LOCKED,
        )
        assertEquals(reasons.size, reasons.map { PolicyLines.refuse(it).id }.toSet().size)
        assertTrue(PolicyLines.needsGrant(app.maya.contracts.Grant.LOCATION).args.isNotEmpty())
        assertEquals(IntentId.CALL, IntentId.fromNameOrNull("CALL"))
    }
}
