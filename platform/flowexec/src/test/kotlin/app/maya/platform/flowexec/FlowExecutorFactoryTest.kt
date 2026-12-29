package app.maya.platform.flowexec

import app.maya.appmodels.AppModelRegistry
import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.ActFailure
import app.maya.contracts.ActResult
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ExecutorId
import app.maya.contracts.InputStrategy
import app.maya.contracts.Lang
import app.maya.contracts.NodeKey
import app.maya.contracts.ScreenPort
import app.maya.contracts.ScreenPredicate
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.orchestrator.router.DefaultFlowExecutor
import app.maya.policy.registry.CapabilityRegistry
import app.maya.screen.state.VariantEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowExecutorFactoryTest {
    private val registry: AppModelRegistry = ClasspathModels.loadClasspathModels()
    private val capabilities: CapabilityRegistry = CapabilityRegistry.loadFromClasspath()

    private val deps = FlowExecutorDeps(
        registry = registry,
        capabilities = capabilities,
        screen = NoopScreen,
        confirm = NoopConfirm,
        telemetry = NoopTelemetry,
        prefs = NoopPrefs,
        variantEnv = VariantEnvironment(),
        currentEpoch = { it.epoch },
    )

    @Test
    fun parsesFlowRuleIdsAndRejectsOtherShapes() {
        assertEquals("youtube_music" to "play", parseFlowRuleId(ExecutorId("flow.youtube_music.play")))
        assertEquals("maps" to "route", parseFlowRuleId(ExecutorId("flow.maps.route")))
        assertNull(parseFlowRuleId(ExecutorId("noui.call")))
        assertNull(parseFlowRuleId(ExecutorId("flow.")))
        assertNull(parseFlowRuleId(ExecutorId("flow..")))
        assertNull(parseFlowRuleId(ExecutorId("flow.solo")))
        assertNull(parseFlowRuleId(ExecutorId("flow.model.")))
    }

    @Test
    fun capabilityFlowIdsAreDeduplicatedFlowIds() {
        val ids = capabilityFlowIds(capabilities)
        assertTrue(ids.isNotEmpty())
        assertEquals(ids.distinct(), ids)
        assertTrue(ids.all { it.v.startsWith("flow.") && parseFlowRuleId(it) != null })
        assertEquals(1, ids.count { it.v == "flow.maps.route" })
    }

    @Test
    fun classpathModelsLoadAllTwelveDrafts() {
        val ids = registry.models().map { it.id }
        assertEquals(ClasspathModels.MODEL_IDS, ids)
        assertEquals(12, ids.size)
        assertNotNull(registry.flow("youtube_music", "play"))
        assertNotNull(registry.flow("google_maps", "route"))
    }

    @Test
    fun mapsKnownCapabilityIdToDefaultFlowExecutor() {
        val wired = flowExecutors(deps)
        val id = ExecutorId("flow.rapido.fares")
        val leg = wired.executors[id]
        assertNotNull(leg)
        assertTrue(leg is DefaultFlowExecutor)
        assertEquals(id, leg?.id)
    }

    @Test
    fun reportsUnresolvedCapabilityIdsHonestlyAndWiresTheRest() {
        val wired = flowExecutors(deps)
        val flowIds = capabilityFlowIds(capabilities)
        assertEquals(
            listOf(
                "flow.incall.speaker", "flow.ytmusic.play", "flow.maps.route", "flow.tasks.check",
                "flow.tasks.read", "flow.swiggy.cart", "flow.maps.navigation",
                "flow.connectivity.toggle", "flow.metro.ticket", "flow.whatsapp.media_send",
            ),
            wired.unresolved.map { it.v },
        )
        for (id in wired.unresolved) {
            assertNull(wired.executors[id])
            assertNull(flowExecutorFor(id, deps))
        }
        for (id in listOf(
            "flow.youtube.play", "flow.whatsapp.call", "flow.rapido.fares", "flow.rapido.book",
            "flow.instagram.dm",
        )) {
            assertNotNull(wired.executors[ExecutorId(id)])
        }
    }

    @Test
    fun flowExecutorForReturnsTheSameMappedLeg() {
        val id = ExecutorId("flow.rapido.book")
        val mapped = flowExecutors(deps).executors[id]
        assertNotNull(mapped)
        val lookedUp = flowExecutorFor(id, deps)
        assertSame(DefaultFlowExecutor::class.java, lookedUp?.javaClass)
        assertEquals(id, lookedUp?.id)
    }

    @Test
    fun customDependenciesFlowThroughToTheLeg() {
        val leg = flowExecutorFor(ExecutorId("flow.rapido.fares"), deps.copy(lang = Lang.TA))
        assertNotNull(leg)
        assertSame(DefaultFlowExecutor::class.java, leg?.javaClass)
    }

    private object NoopScreen : ScreenPort {
        override fun snapshot(ctx: TurnCtx): ScreenSnapshot = throw UnsupportedOperationException("not used")
        override fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult =
            ActResult.NotPerformed(ActFailure.NOT_FOUND)
        override fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot? = null
        override fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot =
            throw UnsupportedOperationException("not used")
        override fun type(
            field: NodeKey?,
            text: String,
            plan: List<InputStrategy>,
            basis: ScreenSnapshot,
            ctx: TurnCtx,
        ): TypeResult = TypeResult.Failed(emptyList())
        override fun screenshot(ctx: TurnCtx): ByteArray? = null
    }

    private object NoopConfirm : ConfirmPort {
        override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult = ConfirmResult.Silence
    }

    private object NoopTelemetry : Telemetry {
        override fun emit(e: TelemetryEvent) {}
    }

    private object NoopPrefs : AccountPrefsPort {
        override fun get(): AccountPrefsData = current
        override fun update(f: (AccountPrefsData) -> AccountPrefsData) {
            current = f(current)
        }

        private var current: AccountPrefsData = AccountPrefsData()
    }
}
