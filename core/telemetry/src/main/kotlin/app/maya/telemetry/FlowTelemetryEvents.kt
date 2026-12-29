package app.maya.telemetry

import app.maya.contracts.FlowId
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.StateId
import app.maya.contracts.TelemetryEvent

/**
 * Typed flow telemetry events generated from `telemetry/events.json`. Base design §3.3/§3.4,
 * §11.2 flow telemetry. Every field is a closed id or hash: no free-text String exists (PRIV-1).
 */
sealed interface FlowTelemetryEvent : TelemetryEvent {
    val event: String
    val modelId: ModelId
    val modelHash: Long
    val flowId: FlowId
    val stateId: StateId
    val milestoneId: MilestoneId

    data class StateHit(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "STATE_HIT"
    }

    data class StateUnknown(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "STATE_UNKNOWN"
    }

    data class TrapFired(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "TRAP_FIRED"
    }

    data class HazardBlock(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "HAZARD_BLOCK"
    }

    data class AgentCall(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "AGENT_CALL"
    }

    data class AgentSuccess(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "AGENT_SUCCESS"
    }

    data class AgentFail(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "AGENT_FAIL"
    }

    data class MilestoneOk(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "MILESTONE_OK"
    }

    data class MilestoneFail(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "MILESTONE_FAIL"
    }

    data class PostcondOk(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "POSTCOND_OK"
    }

    data class PostcondFail(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "POSTCOND_FAIL"
    }

    data class Escape(
        override val modelId: ModelId,
        override val modelHash: Long,
        override val flowId: FlowId,
        override val stateId: StateId,
        override val milestoneId: MilestoneId,
    ) : FlowTelemetryEvent {
        override val event: String get() = "ESCAPE"
    }

    companion object {
        /** Builds the typed event for any of the 12 flow event names; unknown names fail closed. */
        fun forName(
            name: String,
            modelId: ModelId,
            modelHash: Long,
            flowId: FlowId,
            stateId: StateId,
            milestoneId: MilestoneId,
        ): FlowTelemetryEvent = when (name) {
            "STATE_HIT" -> StateHit(modelId, modelHash, flowId, stateId, milestoneId)
            "STATE_UNKNOWN" -> StateUnknown(modelId, modelHash, flowId, stateId, milestoneId)
            "TRAP_FIRED" -> TrapFired(modelId, modelHash, flowId, stateId, milestoneId)
            "HAZARD_BLOCK" -> HazardBlock(modelId, modelHash, flowId, stateId, milestoneId)
            "AGENT_CALL" -> AgentCall(modelId, modelHash, flowId, stateId, milestoneId)
            "AGENT_SUCCESS" -> AgentSuccess(modelId, modelHash, flowId, stateId, milestoneId)
            "AGENT_FAIL" -> AgentFail(modelId, modelHash, flowId, stateId, milestoneId)
            "MILESTONE_OK" -> MilestoneOk(modelId, modelHash, flowId, stateId, milestoneId)
            "MILESTONE_FAIL" -> MilestoneFail(modelId, modelHash, flowId, stateId, milestoneId)
            "POSTCOND_OK" -> PostcondOk(modelId, modelHash, flowId, stateId, milestoneId)
            "POSTCOND_FAIL" -> PostcondFail(modelId, modelHash, flowId, stateId, milestoneId)
            "ESCAPE" -> Escape(modelId, modelHash, flowId, stateId, milestoneId)
            else -> throw IllegalArgumentException("unknown flow telemetry event $name")
        }
    }
}
