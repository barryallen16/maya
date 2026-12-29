package app.maya.flow.agent

import app.maya.contracts.ActResult
import app.maya.contracts.InputStrategy
import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.flow.FlowRuntime

interface AgentTools {
    fun snapshot(ctx: TurnCtx): ScreenSnapshot

    fun tap(node: Node, basis: ScreenSnapshot, ctx: TurnCtx): ActResult

    fun type(node: Node, text: String, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult

    fun read(node: Node, basis: ScreenSnapshot): String

    fun launch(uri: String, basis: ScreenSnapshot, ctx: TurnCtx): ActResult
}

class RuntimeAgentTools(private val rt: FlowRuntime) : AgentTools {
    override fun snapshot(ctx: TurnCtx): ScreenSnapshot = rt.screen.snapshot(ctx)

    override fun tap(node: Node, basis: ScreenSnapshot, ctx: TurnCtx): ActResult =
        rt.screen.act(UiAction.Tap(node.key), basis, ctx)

    override fun type(node: Node, text: String, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult =
        rt.screen.type(node.key, text, PLAN, basis, ctx)

    override fun read(node: Node, basis: ScreenSnapshot): String = node.text

    override fun launch(uri: String, basis: ScreenSnapshot, ctx: TurnCtx): ActResult =
        rt.screen.act(UiAction.OpenUri(uri), basis, ctx)

    private companion object {
        val PLAN: List<InputStrategy> = listOf(InputStrategy.A11Y_IME, InputStrategy.SET_TEXT)
    }
}
