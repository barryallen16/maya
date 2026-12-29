package app.maya.orchestrator.router

import app.maya.appmodels.AppModelLoader
import app.maya.appmodels.AppModelRegistry
import app.maya.contracts.A11yAction
import app.maya.contracts.ActResult
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContentMode
import app.maya.contracts.DenyReason
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.Fingerprint
import app.maya.contracts.FlowId
import app.maya.contracts.InputStrategy
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.Rect
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.ScreenPort
import app.maya.contracts.ScreenPredicate
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType
import app.maya.orchestrator.FakeCancelToken
import app.maya.orchestrator.FakeClock
import app.maya.orchestrator.RecordingTelemetry
import app.maya.orchestrator.TestPrefs
import app.maya.screen.state.FingerprintHasher
import app.maya.screen.state.VariantEnvironment
import org.junit.Assert.assertEquals
import org.junit.Test

/** Flow phrase ids are fixed, registered-style ids plus typed args; never dynamic per-flow ids. */
class FlowExecutorTest {
    private val modelJson = """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "selectors": { "home_bar": "id:home_bar" },
          "states": [{ "id": "home", "allOf": [{ "selector": "@home_bar" }] }],
          "fixtures": ["home"],
          "flows": [{
            "id": "play_media",
            "description": "Play media",
            "steps": [],
            "postconditions": [{ "id": "p_done", "allOf": [{ "selector": "@home_bar" }], "evidence": "screen" }]
          }]
        }
    """.trimIndent()

    private val registry = AppModelRegistry.of(listOf(AppModelLoader.parse(modelJson, "demo_app")))

    private fun homeSnapshot(): ScreenSnapshot {
        val flags = NodeFlags(
            clickable = false, longClickable = false, editable = false, scrollable = false,
            checkable = false, checked = false, enabled = true, selected = false, focused = false,
            focusable = false, password = false, visibleToUser = true, showingHintText = false,
        )
        val node = Node(
            key = NodeKey(0), parent = null, depth = 0, windowId = 0, pkg = "com.demo.app",
            cls = "android.view.View", viewId = "home_bar", text = "", desc = "", hint = "",
            stateDesc = "", rawText = "", bounds = Rect(0, 0, 300, 60), flags = flags,
            actions = setOf(A11yAction.CLICK), drawOrder = 0,
        )
        return ScreenSnapshot(
            seq = 1L, eventSeq = 1L, capturedAtMs = 1_000L,
            windows = listOf(WindowInfo(0, WindowType.APPLICATION, "com.demo.app", null, 0, true, true)),
            nodes = listOf(node),
            fingerprint = Fingerprint("com.demo.app", null, listOf("home_bar"), FingerprintHasher.hash("com.demo.app", null, listOf("home_bar"))),
            masked = false,
        )
    }

    /** Minimal screen port returning the same home snapshot. */
    private class HomeScreen(private val snap: ScreenSnapshot) : ScreenPort {
        override fun snapshot(ctx: TurnCtx): ScreenSnapshot = snap
        override fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult = ActResult.Done
        override fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot? = snap
        override fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot = snap
        override fun type(field: NodeKey?, text: String, plan: List<InputStrategy>, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult =
            TypeResult.Typed(InputStrategy.SET_TEXT)
        override fun screenshot(ctx: TurnCtx): ByteArray? = null
    }

    private fun executor(): DefaultFlowExecutor = DefaultFlowExecutor(
        id = ExecutorId("flow.demo_app.play_media"),
        registry = registry,
        screen = HomeScreen(homeSnapshot()),
        confirm = object : ConfirmPort {
            override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult = ConfirmResult.Yes
        },
        telemetry = RecordingTelemetry(),
        prefs = TestPrefs(),
        variantEnv = VariantEnvironment(),
        runner = app.maya.flow.DefaultFlowRunner(
            currentEpoch = { it.epoch },
            variantEnv = app.maya.screen.state.VariantEnvironment(),
        ),
    )

    private fun ctx(): TurnCtx = TurnCtx(TurnId(1), 1, FakeCancelToken(), FakeClock())

    private fun resolvedIntent(): ResolvedIntent = ResolvedIntent(
        intent = IntentId.OPEN_APP,
        args = emptyMap(),
        label = LabelledIntent(
            intent = IntentId.OPEN_APP, negated = false, spans = emptyMap(), contentMode = ContentMode.NONE,
            rephrase = null, namedEntities = emptyMap(), source = LabelSource.RULE, confidence = 1f, order = 0,
        ),
        needsGps = false,
    )

    @Test
    fun doneLineUsesFixedIdAndFlowArg() {
        val spec = FlowPhraseIds.done(FlowId("play_media"))
        assertEquals(PhraseId("FLOW_DONE"), spec.id)
        assertEquals(LineArg.Name("play media"), spec.args["Flow"])
    }

    @Test
    fun failedLineUsesFixedIdAndReasonArg() {
        val spec = FlowPhraseIds.failed(FailReason.POSTCONDITION_FAILED)
        assertEquals(PhraseId("FLOW_FAILED"), spec.id)
        assertEquals(LineArg.Name("the screen did not show the expected result"), spec.args["Reason"])
    }

    @Test
    fun deniedLineUsesFixedIdAndReasonArg() {
        val spec = FlowPhraseIds.denied(DenyReason.BLOCKED_TARGET)
        assertEquals(PhraseId("FLOW_DENIED"), spec.id)
        assertEquals(LineArg.Name("that control is not allowed"), spec.args["Reason"])
    }

    @Test
    fun executorRunUsesFixedDonePhraseId() {
        val outcome = executor().run(resolvedIntent(), ctx())
        val verified = outcome as Outcome.Verified
        assertEquals(PhraseId("FLOW_DONE"), verified.line.id)
        assertEquals(LineArg.Name("play media"), verified.line.args["Flow"])
    }
}
