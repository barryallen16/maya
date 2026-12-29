package app.maya.testkit

import app.maya.contracts.AudioState
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.Lang
import app.maya.contracts.OverlayPort
import app.maya.contracts.TurnCtx

/** Records confirm calls and returns scripted results in order, else [defaultResult]. */
class FakeConfirmPort(vararg results: ConfirmResult) : ConfirmPort {
    private val queue = ArrayDeque(results.toList())
    var defaultResult: ConfirmResult = ConfirmResult.Yes
    val calls = mutableListOf<ConfirmCall>()

    data class ConfirmCall(val spec: ConfirmSpec, val lang: Lang, val ctx: TurnCtx)

    override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult {
        calls += ConfirmCall(spec, lang, ctx)
        return queue.removeFirstOrNull() ?: defaultResult
    }
}

/** Records overlay calls: shown cards, pill states, hide events and action hide durations. */
class FakeOverlayPort : OverlayPort {
    val shownCards = mutableListOf<ConfirmCard>()
    var hideCardCount = 0
        private set
    val pillStates = mutableListOf<AudioState>()
    val hideForActionMs = mutableListOf<Int>()
    var cardVisible = false
        private set

    override fun showCard(c: ConfirmCard) {
        shownCards += c
        cardVisible = true
    }

    override fun hideCard() {
        hideCardCount++
        cardVisible = false
    }

    override fun pill(state: AudioState) {
        pillStates += state
    }

    override fun hideForAction(ms: Int) {
        hideForActionMs += ms
    }
}
