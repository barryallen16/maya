package app.maya.testkit

import app.maya.contracts.CaptureLease
import app.maya.contracts.EotEvent
import app.maya.contracts.ListenMode
import app.maya.contracts.ListenResult
import app.maya.contracts.Listener
import app.maya.contracts.TurnCtx

/** Records listen calls, emits scripted EOT events before returning the scripted [result]. */
class FakeListener(
    var result: ListenResult = ListenResult.Silence,
    var eotEvents: List<EotEvent> = emptyList(),
) : Listener {
    val calls = mutableListOf<ListenCall>()

    data class ListenCall(val lease: CaptureLease, val mode: ListenMode, val ctx: TurnCtx)

    override fun listen(
        lease: CaptureLease,
        mode: ListenMode,
        ctx: TurnCtx,
        onEot: (EotEvent) -> Unit,
    ): ListenResult {
        calls += ListenCall(lease, mode, ctx)
        eotEvents.forEach(onEot)
        return result
    }
}
