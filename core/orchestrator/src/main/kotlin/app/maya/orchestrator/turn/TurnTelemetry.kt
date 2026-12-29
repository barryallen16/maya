package app.maya.orchestrator.turn

import app.maya.contracts.ExecutorId
import app.maya.contracts.IntentId
import app.maya.contracts.RefuseReason
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.TurnId

enum class TurnStage { UNDERSTAND, DIALOGUE, RESOLVE, GROUNDING, DECIDE, CONFIRM, EXECUTE, SPEAK }

enum class TurnDecisionKind { PROCEED, ASK, CLARIFY, REFUSE, ANSWER, CANCELLED, UNCLEAR }

enum class TurnOutcomeKind { VERIFIED, FAILED, DENIED, NEEDS_INPUT, STOPPED }

sealed interface TurnTelemetryEvent : TelemetryEvent {
    data class Started(val turnId: TurnId, val epoch: Long, val atMs: Long) : TurnTelemetryEvent

    data class Stage(val turnId: TurnId, val epoch: Long, val stage: TurnStage) : TurnTelemetryEvent

    data class Cancelled(val turnId: TurnId, val epoch: Long, val stage: TurnStage) : TurnTelemetryEvent

    data class Decided(
        val turnId: TurnId,
        val epoch: Long,
        val kind: TurnDecisionKind,
        val intentId: IntentId?,
        val refuseReason: RefuseReason?,
    ) : TurnTelemetryEvent

    data class Executed(
        val turnId: TurnId,
        val epoch: Long,
        val executorId: ExecutorId,
        val outcome: TurnOutcomeKind,
    ) : TurnTelemetryEvent

    data class Finished(
        val turnId: TurnId,
        val epoch: Long,
        val elapsedMs: Long,
        val kind: TurnDecisionKind,
    ) : TurnTelemetryEvent
}
