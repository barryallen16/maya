package app.maya.understand.spans

import app.maya.contracts.Slot
import app.maya.contracts.SpanRule

/**
 * One SPAN-1..4 finding on the intent at [labelledIndex] of the list passed to
 * [SpanValidator.validate]. [slot] is null for whole-intent violations (SPAN-1 out of range,
 * overlap and verb-order).
 *
 * [reason] is a closed, content-free description: it never carries the utterance text or a span
 * value, so a trace line cannot leak content (PRIV-1). [rule] names the base-design rule that
 * rejected the span so a caller can map it to [SpanRule].
 */
data class SpanViolation(
    val labelledIndex: Int,
    val slot: Slot?,
    val rule: SpanRule,
    val reason: String,
)
