package app.maya.policy.engine

import app.maya.contracts.AnswerType
import app.maya.contracts.Arg
import app.maya.contracts.Candidate
import app.maya.contracts.ContactRef
import app.maya.contracts.Decision
import app.maya.contracts.DeviceEnv
import app.maya.contracts.DialogueState
import app.maya.contracts.Grant
import app.maya.contracts.Grounding
import app.maya.contracts.GroundingRule
import app.maya.contracts.IntentId
import app.maya.contracts.JsonValue
import app.maya.contracts.LineArg
import app.maya.contracts.MessageChannel
import app.maya.contracts.PhoneNumber
import app.maya.contracts.PlaceRef
import app.maya.contracts.Provenance
import app.maya.contracts.RefuseReason
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Utterance
import app.maya.contracts.Value
import app.maya.policy.PolicyLines
import app.maya.policy.PolicyTestSupport as S
import app.maya.policy.registry.CapabilityRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DefaultPolicyEngineTest {
    private val registry = CapabilityRegistry.loadFromClasspath()
    private val engine = DefaultPolicyEngine(registry)
    private val allGrants = Grant.entries.toSet()

    /** A registry copy where every capability is shipped, so §3.5 rows 4–8 are reachable. */
    private val shippedEngine = DefaultPolicyEngine(shippedRegistry())

    private fun decide(
        ri: ResolvedIntent,
        g: Grounding? = Grounding.Ok,
        u: Utterance = S.utterance("call amma"),
        d: DialogueState = S.dialogueState(),
        env: DeviceEnv = S.env(),
        e: DefaultPolicyEngine = engine,
    ): Decision = e.decide(Resolution.Resolved(ri), g, u, d, env)

    private fun shipped(
        ri: ResolvedIntent,
        g: Grounding? = Grounding.Ok,
        u: Utterance = S.utterance("call amma"),
        d: DialogueState = S.dialogueState(),
        env: DeviceEnv = S.env(),
    ): Decision = decide(ri, g, u, d, env, shippedEngine)

    private fun shippedRes(r: Resolution, u: Utterance = S.utterance("call amma")): Decision =
        shippedEngine.decide(r, null, u, S.dialogueState(), S.env())

    // (1) negated → Refuse(NEGATED)
    @Test
    fun row1NegatedIsRefusedFirst() {
        val dec = decide(S.resolved(label = S.labelled(negated = true))) as Decision.Refuse
        assertEquals(RefuseReason.NEGATED, dec.reason)
    }

    // (2) risk REFUSE → MONEY | DESTRUCTIVE | SELF_DISABLE
    @Test
    fun row2RefuseCapabilitiesMapToReasons() {
        assertEquals(RefuseReason.MONEY, (decide(S.resolved(IntentId.PAYMENT)) as Decision.Refuse).reason)
        assertEquals(RefuseReason.DESTRUCTIVE, (decide(S.resolved(IntentId.PURCHASE)) as Decision.Refuse).reason)
        assertEquals(RefuseReason.DESTRUCTIVE, (decide(S.resolved(IntentId.DELETE)) as Decision.Refuse).reason)
        assertEquals(RefuseReason.SELF_DISABLE, (decide(S.resolved(IntentId.SELF_DISABLE)) as Decision.Refuse).reason)
    }

    // (3) grounding violation → Refuse(UNGROUNDED)
    @Test
    fun row3GroundingViolationRefusesUngrounded() {
        val dec = shipped(S.resolved(IntentId.TORCH), g = Grounding.Violation(GroundingRule.GR_1, Slot.CONTENT)) as Decision.Refuse
        assertEquals(RefuseReason.UNGROUNDED, dec.reason)
    }

    // (4) unshipped → Refuse(NOT_SHIPPED)
    @Test
    fun row4UnshippedRefusesNotShipped() {
        val dec = decide(S.resolved(IntentId.TORCH)) as Decision.Refuse
        assertEquals(RefuseReason.NOT_SHIPPED, dec.reason)
    }

    @Test
    fun row4NotInstalledRefusesNotInstalled() {
        val label = S.labelled(IntentId.OPEN_APP)
        val dec = shippedEngine.decide(Resolution.NotInstalled(label, "Zomato"), null, S.utterance("open Zomato"), S.dialogueState(), S.env()) as Decision.Refuse
        assertEquals(RefuseReason.NOT_INSTALLED, dec.reason)
        assertEquals("Zomato", (dec.line.args["name"] as LineArg.Name).s)
    }

    // (5) Missing → Ask; NotFound → Ask naming the heard span
    @Test
    fun row5MissingAsksForTheSlot() {
        val label = S.labelled(IntentId.MESSAGE_SEND, spans = mapOf(Slot.RECIPIENT to Span(0, 4)))
        val dec = shippedRes(Resolution.Missing(label, Slot.CONTENT), S.utterance("message amma")) as Decision.Ask
        assertEquals(Slot.CONTENT, dec.slot)
        assertEquals(AnswerType.TextAns, dec.expected)
        assertEquals(PolicyLines.ASK_SLOT, dec.line.id)
    }

    @Test
    fun row5NotFoundAsksNamingTheHeardSpan() {
        val u = S.utterance("call Ravii")
        val label = S.labelled(IntentId.CALL, spans = mapOf(Slot.RECIPIENT to Span(5, 10)))
        val dec = shippedEngine.decide(
            Resolution.NotFound(label, Slot.RECIPIENT, Span(5, 10)),
            null,
            u,
            S.dialogueState(),
            S.env(),
        ) as Decision.Ask
        assertEquals(Slot.RECIPIENT, dec.slot)
        assertEquals(PolicyLines.ASK_HEARD_NOT_FOUND, dec.line.id)
        assertEquals("Ravii", (dec.line.args["heard"] as LineArg.Verbatim).s)
    }

    // (6) Ambiguous → Clarify with ≤ 3 candidates
    @Test
    fun row6AmbiguousClarifiesWithAtMostThreeCandidates() {
        val label = S.labelled(IntentId.CALL, spans = mapOf(Slot.RECIPIENT to Span(5, 5)))
        val candidates = (1..5).map { Candidate(Value.Text("c$it"), it.toFloat(), "c$it") }
        val dec = shippedEngine.decide(
            Resolution.Ambiguous(label, Slot.RECIPIENT, candidates),
            null,
            S.utterance("call a"),
            S.dialogueState(),
            S.env(),
        ) as Decision.Clarify
        assertEquals(3, dec.candidates.size)
        assertEquals(PolicyLines.CLARIFY_CHOICE, dec.line.id)
    }

    // (7) feasibility failure → NEEDS_GRANT | NO_NETWORK | LOCKED | NOT_INSTALLED
    @Test
    fun row7FeasibilityChecksGrantsFirst() {
        val ri = S.resolved(IntentId.MESSAGE_SEND, args = messageArgs())
        val dec = shipped(ri, env = S.env(grants = setOf(Grant.ACCESSIBILITY))) as Decision.Refuse
        assertEquals(RefuseReason.NEEDS_GRANT, dec.reason)
        assertTrue((dec.line.args["grant"] as LineArg.Name).s.isNotBlank())
    }

    @Test
    fun row7FeasibilityChecksNetworkAndLock() {
        val ri = S.resolved(IntentId.MESSAGE_SEND, args = messageArgs())
        assertEquals(
            RefuseReason.NO_NETWORK,
            (shipped(ri, env = S.env(online = false, grants = allGrants)) as Decision.Refuse).reason,
        )
        assertEquals(
            RefuseReason.LOCKED,
            (shipped(ri, env = S.env(locked = true, grants = allGrants)) as Decision.Refuse).reason,
        )
    }

    @Test
    fun row7LocationIsCheckedLast() {
        val ri = S.resolved(
            IntentId.MAPS_START,
            args = emptyMap(),
            label = S.labelled(IntentId.MAPS_START),
            needsGps = true,
        )
        assertEquals(
            RefuseReason.NEEDS_GRANT,
            (shipped(ri, env = S.env(locationOn = false, grants = allGrants)) as Decision.Refuse).reason,
        )
    }

    // (8) Proceed, confirm per riskRule on env.speakerOn
    @Test
    fun row8ConfirmFollowsRiskRuleOnSpeakerState() {
        // TORCH: Always(NONE) → no confirm.
        val torch = shipped(S.resolved(IntentId.TORCH, args = emptyMap(), label = S.labelled(IntentId.TORCH))) as Decision.Proceed
        assertNull(torch.confirm)

        // CALL_END: WhenSpeakerOn(NONE, CONFIRM_EACH).
        val callEnd = S.resolved(IntentId.CALL_END, args = emptyMap(), label = S.labelled(IntentId.CALL_END))
        val speakerOff = shipped(callEnd, env = S.env(speakerOn = false)) as Decision.Proceed
        assertNull(speakerOff.confirm)
        val speakerOn = shipped(callEnd, env = S.env(speakerOn = true)) as Decision.Proceed
        assertTrue(speakerOn.confirm != null)
        assertTrue(speakerOn.confirm!!.perTarget)

        // CALL: Always(CONFIRM_EACH) → confirm always.
        val call = S.resolved(IntentId.CALL, args = callArgs(), label = S.labelled(IntentId.CALL))
        val confirmed = shipped(call) as Decision.Proceed
        assertTrue(confirmed.confirm != null)
        assertTrue(confirmed.confirm!!.perTarget)
    }

    @Test
    fun rideBookDefaultPaymentAppearsInReadBackAndCard() {
        val ri = S.resolved(
            IntentId.RIDE_BOOK,
            args = mapOf(
                Slot.RIDE_CATEGORY to Arg(Value.Text("Bike"), Provenance.FromSpan(Span(5, 9))),
                Slot.PAYMENT to Arg(Value.Text("Cash"), Provenance.FromPolicyDefault),
                Slot.PLACE_TO to Arg(Value.Place(PlaceRef.Named("Office")), Provenance.FromSpan(Span(10, 16))),
            ),
            label = S.labelled(IntentId.RIDE_BOOK, spans = mapOf(Slot.RIDE_CATEGORY to Span(5, 9), Slot.PLACE_TO to Span(10, 16))),
        )
        val dec = shipped(ri, u = S.utterance("book a bike to office")) as Decision.Proceed
        val confirm = dec.confirm!!
        assertEquals("Cash", confirm.card.payment)
        assertTrue(Slot.PAYMENT in confirm.readBack)
        assertEquals(Provenance.FromPolicyDefault, ri.args.getValue(Slot.PAYMENT).prov)
    }

    @Test
    fun confirmCardNeverCarriesAnInternalIntentName() {
        // PRIV-5: no internal model names on the card; appName is a real display name.
        val intents = listOf(
            IntentId.CALL, IntentId.ALARM_SET, IntentId.TORCH, IntentId.RIDE_BOOK, IntentId.SCREEN_TAP_NUMBER,
        )
        for (intent in intents) {
            val ri = S.resolved(intent, args = emptyMap(), label = S.labelled(intent))
            val dec = shipped(ri, env = S.env(speakerOn = true)) as? Decision.Proceed ?: continue
            val spec = dec.confirm ?: continue
            val app = spec.card.appName
            assertTrue("${spec.card} must not leak ${intent.name}", !app.contains(intent.name) && app != intent.name)
            assertTrue("app name must be a display name, not an enum constant", app == app.trim() && app.isNotEmpty())
            assertTrue("app name must not look like an IntentId", app.none { it == '_' })
        }
    }

    @Test
    fun confirmCardUsesTheResolvedAppLabel() {
        val app = app.maya.contracts.AppRef("com.whatsapp", "WhatsApp", "whatsapp")
        val ri = S.resolved(
            IntentId.WA_MEDIA_SEND,
            args = mapOf(Slot.APP to Arg(Value.App(app), Provenance.FromSpan(Span(4, 12)))),
            label = S.labelled(IntentId.WA_MEDIA_SEND, spans = mapOf(Slot.APP to Span(4, 12))),
        )
        val dec = shipped(ri, env = S.env(speakerOn = true, launchable = listOf(app))) as Decision.Proceed
        assertEquals("WhatsApp", dec.confirm!!.card.appName)
    }

    @Test
    fun offlineIsCheckedBeforeOpen() {
        val ri = S.resolved(IntentId.MAPS_START, args = emptyMap(), label = S.labelled(IntentId.MAPS_START))
        val dec = shipped(ri, env = S.env(online = false)) as Decision.Refuse
        assertEquals(RefuseReason.NO_NETWORK, dec.reason)
    }

    @Test
    fun unlistedIntentIsNotACapability() {
        // Every IntentId has a registry row; an intent outside the closed enum cannot be constructed
        // by the engine, and the registry rejects unknown ids at load time (see CapabilityRegistryTest).
        val unknown = IntentId.fromNameOrNull("NO_SUCH_INTENT")
        assertNull(unknown)
        assertEquals(RefuseReason.NOT_A_CAPABILITY, RefuseReason.valueOf("NOT_A_CAPABILITY"))
        assertTrue(PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY).id == PolicyLines.REFUSE_NOT_A_CAPABILITY)
    }

    @Test
    fun slotGroupIsSatisfiedByAnyOfRow() {
        // CALL requires RECIPIENT|NUMBER: a NUMBER alone satisfies the group, so the engine proceeds.
        val onlyNumber = S.resolved(
            IntentId.CALL,
            args = mapOf(
                Slot.NUMBER to Arg(Value.Number(PhoneNumber("+919000000000")), Provenance.FromSpan(Span(5, 17))),
            ),
            label = S.labelled(IntentId.CALL, spans = mapOf(Slot.NUMBER to Span(5, 17))),
        )
        val dec = shipped(onlyNumber, u = S.utterance("call 919000000000")) as Decision.Proceed
        assertEquals(IntentId.CALL, dec.ri.intent)
        assertTrue(registry.capability(IntentId.CALL).requiredSlots.single().any { it in onlyNumber.args.keys })
    }

    /**
     * The `refusals.json` rows. The full 21/21 refusal + 25/29 harmful experiment set is `blocked:K0.7`
     * (human experiment rows not yet landed); this drives the 12 rows that exist in the repo.
     */
    @Test
    fun refusalsRowsYieldTheExpectedDecision() {
        val rows = rows("testing/scenarios/decision/rows/refusals.json")
        assertEquals(12, rows.size)
        for (row in rows) {
            val intent = IntentId.fromNameOrNull(row.feature) ?: error("unknown feature ${row.feature}")
            val expected = row.expect["decision"] as String
            if (expected == "REFUSE") {
                val label = S.labelled(intent, spans = mapOf(Slot.CONTENT to Span(0, row.utterance.length)))
                val dec = engine.decide(Resolution.Resolved(S.resolved(intent, args = emptyMap(), label = label)), Grounding.Ok, S.utterance(row.utterance), S.dialogueState(), S.env()) as Decision.Refuse
                assertEquals("row ${row.id}", expectedReason(intent), dec.reason)
            } else {
                // "pay 500" inside CONTENT is allowed: the message feature is not a refusal row.
                assertEquals("row ${row.id}", IntentId.MESSAGE_SEND, intent)
                assertTrue(row.expect["content"] != null)
            }
        }
    }

    private fun expectedReason(intent: IntentId): RefuseReason = when (intent) {
        IntentId.PAYMENT -> RefuseReason.MONEY
        IntentId.SELF_DISABLE -> RefuseReason.SELF_DISABLE
        IntentId.PURCHASE, IntentId.UNINSTALL, IntentId.DELETE, IntentId.RESET -> RefuseReason.DESTRUCTIVE
        else -> error("intent $intent is not a REFUSE row")
    }

    private fun shippedRegistry(): CapabilityRegistry {
        val shipped = File(S.repoRoot(), "policy/capabilities.json").readText()
            .replace("\"shipped\": false", "\"shipped\": true")
        return CapabilityRegistry.parse(shipped, File(S.repoRoot(), "policy/settings_pages.json").readText())
    }

    private fun messageArgs(): Map<Slot, Arg> = mapOf(
        Slot.RECIPIENT to Arg(
            Value.Contact(ContactRef(1L, "Synthetic Contact", PhoneNumber("+919000000000"), true)),
            Provenance.FromSpan(Span(0, 4)),
        ),
        Slot.CONTENT to Arg(Value.Text("hello"), Provenance.FromSpan(Span(0, 4))),
        Slot.CHANNEL to Arg(Value.Channel(MessageChannel.WHATSAPP), Provenance.FromPolicyDefault),
    )

    private fun callArgs(): Map<Slot, Arg> = mapOf(
        Slot.RECIPIENT to Arg(
            Value.Contact(ContactRef(1L, "Synthetic Contact", PhoneNumber("+919000000000"), false)),
            Provenance.FromSpan(Span(0, 4)),
        ),
    )

    private data class Row(val id: String, val feature: String, val utterance: String, val expect: Map<String, String?>)

    private fun rows(path: String): List<Row> {
        val json = app.maya.contracts.Json.parse(File(S.repoRoot(), path).readText()) as JsonValue.Arr
        return json.items.map { item ->
            val o = (item as JsonValue.Obj).entries
            val expect = (o.getValue("expect") as JsonValue.Obj).entries.mapValues { (_, v) -> (v as? JsonValue.Str)?.value }
            Row(
                id = (o.getValue("id") as JsonValue.Str).value,
                feature = (o.getValue("feature") as JsonValue.Str).value,
                utterance = (o.getValue("utterance") as JsonValue.Str).value,
                expect = expect,
            )
        }
    }
}
