package app.maya.contracts

/** A pending question owned by DialogueManager. Base design §7 (`PendingQuestion`). */
data class PendingQuestion(
    val forIntent: IntentId,
    val slot: Slot?,
    val expected: AnswerType,
    val askedTurn: TurnId,
    val askCount: Int,
    val lineId: PhraseId,
)

/** Verified-only summary of the previous outcome for reuse and edits. Base design §7 (`OutcomeSummary`). */
data class OutcomeSummary(
    val intent: IntentId,
    val target: Value?,
    val contentRef: Span?,
    val turnId: TurnId,
    val verified: Boolean,
)

/** Sole-owner conversation state for a turn. Base design §7 (`DialogueState`). */
data class DialogueState(
    val turnId: TurnId,
    val epoch: Long,
    val lang: Lang,
    val queue: List<ResolvedIntent>,
    val partial: LabelledIntent?,
    val flowCursor: FlowCursor?,
    val filled: Map<Slot, Arg>,
    val pending: PendingQuestion?,
    val lastOutcome: OutcomeSummary?,
    val clarifyBudget: Int,
    val lastUtteranceText: String?,
)

/** Result of DialogueManager.onUnderstanding. Base design §7 (`DialogueStep`), §4.2. */
sealed interface DialogueStep {
    /** Continue the pipeline with [labels]. Base design §7. */
    data class Continue(val state: DialogueState, val labels: List<LabelledIntent>) : DialogueStep

    /** Answer applied to a pending question; [resumed] marks queue resumption. Base design §7 DLG-4. */
    data class AnswerApplied(val state: DialogueState, val resumed: Boolean) : DialogueStep

    /** Control word cancelled the turn with [line]. Base design §7. */
    data class Cancelled(val state: DialogueState, val line: LineSpec) : DialogueStep
}
