package app.maya.testkit

import app.maya.contracts.LlmPort
import app.maya.contracts.LlmRequest
import app.maya.contracts.LlmResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.VisionRequest

/** Records LLM requests and returns queued results in order, else the scripted defaults. */
class FakeLlmPort(
    var defaultChat: LlmResult = LlmResult.Ok("{}", 0),
    var defaultVision: LlmResult = LlmResult.Ok("{}", 0),
) : LlmPort {
    private val chatQueue = ArrayDeque<LlmResult>()
    private val visionQueue = ArrayDeque<LlmResult>()
    val chatRequests = mutableListOf<LlmRequest>()
    val visionRequests = mutableListOf<VisionRequest>()

    fun enqueueChat(result: LlmResult) {
        chatQueue += result
    }

    fun enqueueVision(result: LlmResult) {
        visionQueue += result
    }

    override fun chatJson(req: LlmRequest, ctx: TurnCtx): LlmResult {
        chatRequests += req
        return chatQueue.removeFirstOrNull() ?: defaultChat
    }

    override fun vision(req: VisionRequest, ctx: TurnCtx): LlmResult {
        visionRequests += req
        return visionQueue.removeFirstOrNull() ?: defaultVision
    }
}
