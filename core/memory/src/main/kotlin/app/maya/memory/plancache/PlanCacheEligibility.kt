package app.maya.memory.plancache

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot

/**
 * What a [PlanCache] may store. Base design §7: "Written only after `Verified`; never for
 * questions, failures, INDIRECT content, reads, or content that is not a placeholder-free tail".
 */
internal object PlanCacheEligibility {

    /** Read-only intents: reading never becomes a cached send plan (DLG-8). Base design §7. */
    private val READ_INTENTS = setOf(
        IntentId.MESSAGE_READ,
        IntentId.TASKS_READ,
        IntentId.TIME,
        IntentId.DATE,
        IntentId.BATTERY,
        IntentId.HELP_QUERY,
        IntentId.MEDIA_PLAY_QUERY,
        IntentId.NAV_ETA,
        IntentId.NAV_DIRECTIONS,
        IntentId.RIDE_FARES,
        IntentId.SCREEN_READ,
        IntentId.SCREEN_NUMBERS,
    )

    /** Questions never become plans. Base design §7. */
    private val QUESTION_INTENTS = READ_INTENTS + IntentId.ANSWER_ONLY

    /** True when [li] may be written as a verified plan template. */
    fun isWritable(li: LabelledIntent): Boolean {
        if (li.negated) return false
        if (li.intent in QUESTION_INTENTS) return false
        if (li.intent in READ_INTENTS) return false
        if (li.contentMode != ContentMode.NONE) return false
        if (li.spans.containsKey(Slot.CONTENT)) return false
        return true
    }
}
