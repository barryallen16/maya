package app.maya.screen.state

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.selector.SelectorMatcher
import app.maya.screen.selector.SelectorParser
import app.maya.screen.snapshot.SnapshotNormaliser

/** Trap marker: a popup or dialog that is dismissed before a step runs. Base design §5.2. */
data class TrapSpec(
    val id: String,
    val match: String,
    val whenState: String? = null,
    val action: String = "tap",
    val target: String? = null,
    val forbidWhen: String? = null,
    val onlyWhenSlot: Map<String, String> = emptyMap(),
)

/** Outcome of evaluating one trap against a snapshot. Base design §5.3 FR-5. */
sealed interface TrapDecision {
    /** The trap fires: dismiss with its [target] tap or BACK. */
    data object Fire : TrapDecision

    /** The trap is skipped for the named reason, e.g. `forbidWhen`, a slot guard or `maxFires`. */
    data class Skip(val reason: String) : TrapDecision

    /** The trap marker is a payment sheet: never dismissed, ask the user instead. */
    data class NeverDismiss(val byPaymentSheet: Boolean = true) : TrapDecision
}

/**
 * Evaluates trap guards per FR-5: traps never fire when `forbidWhen` matches (as a selector, or
 * when the snapshot's state id equals it), or an `onlyWhenSlot` requirement fails, and the built-in
 * `isPaymentSheet` ("Pay ₹N" plus ≥ 2 UPI labels) is always [TrapDecision.NeverDismiss].
 */
object TrapGuard {
    /** Maximum trap fires per flow. Base design §5.3 FR-5. */
    const val MAX_FIRES = 3

    /** Sum of lenient `Pay ₹N` mentions across a node's text, desc and label. */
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

    /** `forbidWhen` is a state id or a selector (`@name` or raw); a state id never parses as a selector. */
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

    /** True when the snapshot shows a payment sheet: one "Pay ₹N" amount plus ≥ 2 UPI labels. */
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
