package app.maya.dialogue

import app.maya.contracts.DialogueState
import app.maya.contracts.Slot

/** Idle threshold between user utterances. Base design §7 DLG-5. */
const val PENDING_IDLE_MS: Long = 3L * 60L * 1000L

/** Clarify attempts allowed per user command. Base design §6.3, §7 `clarifyBudget`. */
const val CLARIFY_BUDGET: Int = 2

/** Maximum clarification candidates carried in a pending Clarify. Base design §6.3, §4.4. */
const val MAX_CLARIFY_CANDIDATES: Int = 3

/** Slot word used in the honest limit line; a null slot reads as the un-named item. */
internal fun slotWord(slot: Slot?): String = slot?.name?.lowercase() ?: "idhu"

/** Clears a pending question idle past three minutes. Base design §7 DLG-5. */
internal fun DialogueState.expiredAt(nowMs: Long, lastUtteranceAtMs: Long): DialogueState {
    if (pending == null) return this
    if (nowMs - lastUtteranceAtMs >= PENDING_IDLE_MS) return copy(pending = null)
    return this
}
