package app.maya.orchestrator.turn

import app.maya.contracts.ConfirmPort
import app.maya.contracts.DialogueManager
import app.maya.contracts.EntityResolver
import app.maya.contracts.ExecutorRouter
import app.maya.contracts.GroundingGate
import app.maya.contracts.OverlayPort
import app.maya.contracts.PolicyEngine
import app.maya.contracts.Telemetry
import app.maya.contracts.Understander

/**
 * Port bundle injected into the turn actor. Every stage the pipeline calls is a contracts port;
 * the orchestrator sequences them and never calls one component from another (base design §3.1).
 */
data class TurnPorts(
    val understander: Understander,
    val dialogue: DialogueManager,
    val resolver: EntityResolver,
    val grounding: GroundingGate,
    val policy: PolicyEngine,
    val router: ExecutorRouter,
    val confirm: ConfirmPort,
    val overlay: OverlayPort,
    val telemetry: Telemetry,
    val renderer: LineRenderer,
)
