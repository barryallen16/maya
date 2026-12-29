package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.appmodels.AppModelLoader
import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.A11yAction
import app.maya.contracts.ActResult
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.Fingerprint
import app.maya.contracts.InputStrategy
import app.maya.contracts.Lang
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenPort
import app.maya.contracts.ScreenPredicate
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType
import app.maya.screen.state.FingerprintHasher
import app.maya.telemetry.FlowTelemetryEvent
import app.maya.telemetry.TelemetryEmitter

/** Fake [ScreenPort]: replays snapshots in order and records every action. */
class FakeScreen(var snapshots: MutableList<ScreenSnapshot>) : ScreenPort {
    val actions: MutableList<UiAction> = mutableListOf()
    var index = 0
        private set

    fun current(): ScreenSnapshot = snapshots[index.coerceAtMost(snapshots.lastIndex)]

    fun advance() {
        if (index < snapshots.lastIndex) index++
    }

    override fun snapshot(ctx: TurnCtx): ScreenSnapshot = current()

    override fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult {
        actions += a
        advance()
        return ActResult.Done
    }

    override fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot? {
        repeat(snapshots.size) {
            val snap = current()
            if (p.test(snap)) return snap
            advance()
        }
        return null
    }

    override fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot = current()

    override fun type(field: NodeKey?, text: String, plan: List<InputStrategy>, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult {
        val node = basis.nodes.firstOrNull { it.key == field } ?: return TypeResult.Failed(plan)
        val updated = node.copy(text = text, flags = node.flags.copy(showingHintText = false))
        snapshots = snapshots.toMutableList().also { list ->
            list[index] = list[index].copy(nodes = list[index].nodes.map { if (it.key == node.key) updated else it })
        }
        return TypeResult.Typed(plan.firstOrNull() ?: InputStrategy.SET_TEXT)
    }

    override fun screenshot(ctx: TurnCtx): ByteArray? = null
}

/** Fake confirmation port returning a fixed result and counting calls. */
class FakeConfirm(var result: ConfirmResult = ConfirmResult.Yes) : ConfirmPort {
    var calls: Int = 0
        private set

    override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult {
        calls++
        return result
    }
}

/** Fake telemetry sink, validated by the contracts event registry. */
class FakeTelemetry : Telemetry {
    private val emitter = TelemetryEmitter(this)
    val events: MutableList<TelemetryEvent> = mutableListOf()

    override fun emit(e: TelemetryEvent) {
        emitter.validate(e)
        events += e
    }

    fun names(): List<String> = events.mapNotNull { (it as? FlowTelemetryEvent)?.event }
}

/** Fake account prefs port holding one mutable snapshot. */
class FakePrefs(var data: AccountPrefsData = AccountPrefsData()) : AccountPrefsPort {
    override fun get(): AccountPrefsData = data

    override fun update(f: (AccountPrefsData) -> AccountPrefsData) {
        data = f(data)
    }
}

/** Minimal clock; the flow runner never sleeps on it. */
object FakeClock : Clock {
    override fun nowMs(): Long = 0L

    override fun elapsedMs(): Long = 0L
}

/** Cancel token driven by [cancelled]. */
class FakeCancel(var cancelled: Boolean = false) : CancelToken {
    override val isCancelled: Boolean get() = cancelled

    override fun throwIfCancelled() {
        if (cancelled) throw IllegalStateException("cancelled")
    }
}

/** Builds a [TurnCtx] for tests. */
fun turnCtx(cancel: FakeCancel = FakeCancel(), epoch: Long = 1L): TurnCtx =
    TurnCtx(TurnId(1L), epoch, cancel, FakeClock)

/** Snapshot builders matching the contracts shapes. */
object Snapshots {
    val flags = NodeFlags(
        clickable = false, longClickable = false, editable = false, scrollable = false,
        checkable = false, checked = false, enabled = true, selected = false, focused = false,
        focusable = false, password = false, visibleToUser = true, showingHintText = false,
    )

    fun node(
        key: Int,
        parent: Int? = null,
        windowId: Int = 0,
        pkg: String = "com.demo.app",
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        hint: String = "",
        bounds: Rect = Rect(0, 0, 300, 300),
        flags: NodeFlags = this.flags,
        actions: Set<A11yAction> = emptySet(),
        drawOrder: Int = key,
    ): Node = Node(
        key = NodeKey(key),
        parent = parent?.let { NodeKey(it) },
        depth = if (parent == null) 0 else 1,
        windowId = windowId,
        pkg = pkg,
        cls = cls,
        viewId = viewId,
        text = text,
        desc = desc,
        hint = hint,
        stateDesc = "",
        rawText = text,
        bounds = bounds,
        flags = flags,
        actions = actions,
        drawOrder = drawOrder,
    )

    fun window(
        id: Int = 0,
        type: WindowType = WindowType.APPLICATION,
        pkg: String? = "com.demo.app",
        layer: Int = 0,
    ): WindowInfo = WindowInfo(id, type, pkg, null, layer, active = true, focused = true)

    fun snapshot(
        nodes: List<Node>,
        windows: List<WindowInfo> = listOf(window()),
        seq: Long = 1L,
        pkg: String = "com.demo.app",
    ): ScreenSnapshot {
        val markers = nodes.mapNotNull { it.viewId }
        val hash = FingerprintHasher.hash(pkg, null, markers)
        return ScreenSnapshot(
            seq = seq,
            eventSeq = seq,
            capturedAtMs = 1_000L + seq,
            windows = windows,
            nodes = nodes,
            fingerprint = Fingerprint(pkg, null, markers, hash),
            masked = false,
        )
    }
}

/** Test model builder: one selector set, one state set and caller-supplied traps/hazards/flows. */
object Models {
    fun build(
        traps: String = "[]",
        blocked: List<String> = emptyList(),
        confirmBefore: List<String> = emptyList(),
        irreversible: List<String> = emptyList(),
        neverDismiss: List<String> = emptyList(),
        requireYesFor: List<String> = emptyList(),
        gestureOnly: List<String> = emptyList(),
        parsers: String = "[]",
        flows: String,
        extraStates: String = "",
        variants: String = "[]",
        extraFixtures: List<String> = emptyList(),
    ): AppModel = AppModelLoader.parse(
        """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "selectors": {
            "home_bar": "id:home_bar",
            "trap_marker": "id:trap_marker",
            "trap_close": "id:trap_close",
            "safe_row": "id:safe_row",
            "switch_widget": "id:switch_widget",
            "danger_button": "id:danger_button",
            "blocked_button": "id:blocked_button",
            "media_button": "id:media_button",
            "pause_button": "id:pause_button",
            "entry_field": "id:entry_field",
            "digit_keypad": "id:digit_keypad",
            "fare_row": "id:fare_row"
          },
          "states": [
            { "id": "home", "allOf": [{ "selector": "@home_bar" }] },
            { "id": "trap", "allOf": [{ "selector": "@trap_marker" }] },
            { "id": "row", "allOf": [{ "selector": "@safe_row" }] },
            { "id": "play", "allOf": [{ "selector": "@media_button" }] },
            { "id": "paused", "allOf": [{ "selector": "@pause_button" }] }
            ${if (extraStates.isBlank()) "" else ", $extraStates"}
          ],
          "traps": $traps,
          "parsers": $parsers,
          "variants": $variants,
          "gestureOnly": [${gestureOnly.joinToString(",") { "\"$it\"" }}],
          "hazards": {
            "blocked": [${blocked.joinToString(",") { "\"$it\"" }}],
            "confirmBefore": [${confirmBefore.joinToString(",") { "\"$it\"" }}],
            "irreversible": [${irreversible.joinToString(",") { "\"$it\"" }}],
            "neverDismiss": [${neverDismiss.joinToString(",") { "\"$it\"" }}],
            "requireYesFor": [${requireYesFor.joinToString(",") { "\"$it\"" }}]
          },
          "fixtures": ["home", "trap", "row", "play", "paused"${extraFixtures.joinToString("") { ", \"$it\"" }}],
          "flows": $flows
        }
        """.trimIndent(),
        "demo_app",
    )
}

/** Runtime fixture with defaults for the fakes the runner needs. */
class FlowRuntimeFixture(
    override val screen: FakeScreen,
    override val confirm: FakeConfirm = FakeConfirm(),
    override val telemetry: FakeTelemetry = FakeTelemetry(),
    override val prefs: FakePrefs = FakePrefs(),
    override val agent: MilestoneAgent? = null,
) : FlowRuntime {
    override val lang: Lang = Lang.EN
}

/** Home snapshot: the `home` state marker. */
fun homeSnapshot(): ScreenSnapshot = Snapshots.snapshot(
    listOf(Snapshots.node(0, viewId = "home_bar", bounds = Rect(0, 0, 300, 60))),
)
