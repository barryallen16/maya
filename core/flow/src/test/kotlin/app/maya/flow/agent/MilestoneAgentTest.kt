package app.maya.flow.agent

import app.maya.appmodels.AppModel
import app.maya.appmodels.AppModelLoader
import app.maya.appmodels.MilestoneDef
import app.maya.contracts.ActResult
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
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
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.contracts.WindowInfo
import app.maya.flow.AgentGoal
import app.maya.flow.AgentResult
import app.maya.flow.FlowRuntime
import app.maya.flow.MilestoneAgent
import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.IntentId
import app.maya.flow.FakePrefs
import app.maya.flow.Snapshots
import app.maya.flow.turnCtx
import app.maya.screen.state.VariantEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SCR6 MilestoneAgent acceptance tests: budget, gate, evidence rules, hazards, readback, telemetry. */
class MilestoneAgentTest {
    private val clickable: NodeFlags = Snapshots.flags.copy(clickable = true)
    private val editable: NodeFlags = Snapshots.flags.copy(editable = true, clickable = true)

    /** Inline fake tools: fixed snapshots in order, every call recorded, optional type mismatch. */
    private class FakeTools(private val snaps: MutableList<ScreenSnapshot>) : AgentTools {
        val calls: MutableList<String> = mutableListOf()
        var typeOk: Boolean = true
        var tapOk: Boolean = true
        private var index = 0

        override fun snapshot(ctx: TurnCtx): ScreenSnapshot = snaps[index.coerceAtMost(snaps.lastIndex)]

        override fun tap(node: Node, basis: ScreenSnapshot, ctx: TurnCtx): ActResult {
            calls += "tap:${node.key.v}"
            if (tapOk && index < snaps.lastIndex) index++
            return if (tapOk) ActResult.Done else ActResult.NotPerformed(app.maya.contracts.ActFailure.NOT_FOUND)
        }

        override fun type(node: Node, text: String, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult {
            calls += "type:${node.key.v}"
            if (typeOk && index < snaps.lastIndex) index++
            return if (typeOk) TypeResult.Typed(InputStrategy.SET_TEXT) else TypeResult.Failed(listOf(InputStrategy.SET_TEXT))
        }

        override fun launch(uri: String, basis: ScreenSnapshot, ctx: TurnCtx): ActResult {
            calls += "launch:$uri"
            if (index < snaps.lastIndex) index++
            return ActResult.Done
        }

        override fun read(node: Node, basis: ScreenSnapshot): String {
            calls += "read:${node.key.v}"
            return node.text
        }
    }

    /** Inline fake confirm port returning a fixed result. */
    private class FakeConfirmPort(private val result: ConfirmResult) : ConfirmPort {
        var calls: Int = 0
            private set

        override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult {
            calls++
            return result
        }
    }

    /** Inline fake telemetry recording only the event names. */
    private class FakeTelemetry2 : Telemetry {
        val events: MutableList<TelemetryEvent> = mutableListOf()
        override fun emit(e: TelemetryEvent) {
            events += e
        }
        fun names(): List<String> = events.mapNotNull { (it as? app.maya.telemetry.FlowTelemetryEvent)?.event }
    }

    /** Inline runtime wiring the fakes above. */
    private class AgentRuntime(
        override val screen: ScreenPort = SnapshotScreen(
            mutableListOf(Snapshots.snapshot(listOf(Snapshots.node(0, viewId = "home_bar", text = "Home"))))
        ),
        override val confirm: ConfirmPort = FakeConfirmPort(ConfirmResult.Yes),
        override val telemetry: Telemetry = FakeTelemetry2(),
        override val prefs: AccountPrefsPort = FakePrefs(AccountPrefsData()),
    ) : FlowRuntime {
        override val agent: MilestoneAgent? = null
        override val lang: Lang = Lang.EN
    }

    /** Minimal screen port returning the first snapshot and recording actions. */
    private class SnapshotScreen(private val snaps: MutableList<ScreenSnapshot>) : ScreenPort {
        val actions: MutableList<UiAction> = mutableListOf()
        override fun snapshot(ctx: TurnCtx): ScreenSnapshot = snaps.first()
        override fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult {
            actions += a
            return ActResult.Done
        }
        override fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot? = null
        override fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot = snaps.first()
        override fun type(field: NodeKey?, text: String, plan: List<InputStrategy>, basis: ScreenSnapshot, ctx: TurnCtx): TypeResult =
            TypeResult.Typed(InputStrategy.SET_TEXT)
        override fun screenshot(ctx: TurnCtx): ByteArray? = null
    }


    private fun snap(
        vararg nodes: Node,
        seq: Long = 1L,
        windows: List<WindowInfo> = listOf(Snapshots.window()),
    ): ScreenSnapshot = Snapshots.snapshot(nodes.toList(), windows = windows, seq = seq)

    private fun node(
        key: Int,
        viewId: String,
        text: String = "",
        flags: NodeFlags = Snapshots.flags,
        parent: Int? = null,
    ): Node = Snapshots.node(key, viewId = viewId, text = text, flags = flags, bounds = Rect(0, 0, 300, 300), parent = parent)

    private fun model(
        agentAllowed: Boolean,
        budget: Int,
        steps: String = """[{"id": "tap_target", "op": "tap", "target": "@target"}]""",
        reached: String = """[{"selector": "@target", "visible": true}]""",
        blocked: List<String> = emptyList(),
        confirmBefore: List<String> = emptyList(),
        extraSelectors: String = "",
        typeValue: String = "hello",
    ): AppModel = AppModelLoader.parse(
        """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "selectors": {
            "home_bar": "id:home_bar",
            "target": "id:target",
            "field": "id:field",
            "safe_row": "id:safe_row",
            "blocked_button": "id:blocked_button",
            "danger_button": "id:danger_button"
            $extraSelectors
          },
          "states": [
            { "id": "home", "allOf": [{ "selector": "@home_bar" }] }
          ],
          "traps": [],
          "gestureOnly": [],
          "hazards": {
            "blocked": [${blocked.joinToString(",") { "\"$it\"" }}],
            "confirmBefore": [${confirmBefore.joinToString(",") { "\"$it\"" }}],
            "irreversible": [], "neverDismiss": [], "requireYesFor": []
          },
          "fixtures": ["home"],
          "flows": [{
            "id": "do_it",
            "description": "Do the thing",
            "slots": [{"name": "RIDE", "type": "string"}],
            "steps": $steps,
            "milestones": [{
              "id": "m_reach", "reached": $reached, "steps": [],
              "agentAllowed": $agentAllowed, "agentBudget": $budget
            }],
            "postconditions": [{ "id": "p", "allOf": [{ "selector": "@target" }], "evidence": "screen" }]
          }]
        }
        """.trimIndent(),
        "demo_app",
    )

    private fun milestone(m: AppModel): MilestoneDef = m.flows.single().milestones.single()

    private fun goal(m: MilestoneDef): AgentGoal = AgentGoal(IntentId.OPEN_APP, m.id, emptyMap())

    private fun variantEnv(oem: String? = null, appVersion: String? = null): VariantEnvironment =
        VariantEnvironment(oem = oem, appVersion = appVersion)

    // ---- 1. milestone without agentAllowed is refused -----------------------------------------

    @Test
    fun milestoneWithoutAgentAllowedIsRefused() {
        val m = model(agentAllowed = false, budget = 4)
        val tools = FakeTools(mutableListOf(snap(node(0, "home_bar", "Home"), node(1, "target", "Done", clickable), seq = 2L)))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertEquals(AgentResult.GaveUp("agent_not_allowed"), result)
        assertTrue(tools.calls.isEmpty())
    }

    // ---- 2. budget is at most agentBudget, then GaveUp ----------------------------------------

    @Test
    fun stopsAfterTheBudgetIsSpentWithoutReaching() {
        val m = model(agentAllowed = true, budget = 2,
            steps = """[{"id": "t1", "op": "tap", "target": "@target"}, {"id": "t2", "op": "tap", "target": "@field"}]""")
        val stale = snap(node(0, "home_bar", "Home"), node(1, "target", "", clickable), node(2, "field", "", clickable), seq = 1L)
        val tools = FakeTools(mutableListOf(stale, stale.copy(seq = 2L), stale.copy(seq = 3L), stale.copy(seq = 4L)))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertEquals(AgentResult.GaveUp("budget"), result)
        assertEquals(2, tools.calls.size)
    }

    // ---- 3. optional step is never proof ------------------------------------------------------

    @Test
    fun optionalStepIsNeverEvidence() {
        val m = model(
            agentAllowed = true,
            budget = 1,
            steps = """[{"id": "opt_tap", "op": "tap", "target": "@target", "skipIfMissingSlot": "RIDE"}]""",
            reached = """[{"selector": "@target", "visible": true}]""",
        )
        val tools = FakeTools(mutableListOf(snap(node(0, "home_bar", "Home"), node(1, "target", "Done", clickable), seq = 2L)))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertTrue(result is AgentResult.GaveUp)
        assertTrue(tools.calls.isEmpty())
    }

    // ---- 4. empty/absent text is never evidence; fresh snapshot after action is ----------------

    @Test
    fun emptyTextMatchOnFreshSnapshotIsNotEvidence() {
        val m = model(agentAllowed = true, budget = 1)
        val noText = snap(node(0, "home_bar", "Home"), node(1, "target", "", clickable), seq = 2L)
        val tools = FakeTools(mutableListOf(noText, noText.copy(seq = 3L)))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertEquals(AgentResult.GaveUp("budget"), result)
    }

    @Test
    fun staleSnapshotEvidenceIsRejected() {
        val m = model(agentAllowed = true, budget = 1)
        val empty = snap(node(0, "home_bar", "Home"), node(1, "target", "", clickable), seq = 1L)
        // The snapshot after the tap shows the text but repeats seq 1, so it is not newer than the basis.
        val shown = empty.copy(seq = 1L, nodes = listOf(node(0, "home_bar", "Home"), node(1, "target", "Done", clickable)))
        val tools = FakeTools(mutableListOf(empty, shown))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertTrue(result is AgentResult.GaveUp)
    }
    @Test
    fun freshSnapshotAfterLastActionReaches() {
        val m = model(agentAllowed = true, budget = 1)
        val before = snap(node(0, "home_bar", "Home"), node(1, "target", "", clickable), seq = 1L)
        val after = before.copy(seq = 2L, nodes = listOf(node(0, "home_bar", "Home"), node(1, "target", "Done", clickable)))
        val tools = FakeTools(mutableListOf(before, after))
        val telemetry = FakeTelemetry2()
        val result = DefaultMilestoneAgent(tools, variantEnv())
            .reach(milestone(m), m, goal(milestone(m)), AgentRuntime(telemetry = telemetry), turnCtx())
        assertEquals(AgentResult.Reached, result)
        assertEquals(listOf("tap:1"), tools.calls)
        assertTrue(telemetry.names().contains("AGENT_SUCCESS"))
    }

    // ---- 5. blocked selector is never tapped; confirmBefore without YES -> no action -----------

    @Test
    fun blockedSelectorIsNeverTapped() {
        val m = model(agentAllowed = true, budget = 1, blocked = listOf("@blocked_button"),
            steps = """[{"id": "tap_row", "op": "tap", "target": "@safe_row"}]""",
            reached = """[{"selector": "@target", "visible": true}]""")
        val s = snap(
            node(0, "home_bar", "Home"),
            node(1, "safe_row", "Row", clickable),
            node(2, "blocked_button", "Delete", clickable, parent = 1),
            node(3, "target", "", clickable),
            seq = 2L,
        )
        val tools = FakeTools(mutableListOf(s, s.copy(seq = 3L)))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertTrue(result is AgentResult.GaveUp)
        assertTrue(tools.calls.isEmpty())
    }
    @Test
    fun confirmBeforeWithoutYesPerformsNoAction() {
        val m = model(agentAllowed = true, budget = 1, confirmBefore = listOf("@danger_button"),
            steps = """[{"id": "tap_danger", "op": "tap", "target": "@danger_button"}]""",
            reached = """[{"selector": "@danger_button", "visible": true}]""")
        val s = snap(node(0, "home_bar", "Home"), node(1, "danger_button", "", clickable), seq = 2L)
        val tools = FakeTools(mutableListOf(s, s.copy(seq = 3L, nodes = listOf(node(0, "home_bar", "Home"), node(1, "danger_button", "Pay", clickable)))))
        val confirm = FakeConfirmPort(ConfirmResult.No)
        val result = DefaultMilestoneAgent(tools, variantEnv())
            .reach(milestone(m), m, goal(milestone(m)), AgentRuntime(confirm = confirm), turnCtx())
        assertEquals(AgentResult.GaveUp("hazard"), result)
        assertTrue(tools.calls.isEmpty())
        assertEquals(1, confirm.calls)
    }

    // ---- 6. type verified by readback; mismatch is no evidence ---------------------------------

    @Test
    fun typedTextVerifiedByReadbackReaches() {
        val m = model(agentAllowed = true, budget = 1, typeValue = "hello",
            steps = """[{"id": "t", "op": "type", "target": "@field", "value": "hello"}]""",
            reached = """[{"selector": "@field", "visible": true}]""")
        val before = snap(node(0, "home_bar", "Home"), node(1, "field", "", editable), seq = 1L)
        val after = before.copy(seq = 2L, nodes = listOf(node(0, "home_bar", "Home"), node(1, "field", "hello", editable)))
        val tools = FakeTools(mutableListOf(before, after))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertEquals(AgentResult.Reached, result)
        assertEquals(listOf("type:1"), tools.calls)
    }

    @Test
    fun readbackMismatchYieldsNoEvidence() {
        val m = model(agentAllowed = true, budget = 1, typeValue = "hello",
            steps = """[{"id": "t", "op": "type", "target": "@field", "value": "hello"}]""",
            reached = """[{"selector": "@field", "visible": true}]""")
        val before = snap(node(0, "home_bar", "Home"), node(1, "field", "", editable), seq = 1L)
        val after = before.copy(seq = 2L, nodes = listOf(node(0, "home_bar", "Home"), node(1, "field", "", editable)))
        val tools = FakeTools(mutableListOf(before, after)).also { it.typeOk = false }
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertEquals(AgentResult.GaveUp("budget"), result)
    }

    // ---- 7. unevidenced stop is GaveUp, never Reached -----------------------------------------

    @Test
    fun stopWithoutEvidenceIsGaveUpNeverReached() {
        val m = model(agentAllowed = true, budget = 4,
            steps = """[{"id": "t", "op": "tap", "target": "@target"}]""",
            reached = """[{"selector": "@target", "visible": true}]""")
        val s = snap(node(0, "home_bar", "Home"), node(1, "target", "", clickable), seq = 2L)
        val tools = FakeTools(mutableListOf(s, s.copy(seq = 3L), s.copy(seq = 4L)))
        val result = DefaultMilestoneAgent(tools, variantEnv()).reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertTrue(result is AgentResult.GaveUp)
    }

    // ---- 8. telemetry contains only enum/ids (no text) -----------------------------------------

    @Test
    fun telemetryEventsContainOnlyIdsAndEnums() {
        val m = model(agentAllowed = true, budget = 1)
        val before = snap(node(0, "home_bar", "Home"), node(1, "target", "", clickable), seq = 1L)
        val after = before.copy(seq = 2L, nodes = listOf(node(0, "home_bar", "Home"), node(1, "target", "Done", clickable)))
        val telemetry = FakeTelemetry2()
        DefaultMilestoneAgent(FakeTools(mutableListOf(before, after)), variantEnv())
            .reach(milestone(m), m, goal(milestone(m)), AgentRuntime(telemetry = telemetry), turnCtx())
        val names = telemetry.names()
        assertEquals(listOf("AGENT_CALL", "AGENT_SUCCESS"), names)
        for (event in telemetry.events) {
            val flow = event as app.maya.telemetry.FlowTelemetryEvent
            assertNotNull(flow.milestoneId)
            assertEquals("m_reach", flow.milestoneId.v)
            assertEquals("demo_app", flow.modelId.v)
            assertTrue(flow.stateId.v == "home" || flow.stateId.v == "unknown")
        }
    }

    // ---- 9. evidence helper freshness and optional rules --------------------------------------

    @Test
    fun evidenceFreshnessRequiresSeqAfterLastAction() {
        val s = snap(node(0, "home_bar", "Home"), node(1, "target", "Done"), seq = 5L)
        assertTrue(AgentEvidence.isFresh(s, 4L))
        assertTrue(!AgentEvidence.isFresh(s, 5L))
    }

    // ---- 10. RuntimeAgentTools launch/read over the runtime ports ------------------------------

    @Test
    fun runtimeAgentToolsReadReturnsNodeTextWithoutSideEffect() {
        val s = snap(node(0, "home_bar", "Home"), node(1, "target", "Fare 120", clickable))
        val tools = RuntimeAgentTools(AgentRuntime())
        val target = s.nodes.first { it.viewId == "target" }
        assertEquals("Fare 120", tools.read(target, s))
    }

    @Test
    fun runtimeAgentToolsLaunchOpensUri() {
        val s = snap(node(0, "home_bar", "Home"))
        val screen = SnapshotScreen(mutableListOf(Snapshots.snapshot(listOf(Snapshots.node(0, viewId = "home_bar", text = "Home")))))
        val tools = RuntimeAgentTools(AgentRuntime(screen = screen))
        assertEquals(ActResult.Done, tools.launch("demo://open", s, turnCtx()))
        assertEquals(listOf<UiAction>(UiAction.OpenUri("demo://open")), screen.actions)
    }

    @Test
    fun refusedMilestoneEmitsNoAgentCall() {
        val m = model(agentAllowed = false, budget = 4)
        val telemetry = FakeTelemetry2()
        val tools = FakeTools(mutableListOf(snap(node(0, "home_bar", "Home"), node(1, "target", "Done", clickable))))
        val result = DefaultMilestoneAgent(tools, variantEnv())
            .reach(milestone(m), m, goal(milestone(m)), AgentRuntime(telemetry = telemetry), turnCtx())
        assertEquals(AgentResult.GaveUp("agent_not_allowed"), result)
        assertTrue(!telemetry.names().contains("AGENT_CALL"))
        assertTrue(!telemetry.names().contains("AGENT_SUCCESS"))
    }

    // ---- 11. OEM variant drives the agent plan and its evidence --------------------------------

    /** Model whose only matching home bar is the `oneplus` variant's `@home_bar` override. */
    private fun oemVariantModel(): AppModel = AppModelLoader.parse(
        """
        {
          "id": "demo_app",
          "displayName": "Demo App",
          "packages": ["com.demo.app"],
          "selectors": {
            "home_bar": "id:home_bar",
            "target": "id:target",
            "blocked_button": "id:blocked_button"
          },
          "variants": [{
            "key": "oneplus",
            "oem": "OnePlus",
            "selectorsOverride": { "home_bar": "id:oneplus_home_bar", "target": "id:oneplus_target" }
          }],
          "states": [{ "id": "home", "allOf": [{ "selector": "@home_bar" }] }],
          "traps": [],
          "gestureOnly": [],
          "hazards": {
            "blocked": ["@blocked_button"], "confirmBefore": [],
            "irreversible": [], "neverDismiss": [], "requireYesFor": []
          },
          "fixtures": ["home"],
          "flows": [{
            "id": "do_it",
            "description": "Do the thing",
            "slots": [],
            "steps": [{"id": "tap_target", "op": "tap", "target": "@target"}],
            "milestones": [{
              "id": "m_reach", "reached": [{"selector": "@target", "visible": true}],
              "steps": [], "agentAllowed": true, "agentBudget": 4
            }],
            "postconditions": [{ "id": "p", "allOf": [{ "selector": "@target" }], "evidence": "screen" }]
          }]
        }
        """.trimIndent(),
        "demo_app",
    )

    @Test
    fun agentPlanFindsVariantSpecificSelectorWhenEnvMatchesOem() {
        val m = oemVariantModel()
        val snap = snap(node(0, "oneplus_home_bar", "Home"), node(1, "oneplus_target", "Done", clickable), seq = 2L)
        val variant = goal(milestone(m))
        assertEquals(
            AgentAction.Tap(snap.nodes.first { it.viewId == "oneplus_target" }, "@target"),
            AgentPlan(m, milestone(m), variant, variantEnv(oem = "OnePlus")).next(snap),
        )
        // A non-matching device keeps the base selectors, which match nothing here.
        assertTrue(AgentPlan(m, milestone(m), variant, variantEnv(oem = "Pixel")).next(snap) == null)
    }

    @Test
    fun agentReachesMilestoneOnlyWithMatchingOemEnv() {
        val m = oemVariantModel()
        val before = snap(node(0, "oneplus_home_bar", "Home"), node(1, "oneplus_target", "", clickable), seq = 1L)
        val after = before.copy(seq = 2L, nodes = listOf(
            node(0, "oneplus_home_bar", "Home"), node(1, "oneplus_target", "Done", clickable),
        ))
        val matched = FakeTools(mutableListOf(before, after))
        val result = DefaultMilestoneAgent(matched, variantEnv(oem = "OnePlus"))
            .reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertEquals(AgentResult.Reached, result)
        assertEquals(listOf("tap:1"), matched.calls)
        // Without the matching env the variant override is inert: no target, no action, no evidence.
        val base = FakeTools(mutableListOf(before, after))
        val unmatched = DefaultMilestoneAgent(base, variantEnv(oem = "Pixel"))
            .reach(milestone(m), m, goal(milestone(m)), AgentRuntime(), turnCtx())
        assertTrue(unmatched is AgentResult.GaveUp)
        assertTrue(base.calls.isEmpty())
    }
}
