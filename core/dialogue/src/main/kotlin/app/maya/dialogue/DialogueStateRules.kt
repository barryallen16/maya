package app.maya.dialogue

import app.maya.contracts.DialogueState
import app.maya.contracts.Slot

const val PENDING_IDLE_MS: Long = 3L * 60L * 1000L

const val CLARIFY_BUDGET: Int = 2

const val MAX_CLARIFY_CANDIDATES: Int = 3

internal fun slotWord(slot: Slot?): String = slot?.name?.lowercase() ?: "idhu"

internal fun DialogueState.expiredAt(nowMs: Long, lastUtteranceAtMs: Long): DialogueState {
    if (pending == null) return this
    if (nowMs - lastUtteranceAtMs >= PENDING_IDLE_MS) return copy(pending = null)
    return this
}
