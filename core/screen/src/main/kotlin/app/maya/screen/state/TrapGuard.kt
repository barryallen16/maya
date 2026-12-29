package app.maya.screen.state

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.selector.SelectorMatcher
import app.maya.screen.selector.SelectorParser
import app.maya.screen.snapshot.SnapshotNormaliser

data class TrapSpec(
    val id: String,
    val match: String,
    val whenState: String? = null,
    val action: String = "tap",
    val target: String? = null,
    val forbidWhen: String? = null,
    val onlyWhenSlot: Map<String, String> = emptyMap(),
)

sealed interface TrapDecision {
    data object Fire : TrapDecision

    data class Skip(val reason: String) : TrapDecision

    data class NeverDismiss(val byPaymentSheet: Boolean = true) : TrapDecision
}

object TrapGuard {
    const val MAX_FIRES = 3

    fun evaluate(
        snapshot: ScreenSnapshot,
        trap: TrapSpec,
        slots: Map<String, String> = emptyMap(),
        firesSoFar: Int = 0,
        resolve: (String) -> String? = { null },
        stateId: String? = null,
    ): TrapDecision {
        if (firesSoFar >= MAX_FIRES) return TrapDecision.Skip("maxFires")
        if (isPaymentSheet(snapshot)) return TrapDecision.NeverDismiss(byPaymentSheet = true)
        if (forbids(snapshot, trap, stateId, resolve)) return TrapDecision.Skip("forbidWhen")
        for ((slot, expected) in trap.onlyWhenSlot) {
            if (slots[slot] != expected) return TrapDecision.Skip("onlyWhenSlot:$slot")
        }
        if (!matches(snapshot, trap.match, resolve)) return TrapDecision.Skip("noMatch")
        return TrapDecision.Fire
    }

    private fun forbids(snapshot: ScreenSnapshot, trap: TrapSpec, stateId: String?, resolve: (String) -> String?): Boolean {
        val raw = trap.forbidWhen ?: return false
        if (raw.trim() == stateId) return true
        return parseable(raw)?.let { SelectorMatcher.exists(snapshot, it, StateMatcher.refResolver(resolve)) } == true
    }

    private fun parseable(raw: String): app.maya.screen.selector.Selector? =
        try {
            SelectorParser.parse(raw)
        } catch (e: IllegalArgumentException) {
            null
        }

    fun isPaymentSheet(snapshot: ScreenSnapshot): Boolean {
        var payLabel = false
        var upiLabels = 0
        for (node in snapshot.nodes) {
            val fields = listOf(node.text, node.desc, node.label).map { SnapshotNormaliser.normalise(it) }
            if (!payLabel && fields.any { PAY_AMOUNT.containsMatchIn(it) }) payLabel = true
            if (isUpiLabel(fields)) upiLabels++
        }
        return payLabel && upiLabels >= 2
    }

    private fun isUpiLabel(fields: List<String>): Boolean =
        fields.any { field ->
            field.isNotBlank() && UPI_LABEL.containsMatchIn(field) && !PAY_AMOUNT.containsMatchIn(field)
        }

    private fun matches(snapshot: ScreenSnapshot, raw: String, resolve: (String) -> String?): Boolean {
        val selector = SelectorParser.parse(raw)
        return SelectorMatcher.exists(snapshot, selector, StateMatcher.refResolver(resolve))
    }

    private val PAY_AMOUNT = Regex("""\bPay\s*₹\s*[\d,]+(?:\.\d+)?\b""")
    private val UPI_LABEL = Regex("""\b(?:UPI|PhonePe|Google Pay|GPay|Paytm|BHIM|Amazon Pay|NEFT|Net\s*Banking)\b""")
}
