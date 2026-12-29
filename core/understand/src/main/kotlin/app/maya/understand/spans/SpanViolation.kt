package app.maya.understand.spans

import app.maya.contracts.Slot
import app.maya.contracts.SpanRule

data class SpanViolation(
    val labelledIndex: Int,
    val slot: Slot?,
    val rule: SpanRule,
    val reason: String,
)
