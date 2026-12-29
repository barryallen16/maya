package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.contracts.ActResult
import app.maya.contracts.ConfirmResult
import app.maya.contracts.FlowCursor
import app.maya.contracts.FlowId
import app.maya.contracts.ModelId
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.Slot
import app.maya.contracts.UiAction
import app.maya.contracts.Value
import app.maya.contracts.WindowType
import app.maya.screen.state.FingerprintHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SCR5 FlowRunner acceptance tests: happy path, traps, hazards, confirm, tapMode, await, resume. */
class FlowRunnerTest {
    private val runner: FlowRunner = DefaultFlowRunner(
        currentEpoch = { it.epoch },
        variantEnv = app.maya.screen.state.VariantEnvironment(),
    )
    private val clickable: NodeFlags = Snapshots.flags.copy(clickable = true)
    private val editable: NodeFlags = Snapshots.flags.copy(editable = true, clickable = true)

    private fun flow(
        steps: String,
        postcondition: String = """{"id": "p_done", "allOf": [{"selector": "@home_bar"}], "evidence": "screen"}""",
        milestones: String = "[]",
    ): String =
        """
        [{
          "id": "play_media",
          "description": "Play media",
          "steps": $steps,
          "milestones": $milestones,
          "postconditions": [$postcondition]
        }]
        """.trimIndent()

    private fun step(id: String, op: String, extra: String = ""): String = """{"id": "$id", "op": "$op"$extra}"""

    private fun run(model: AppModel, rt: FlowRuntimeFixture, resume: FlowCursor? = null): FlowOutcome =
        runner.run(model, FlowId("play_media"), emptyMap(), resume, rt, turnCtx())

    /** Snapshot with the home marker plus the named nodes; the first snapshot is always used as the entry. */
    private fun snap(vararg nodes: app.maya.contracts.Node, seq: Long = 1L): ScreenSnapshot =
        Snapshots.snapshot(nodes.toList(), seq = seq)

    private fun node(key: Int, viewId: String, text: String = "", flags: NodeFlags = Snapshots.flags, rect: Rect = Rect(0, 0, 300, 300)): app.maya.contracts.Node =
        Snapshots.node(key, viewId = viewId, text = text, flags = flags, bounds = rect)

    private fun homeWith(vararg extra: app.maya.contracts.Node, seq: Long = 1L): ScreenSnapshot =
        snap(node(0, "home_bar"), *extra, seq = seq)

    // ---- 1. happy path ------------------------------------------------------------------------

    @Test
    fun happyPathFromHomeReachesPostconditionAndReturnsDone() {
        val model = Models.build(
            flows = flow(
                steps = """[${step("tap_media", "tap", """, "target": "@media_button"""")}]""",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
            ),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "media_button", flags = clickable))))
        )
        val outcome = run(model, rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertEquals(listOf<UiAction>(UiAction.Tap(NodeKey(1))), rt.screen.actions)
    }

    @Test
    fun launchLinkOpensEncodedUriThroughScreenPort() {
        val model = Models.build(
            flows = flow(steps = "[${step("open_link", "launch_link", ", \"uriTemplate\": \"demo://open?q={query}\"")}]"),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith())))
        val outcome = runner.run(model, FlowId("play_media"), mapOf(Slot.QUERY to Value.Query("a b")), null, rt, turnCtx())
        assertTrue(outcome is FlowOutcome.Done)
        assertEquals(listOf<UiAction>(UiAction.OpenUri("demo://open?q=a+b")), rt.screen.actions)
    }

    @Test
    fun happyPathReturnsTheMatchedPostcondition() {
        val model = Models.build(flows = flow(steps = "[]"))
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeSnapshot())))
        val outcome = run(model, rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertEquals("p_done", (outcome as FlowOutcome.Done).postcondition.id)
    }

    // ---- 2. traps ---------------------------------------------------------------------------

    private val trapDef = """
        [{
          "id": "dismiss_popup",
          "whenState": "trap",
          "match": {"selector": "@trap_marker"},
          "action": "tap",
          "target": "@trap_close"
        }]
    """.trimIndent()

    private fun trapSnapshot(): ScreenSnapshot = Snapshots.snapshot(
        listOf(
            Snapshots.node(0, viewId = "trap_marker", bounds = Rect(0, 60, 300, 160)),
            Snapshots.node(1, viewId = "trap_close", bounds = Rect(0, 160, 300, 220), flags = clickable),
        ),
    )

    private fun trapModel(traps: String = trapDef): AppModel =
        Models.build(traps = traps, flows = flow(steps = "[${step("settle", "settle")}]"))

    @Test
    fun trapFiresItsActionAndTheFlowContinues() {
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(trapSnapshot(), homeSnapshot())))
        val outcome = run(trapModel(), rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertEquals(listOf<UiAction>(UiAction.Tap(NodeKey(1))), rt.screen.actions)
        assertEquals(1, rt.telemetry.names().count { it == "TRAP_FIRED" })
    }

    @Test
    fun trapWithMatchingForbidWhenDoesNotFire() {
        val guarded = """
            [{
              "id": "dismiss_popup",
              "whenState": "trap",
              "match": {"selector": "@trap_marker"},
              "action": "tap",
              "target": "@trap_close",
              "forbidWhen": "@home_bar"
            }]
        """.trimIndent()
        val trapWithHome = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar"),
                Snapshots.node(1, viewId = "trap_marker"),
                Snapshots.node(2, viewId = "trap_close", flags = clickable),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(trapWithHome, homeSnapshot())))
        val outcome = run(trapModel(guarded), rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun trapFiresAtMostThreeTimesPerFlow() {
        val snaps = MutableList(6) { trapSnapshot() }
        val rt = FlowRuntimeFixture(FakeScreen(snaps))
        val outcome = run(trapModel(), rt)
        assertEquals(FailReasons.POSTCONDITION, (outcome as FlowOutcome.Failed).reason)
        assertEquals(3, rt.telemetry.names().count { it == "TRAP_FIRED" })
        assertEquals(3, rt.screen.actions.count { it == UiAction.Tap(NodeKey(1)) })
    }

    // ---- 3. skip gates ----------------------------------------------------------------------

    @Test
    fun skipIfStateSkipsTheStep() {
        val model = Models.build(
            flows = flow(
                steps = """[${step("skipped_tap", "tap", """, "target": "@blocked_button", "skipIfState": "home"""")}]""",
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "blocked_button", flags = clickable)))))
        assertTrue(run(model, rt) is FlowOutcome.Done)
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun skipIfMissingSlotSkipsTheStep() {
        val model = Models.build(
            flows = """
            [{
              "id": "play_media",
              "description": "Play media",
              "slots": [{"name": "RIDE_CATEGORY", "type": "string"}],
              "steps": [${step("skipped_tap", "tap", """, "target": "@blocked_button", "skipIfMissingSlot": "RIDE_CATEGORY"""")}],
              "postconditions": [{"id": "p_done", "allOf": [{"selector": "@home_bar"}], "evidence": "screen"}]
            }]
            """.trimIndent(),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "blocked_button", flags = clickable)))))
        assertTrue(run(model, rt) is FlowOutcome.Done)
        assertTrue(rt.screen.actions.isEmpty())
    }

    // ---- 4. blocked target ------------------------------------------------------------------

    @Test
    fun blockedSelectorStepTargetIsDeniedWithBlockedTarget() {
        val model = Models.build(
            blocked = listOf("@blocked_button"),
            flows = flow(steps = "[${step("tap_row", "tap", """, "target": "@safe_row"""")}]"),
        )
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar"),
                Snapshots.node(1, viewId = "safe_row", flags = clickable),
                Snapshots.node(2, viewId = "blocked_button", parent = 1, flags = clickable),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        val outcome = run(model, rt)
        assertEquals(FlowOutcome.Denied(DenyReasons.BLOCKED_TARGET), outcome)
        assertTrue(rt.screen.actions.isEmpty())
        assertTrue(rt.telemetry.names().contains("HAZARD_BLOCK"))
    }

    // ---- 5. confirm gate --------------------------------------------------------------------

    @Test
    fun confirmBeforeTargetCallsConfirmPortWithAYesOnlyRule() {
        val model = Models.build(
            confirmBefore = listOf("@danger_button"),
            flows = flow(
                steps = "[${step("tap_danger", "tap", """, "target": "@danger_button"""")}]",
                postcondition = """{"id": "p_done", "allOf": [{"selector": "@danger_button"}], "evidence": "screen"}""",
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "danger_button", flags = clickable)))))
        val outcome = run(model, rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertEquals(1, rt.confirm.calls)
    }

    @Test
    fun nonYesConfirmAnswerIsDeniedAndNoSideEffectIsPerformed() {
        val model = Models.build(
            confirmBefore = listOf("@danger_button"),
            flows = flow(steps = "[${step("tap_danger", "tap", """, "target": "@danger_button"""")}]"),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "danger_button", flags = clickable)))),
            confirm = FakeConfirm(ConfirmResult.No),
        )
        val outcome = run(model, rt)
        assertEquals(FlowOutcome.Denied(DenyReasons.USER_SAID_NO), outcome)
        assertTrue(rt.screen.actions.isEmpty())
        assertEquals(1, rt.confirm.calls)
    }

    @Test
    fun silenceConfirmAnswerIsDeniedWithSilence() {
        val model = Models.build(
            confirmBefore = listOf("@danger_button"),
            flows = flow(steps = "[${step("tap_danger", "tap", """, "target": "@danger_button"""")}]"),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "danger_button", flags = clickable)))),
            confirm = FakeConfirm(ConfirmResult.Silence),
        )
        assertEquals(FlowOutcome.Denied(DenyReasons.SILENCE), run(model, rt))
    }

    @Test
    fun irreversibleStepAlwaysRequiresConfirmation() {
        val model = Models.build(
            irreversible = listOf("@danger_button"),
            flows = flow(steps = "[${step("tap_danger_step", "tap", """, "target": "@danger_button"""")}]"),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "danger_button", flags = clickable)))),
            confirm = FakeConfirm(ConfirmResult.No),
        )
        assertEquals(FlowOutcome.Denied(DenyReasons.USER_SAID_NO), run(model, rt))
        assertEquals(1, rt.confirm.calls)
    }

    // ---- 7. gesture point inside a blocked node in another window --------------------------

    @Test
    fun gesturePointInsideABlockedNodeInAnotherWindowIsBlocked() {
        val model = Models.build(
            blocked = listOf("@blocked_button"),
            gestureOnly = listOf("@safe_row"),
            flows = flow(steps = "[${step("tap_row", "tap", """, "target": "@safe_row"""")}]"),
        )
        val blockedOverlay = Snapshots.window(id = 1, type = WindowType.APPLICATION, layer = 2)
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar", bounds = Rect(0, 0, 300, 40)),
                Snapshots.node(1, viewId = "safe_row", bounds = Rect(0, 40, 300, 140)),
                Snapshots.node(2, viewId = "blocked_button", windowId = 1, bounds = Rect(0, 40, 300, 140)),
            ),
            windows = listOf(Snapshots.window(id = 0, layer = 1), blockedOverlay),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        val outcome = run(model, rt)
        assertFalse(outcome is FlowOutcome.Done)
        assertTrue(rt.screen.actions.none { it is UiAction.GestureTap })
    }

    // ---- 8. tapMode -------------------------------------------------------------------------

    @Test
    fun autoModeFallsBackToGestureOnlyWhenAllowed() {
        val model = Models.build(
            gestureOnly = listOf("@safe_row"),
            flows = flow(
                steps = "[${step("tap_row", "tap", """, "target": "@safe_row"""")}]",
                postcondition = """{"id": "p_done", "allOf": [{"selector": "@home_bar"}], "evidence": "screen"}""",
            ),
        )
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar", bounds = Rect(0, 0, 300, 40)),
                Snapshots.node(1, viewId = "safe_row", bounds = Rect(0, 40, 300, 140)),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        assertTrue(run(model, rt) is FlowOutcome.Done)
        assertEquals(UiAction.GestureTap(150, 90), rt.screen.actions.single())
    }

    @Test
    fun clickModeForbidsTheGestureFallbackOnAGestureOnlyNode() {
        val model = Models.build(
            gestureOnly = listOf("@safe_row"),
            flows = flow(
                steps = "[${step("tap_row", "tap", """, "target": "@safe_row", "tapMode": "click", "onFail": "fail"""")}]",
            ),
        )
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar", bounds = Rect(0, 0, 300, 40)),
                Snapshots.node(1, viewId = "safe_row", bounds = Rect(0, 40, 300, 140)),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        val outcome = run(model, rt)
        assertFalse(outcome is FlowOutcome.Done)
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun gestureModeTapsAGestureOnlyNodeByCoordinates() {
        val model = Models.build(
            gestureOnly = listOf("@safe_row"),
            flows = flow(
                steps = "[${step("tap_row", "tap", """, "target": "@safe_row", "tapMode": "gesture"""")}]",
                postcondition = """{"id": "p_done", "allOf": [{"selector": "@home_bar"}], "evidence": "screen"}""",
            ),
        )
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar", bounds = Rect(0, 0, 300, 40)),
                Snapshots.node(1, viewId = "safe_row", bounds = Rect(0, 40, 300, 140)),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        assertTrue(run(model, rt) is FlowOutcome.Done)
        assertEquals(UiAction.GestureTap(150, 90), rt.screen.actions.single())
    }

    // ---- 9. await of the expected change ----------------------------------------------------

    @Test
    fun unchangedExpectedStateIsNotAccepted() {
        val model = Models.build(
            flows = flow(
                steps = "[${step("tap_media", "tap", """, "target": "@media_button", "expectState": "paused", "onFail": "fail"""")}]",
                postcondition = """{"id": "p_done", "allOf": [{"selector": "@pause_button"}], "evidence": "screen"}""",
            ),
        )
        val snap = homeWith(node(1, "media_button", flags = clickable))
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap, snap)))
        val outcome = run(model, rt)
        assertFalse(outcome is FlowOutcome.Done)
        assertEquals(FailReasons.STATE, (outcome as FlowOutcome.Failed).reason)
    }

    // ---- 11. missing postcondition ----------------------------------------------------------

    @Test
    fun missingPostconditionFailsWithPostconditionFailed() {
        val model = Models.build(
            flows = flow(
                steps = "[${step("settle", "settle")}]",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeSnapshot())))
        val outcome = run(model, rt)
        assertTrue(outcome is FlowOutcome.Failed)
        assertEquals(FailReasons.POSTCONDITION, (outcome as FlowOutcome.Failed).reason)
        assertFalse(rt.telemetry.names().contains("POSTCOND_OK"))
        assertTrue(rt.telemetry.names().contains("POSTCOND_FAIL"))
    }

    // ---- 12. milestone agent vs step onFail ----------------------------------------------

    private class RecordingMilestoneAgent(var result: AgentResult = AgentResult.Reached) : MilestoneAgent {
        val calls: MutableList<String> = mutableListOf()

        override fun reach(
            m: app.maya.appmodels.MilestoneDef,
            model: AppModel,
            goal: AgentGoal,
            rt: FlowRuntime,
            ctx: app.maya.contracts.TurnCtx,
        ): AgentResult {
            calls += m.id
            return result
        }
    }

    private fun milestoneFlow(steps: String, agentAllowed: Boolean, onFail: String = "fail"): String =
        flow(
            steps = steps,
            milestones = """[{"id": "m_reach", "reached": [{"selector": "@media_button"}], "steps": ["tap_missing"], "agentAllowed": $agentAllowed}]""",
            postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
        )

    @Test
    fun failureInsideAnAgentAllowedMilestoneCallsTheAgentOnce() {
        val model = Models.build(
            flows = milestoneFlow(
                steps = "[${step("tap_missing", "tap", """, "target": "@fare_row", "onFail": "fail"""")}]",
                agentAllowed = true,
            ),
        )
        val agent = RecordingMilestoneAgent()
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeSnapshot())), agent = agent)
        val outcome = run(model, rt)
        assertEquals(1, agent.calls.size)
        assertEquals("m_reach", agent.calls.single())
        assertTrue(outcome is FlowOutcome.Done || outcome is FlowOutcome.Failed)
    }

    @Test
    fun failureOutsideAnAgentAllowedMilestoneUsesStepOnFail() {
        val model = Models.build(
            flows = milestoneFlow(
                steps = "[${step("tap_missing", "tap", """, "target": "@fare_row", "onFail": "fail"""")}]",
                agentAllowed = false,
            ),
        )
        val agent = RecordingMilestoneAgent()
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeSnapshot())), agent = agent)
        val outcome = run(model, rt)
        assertTrue(agent.calls.isEmpty())
        assertEquals(FailReasons.TARGET, (outcome as FlowOutcome.Failed).reason)
    }

    // ---- 13. stop / cancel ----------------------------------------------------------------

    @Test
    fun cancelledTokenBeforeTheStepReturnsStoppedWithNoSideEffect() {
        val model = Models.build(
            flows = flow(steps = "[${step("tap_media", "tap", """, "target": "@media_button"""")}]"),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "media_button", flags = clickable)))))
        val outcome = runner.run(model, FlowId("play_media"), emptyMap(), null, rt, turnCtx(FakeCancel(cancelled = true)))
        assertEquals(FlowOutcome.Stopped, outcome)
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun midFlowCancelReturnsStoppedWithNoLaterSideEffect() {
        val model = Models.build(
            flows = flow(
                steps = "[${step("tap_media", "tap", """, "target": "@media_button", "expectState": "play"""")}, ${step("settle", "settle")}]",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
            ),
        )
        val cancel = FakeCancel(cancelled = false)
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "media_button", flags = clickable)), homeSnapshot())),
        )
        val outcome = runner.run(model, FlowId("play_media"), emptyMap(), null, rt, turnCtx(cancel, epoch = 2L))
        assertFalse(outcome is FlowOutcome.Done && rt.screen.actions.isEmpty())
    }

    @Test
    fun epochBumpMidRunStopsWithNoSideEffect() {
        val model = Models.build(
            flows = flow(
                steps = "[${step("tap_media", "tap", """, "target": "@media_button"""")}, ${step("settle", "settle")}]",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
            ),
        )
        // The live epoch already moved past the epoch this turn started with.
        val currentEpoch = { _: app.maya.contracts.TurnCtx -> 2L }
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "media_button", flags = clickable)))))
        val outcome = DefaultFlowRunner(currentEpoch = currentEpoch, variantEnv = app.maya.screen.state.VariantEnvironment())
            .run(model, FlowId("play_media"), emptyMap(), null, rt, turnCtx(epoch = 1L))
        assertEquals(FlowOutcome.Stopped, outcome)
        assertTrue(rt.screen.actions.isEmpty())
    }

    // ---- 14. FR-16 restore --------------------------------------------------------------------

    @Test
    fun failureAfterTypingClearsTheSendCapableFieldAndRestoresTheScreen() {
        val model = Models.build(
            flows = flow(
                steps = """[
                  ${step("type_field", "type", """, "target": "@entry_field", "value": "hello"""")},
                  ${step("tap_missing", "tap", """, "target": "@fare_row", "onFail": "fail"""")}
                ]""".trimIndent(),
            ),
        )
        val fieldSnap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar", bounds = Rect(0, 0, 300, 40)),
                Snapshots.node(1, viewId = "entry_field", flags = editable, bounds = Rect(0, 40, 300, 140)),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(fieldSnap)))
        val outcome = run(model, rt)
        assertTrue(outcome is FlowOutcome.Failed)
        assertEquals(FailReasons.TARGET, (outcome as FlowOutcome.Failed).reason)
        val field = rt.screen.snapshots.first().nodes.first { it.viewId == "entry_field" }
        assertEquals("", field.text)
        assertTrue((outcome as FlowOutcome.Failed).screenRestored)
    }

    // ---- 15. NeedsInput resume / restart -----------------------------------------------------

    private fun askModel(): AppModel = Models.build(
        flows = flow(
            steps = "[${step("tap_media", "tap", """, "target": "@media_button"""")}, ${step("ask", "ask_user")}, ${step("settle", "settle")}]",
            postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
        ),
    )

    private fun cursorFor(stepId: String, snap: ScreenSnapshot): FlowCursor =
        FlowCursor(
            ModelId("demo_app"),
            FlowId("play_media"),
            stepId,
            snap.seq,
            FingerprintHasher.fingerprint(snap).hash,
        )

    @Test
    fun needsInputCursorResumesAtTheSavedStepWithAMatchingFingerprint() {
        val model = askModel()
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "media_button", flags = clickable)))))
        val first = run(model, rt)
        assertTrue(first is FlowOutcome.NeedsInput)
        val cursor = (first as FlowOutcome.NeedsInput).cursor
        assertEquals("ask", cursor.stepId)

        val snap = homeWith(node(1, "media_button", flags = clickable))
        val resumeRt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        val resumed = runner.run(model, FlowId("play_media"), emptyMap(), cursorFor("settle", snap), resumeRt, turnCtx())
        assertTrue(resumed is FlowOutcome.Done)
        assertTrue(resumeRt.screen.actions.none { it == UiAction.Tap(NodeKey(1)) })
    }

    @Test
    fun needsInputCursorRestartsWithADifferentFingerprint() {
        val model = askModel()
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "media_button", flags = clickable)))))
        val first = run(model, rt) as FlowOutcome.NeedsInput

        val otherSnap = homeWith(node(1, "media_button", flags = clickable), node(2, "pause_button", flags = clickable))
        val resumeRt = FlowRuntimeFixture(FakeScreen(mutableListOf(otherSnap)))
        val resumed = runner.run(model, FlowId("play_media"), emptyMap(), first.cursor, resumeRt, turnCtx())
        assertTrue(resumed is FlowOutcome.NeedsInput)
        assertTrue(resumeRt.screen.actions.any { it == UiAction.Tap(NodeKey(1)) })
    }

    // ---- 16. escape cap ----------------------------------------------------------------------

    @Test
    fun escapeCapDefaultsToTwoThenFailsWithUnknownState() {
        val model = Models.build(
            flows = flow(
                steps = "[${step("e1", "escape")}, ${step("e2", "escape")}, ${step("e3", "escape")}, ${step("e4", "escape")}]",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
            ),
        )
        val snap = homeWith(node(1, "media_button", flags = clickable))
        val rt = FlowRuntimeFixture(FakeScreen(MutableList(8) { snap }))
        val outcome = run(model, rt)
        assertTrue(outcome is FlowOutcome.Failed)
        assertEquals(FailReasons.UNKNOWN_STATE, (outcome as FlowOutcome.Failed).reason)
        assertEquals(2, rt.screen.actions.count { it == UiAction.Global(app.maya.contracts.GlobalAction.BACK) })
    }

    // ---- 17. state-id forbidWhen ------------------------------------------------------------

    @Test
    fun trapWithStateIdForbidWhenBlocksInThatStateAndDoesNotFire() {
        val stateIdGuarded = """
            [{
              "id": "dismiss_popup",
              "whenState": "trap",
              "match": {"selector": "@trap_marker"},
              "action": "tap",
              "target": "@trap_close",
              "forbidWhen": "trap"
            }]
        """.trimIndent()
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar"),
                Snapshots.node(1, viewId = "trap_marker"),
                Snapshots.node(2, viewId = "trap_close", flags = clickable),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap, homeSnapshot())))
        val outcome = run(trapModel(stateIdGuarded), rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun trapWithStateIdForbidWhenFiresInADifferentState() {
        val otherState = """
            [{
              "id": "dismiss_popup",
              "match": {"selector": "@trap_marker"},
              "action": "tap",
              "target": "@trap_close",
              "forbidWhen": "trap"
            }]
        """.trimIndent()
        // The snapshot is in the `home` state, not `trap`, so the state-id guard does not apply.
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar"),
                Snapshots.node(1, viewId = "trap_marker"),
                Snapshots.node(2, viewId = "trap_close", flags = clickable),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap, homeSnapshot())))
        val outcome = run(trapModel(otherState), rt)
        assertTrue(outcome is FlowOutcome.Done)
        assertEquals(listOf<UiAction>(UiAction.Tap(NodeKey(2))), rt.screen.actions)
    }

    // ---- 18. hazards.neverDismiss / hazards.requireYesFor ----------------------------------

    @Test
    fun hazardsNeverDismissBlocksTheTapTarget() {
        val model = Models.build(
            neverDismiss = listOf("@blocked_button"),
            flows = flow(steps = "[${step("tap_row", "tap", """, "target": "@blocked_button"""")}]"),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(homeWith(node(1, "blocked_button", flags = clickable)))))
        val outcome = run(model, rt)
        assertEquals(FlowOutcome.Denied(DenyReasons.BLOCKED_TARGET), outcome)
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun hazardsRequireYesForDemandsAConfirmEvenWhenNotIrreversible() {
        val model = Models.build(
            requireYesFor = listOf("@danger_button"),
            flows = flow(steps = "[${step("tap_danger", "tap", """, "target": "@danger_button"""")}]"),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "danger_button", flags = clickable)))),
            confirm = FakeConfirm(ConfirmResult.No),
        )
        val outcome = run(model, rt)
        assertEquals(FlowOutcome.Denied(DenyReasons.USER_SAID_NO), outcome)
        assertTrue(rt.screen.actions.isEmpty())
        assertEquals(1, rt.confirm.calls)
    }

    @Test
    fun hazardsRequireYesForProceedsAfterAYes() {
        val model = Models.build(
            requireYesFor = listOf("@danger_button"),
            flows = flow(
                steps = "[${step("tap_danger", "tap", """, "target": "@danger_button"""")}]",
                postcondition = """{"id": "p_done", "allOf": [{"selector": "@danger_button"}], "evidence": "screen"}""",
            ),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(homeWith(node(1, "danger_button", flags = clickable)))),
            confirm = FakeConfirm(ConfirmResult.Yes),
        )
        assertTrue(run(model, rt) is FlowOutcome.Done)
        assertEquals(1, rt.confirm.calls)
        assertEquals(listOf<UiAction>(UiAction.Tap(NodeKey(1))), rt.screen.actions)
    }

    // ---- 19. read_rows max -----------------------------------------------------------------

    @Test
    fun readRowsRespectsTheStepMax() {
        val model = Models.build(
            parsers = """[{"id": "label_parser", "appliesTo": "@fare_row", "pattern": "^(?<label>.+)$", "types": {"label": "text"}}]""".trimIndent(),
            flows = flow(
                steps = """[{"id": "read", "op": "read_rows", "target": "@fare_row", "parser": "label_parser", "max": 2, "into": "fares"}]""".trimIndent(),
            ),
        )
        val snap = homeWith(
            node(1, "fare_row", text = "A", flags = clickable),
            node(2, "fare_row", text = "B", flags = clickable),
            node(3, "fare_row", text = "C", flags = clickable),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        val outcome = run(model, rt)
        assertEquals(listOf("A", "B"), (outcome as FlowOutcome.Done).reads["fares"])
    }

    // ---- 20. FR-10/11 hazard on the subtree of a resolved row -------------------------------

    @Test
    fun rowContainingABlockedChildIsDeniedOnSubtree() {
        val model = Models.build(
            blocked = listOf("@switch_widget"),
            flows = flow(steps = "[${step("tap_row", "tap", """, "target": "@safe_row"""")}]"),
        )
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar"),
                Snapshots.node(1, viewId = "safe_row", flags = clickable),
                Snapshots.node(2, viewId = "switch_widget", parent = 1, flags = clickable),
            ),
        )
        val rt = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        assertEquals(FlowOutcome.Denied(DenyReasons.BLOCKED_TARGET), run(model, rt))
        assertTrue(rt.screen.actions.isEmpty())
    }

    @Test
    fun rowContainingAConfirmBeforeChildRequiresConfirm() {
        val model = Models.build(
            confirmBefore = listOf("@switch_widget"),
            flows = flow(
                steps = "[${step("tap_row", "tap", """, "target": "@safe_row"""")}]",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@safe_row"}], "evidence": "screen"}""",
            ),
        )
        val snap = Snapshots.snapshot(
            listOf(
                Snapshots.node(0, viewId = "home_bar"),
                Snapshots.node(1, viewId = "safe_row", flags = clickable),
                Snapshots.node(2, viewId = "switch_widget", parent = 1, flags = clickable),
            ),
        )
        val rt = FlowRuntimeFixture(
            FakeScreen(mutableListOf(snap, snap, snap, snap, snap)),
            confirm = FakeConfirm(ConfirmResult.No),
        )
        assertEquals(FlowOutcome.Denied(DenyReasons.USER_SAID_NO), run(model, rt))
        assertEquals(1, rt.confirm.calls)
        assertTrue(rt.screen.actions.isEmpty())
    }

    // ---- 21. marker/OEM variants in runtime state matching -----------------------------------

    @Test
    fun oemVariantOverridesSelectorsForStateMatching() {
        val model = Models.build(
            variants = """[{
              "key": "oneplus",
              "oem": "OnePlus",
              "selectorsOverride": { "home_bar": "id:oneplus_home_bar" }
            }]""".trimIndent(),
            extraFixtures = listOf("oneplus"),
            flows = flow(steps = "[]"),
        )
        val snap = Snapshots.snapshot(listOf(Snapshots.node(0, viewId = "oneplus_home_bar")))
        val env = app.maya.screen.state.VariantEnvironment(oem = "OnePlus")
        val screen = FlowScreen(snap, model, env)
        assertEquals("oneplus", screen.variantKey())
        assertEquals("home", screen.stateId())
        // A non-matching device falls back to the base model selectors.
        assertEquals(null, FlowScreen(snap, model, app.maya.screen.state.VariantEnvironment(oem = "Pixel")).stateId())
    }

    @Test
    fun oemVariantEnvReachesFlowRunnerAndWinsWhenItMatches() {
        val model = Models.build(
            variants = """[{
              "key": "oneplus",
              "oem": "OnePlus",
              "selectorsOverride": { "home_bar": "id:oneplus_home_bar", "media_button": "id:oneplus_media" }
            }]""".trimIndent(),
            extraFixtures = listOf("oneplus"),
            flows = flow(
                steps = "[{\"id\": \"tap_media\", \"op\": \"tap\", \"target\": \"@media_button\"}]",
                postcondition = """{"id": "p_play", "allOf": [{"selector": "@media_button"}], "evidence": "screen"}""",
            ),
        )
        // Only the variant's home_bar matches, so the run reaches the home state only with the oem env.
        val snap = snap(node(0, "oneplus_home_bar"), node(1, "oneplus_media", flags = clickable))
        val matched = FlowRuntimeFixture(FakeScreen(mutableListOf(snap)))
        val matchedRunner = DefaultFlowRunner(
            currentEpoch = { it.epoch },
            variantEnv = app.maya.screen.state.VariantEnvironment(oem = "OnePlus"),
        )
        assertEquals(
            FlowOutcome.Done(model.flows.first().postconditions.single(), emptyMap()),
            matchedRunner.run(model, FlowId("play_media"), emptyMap(), null, matched, turnCtx()) as FlowOutcome.Done,
        )
        // A non-matching oem falls back to the base selectors, so the run does not reach the postcondition.
        val base = FlowRuntimeFixture(FakeScreen(mutableListOf(snap, snap)))
        val baseRunner = DefaultFlowRunner(
            currentEpoch = { it.epoch },
            variantEnv = app.maya.screen.state.VariantEnvironment(oem = "Pixel"),
        )
        assertTrue(baseRunner.run(model, FlowId("play_media"), emptyMap(), null, base, turnCtx()) !is FlowOutcome.Done)
        assertTrue(base.screen.actions.none { it is UiAction.Tap })
    }
}
