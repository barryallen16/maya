package app.maya.contracts

data class PendingQuestion(
    val forIntent: IntentId,
    val slot: Slot?,
    val expected: AnswerType,
    val askedTurn: TurnId,
    val askCount: Int,
    val lineId: PhraseId,
)

data class OutcomeSummary(
    val intent: IntentId,
    val target: Value?,
    val contentRef: Span?,
    val turnId: TurnId,
    val verified: Boolean,
)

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

sealed interface DialogueStep {
    data class Continue(val state: DialogueState, val labels: List<LabelledIntent>) : DialogueStep

    data class AnswerApplied(val state: DialogueState, val resumed: Boolean) : DialogueStep

    data class Cancelled(val state: DialogueState, val line: LineSpec) : DialogueStep
}
