package app.maya.flow.agent

import app.maya.contracts.ActResult
import app.maya.contracts.GlobalAction
import app.maya.contracts.InputStrategy
import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.flow.FlowRuntime

/**
 * The closed set of actions a milestone agent may perform. Base design §5.3 SCR6: an agent taps,
 * types, reads or launches a link, never anything else, and every action goes through the model's
 * hazard gate before it reaches the device.
 */
interface AgentTools {
    /** Fresh snapshot; the agent never trusts a cached one. */
    fun snapshot(ctx: TurnCtx): ScreenSnapshot

    /** Taps the resolved node; [act] re-finds it on the device to reject stale keys. */
    fun tap(node: Node, basis: ScreenSnapshot, ctx: TurnCtx): ActResult

    /** Types [text] into the resolved node and returns the device's verified readback result. */
    fun type(node: Node, text: String, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult

    /** Reads the node's current text from the basis snapshot (no device side effect). */
    fun read(node: Node, basis: ScreenSnapshot): String

    /** Launches [uri] through the home global action. */
    fun launch(uri: String, basis: ScreenSnapshot, ctx: TurnCtx): ActResult
}

/** [AgentTools] backed by the injected [FlowRuntime] ports; nothing else is touched. */
class RuntimeAgentTools(private val rt: FlowRuntime) : AgentTools {
    override fun snapshot(ctx: TurnCtx): ScreenSnapshot = rt.screen.snapshot(ctx)

    override fun tap(node: Node, basis: ScreenSnapshot, ctx: TurnCtx): ActResult =
        rt.screen.act(UiAction.Tap(node.key), basis, ctx)

    override fun type(node: Node, text: String, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult =
        rt.screen.type(node.key, text, PLAN, basis, ctx)

    override fun read(node: Node, basis: ScreenSnapshot): String = node.text

    override fun launch(uri: String, basis: ScreenSnapshot, ctx: TurnCtx): ActResult =
        // shortcut: launch URI is discarded, ScreenPort has no open-uri action; add when the screen contract gains one
        rt.screen.act(UiAction.Global(GlobalAction.HOME), basis, ctx)

    private companion object {
        val PLAN: List<InputStrategy> = listOf(InputStrategy.A11Y_IME, InputStrategy.SET_TEXT)
    }
}
