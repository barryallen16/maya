package app.maya.flow

import app.maya.contracts.DenyReason
import app.maya.contracts.FailReason

/** Human-facing text for flow phrase arguments; ids and enum names never reach speech. */
object FlowLabels {
    /** Turns an underscore/hyphen identifier such as `tap_send` into spoken words: `tap send`. */
    fun humanize(id: String): String =
        id.replace('_', ' ').replace('-', ' ')
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { it.lowercase() }

    /** Spoken failure reason for `FLOW_FAILED`. */
    fun failReason(reason: FailReason): String = when (reason) {
        FailReason.PRECONDITION -> "the screen was not ready"
        FailReason.CHOOSER_UNRESOLVED -> "the right option could not be chosen"
        FailReason.HEADER_MISMATCH -> "the chat header did not match"
        FailReason.TARGET_NOT_FOUND -> "the control was not found"
        FailReason.INPUT_FAILED -> "typing failed"
        FailReason.POSTCONDITION_FAILED -> "the screen did not show the expected result"
        FailReason.UNKNOWN_STATE -> "the screen was not recognised"
        FailReason.TIMEOUT -> "the app did not respond in time"
        FailReason.MASKED -> "the screen was hidden"
        FailReason.EXCEPTION -> "an unexpected error occurred"
        FailReason.APP_LEFT -> "the app closed"
        FailReason.LOCKED -> "the phone is locked"
    }

    /** Spoken denial reason for `FLOW_DENIED`. */
    fun denyReason(reason: DenyReason): String = when (reason) {
        DenyReason.USER_SAID_NO -> "you said no"
        DenyReason.SILENCE -> "there was no answer"
        DenyReason.BLOCKED_TARGET -> "that control is not allowed"
        DenyReason.HAZARD -> "that action is not safe"
        DenyReason.POLICY -> "policy does not allow it"
    }
}
