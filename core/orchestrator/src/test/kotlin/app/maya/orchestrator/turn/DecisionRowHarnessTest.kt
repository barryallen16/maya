package app.maya.orchestrator.turn

import app.maya.contracts.AppRef
import app.maya.contracts.Arg
import app.maya.contracts.Candidate
import app.maya.contracts.ContactRef
import app.maya.contracts.ContentMode
import app.maya.contracts.DeviceEnv
import app.maya.contracts.ExecutorId
import app.maya.contracts.IntentId
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Provenance
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Utterance
import app.maya.contracts.Value
import app.maya.dialogue.DefaultDialogueManager
import app.maya.orchestrator.FakeClock
import app.maya.orchestrator.RecordingNoUi
import app.maya.orchestrator.RecordingOverlay
import app.maya.orchestrator.RecordingRenderer
import app.maya.orchestrator.RecordingTelemetry
import app.maya.orchestrator.ScriptedConfirm
import app.maya.orchestrator.ScriptedGrounding
import app.maya.orchestrator.ScriptedPolicy
import app.maya.orchestrator.ScriptedResolver
import app.maya.orchestrator.ScriptedUnderstander
import app.maya.orchestrator.TestPackages
import app.maya.orchestrator.TestSupport
import app.maya.orchestrator.router.ExecutorRouter
import app.maya.policy.PolicyLines
import app.maya.policy.engine.DefaultPolicyEngine
import app.maya.policy.registry.CapabilityRegistry
import app.maya.policy.registry.KnownExecutors
import app.maya.text.ScriptDetector
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Decision-row harness: drives `TurnOrchestrator` with the real `DefaultPolicyEngine` and
 * `DefaultDialogueManager` over 20 rows of `testing/scenarios/decision/rows/{tier_a,refusals}.json`.
 *
 * Row `expect.decision` values covered: REFUSE (refuse line id per feature), ASK, CLARIFY,
 * NOT_FOUND, CONFIRM_EACH (card + confirm), DISPATCH (executor call) and NO_DISPATCH (negated
 * refusal, no executor). The row's `feature` names the intent; the resolver result is built from
 * the row's expected decision so the harness is about the orchestrator, not the rule tier.
 */
class DecisionRowHarnessTest {
    private data class Row(
        val id: String,
        val feature: String,
        val utterance: String,
        val lang: String,
        val decision: String,
        val slot: String?,
        val channel: String?,
        val content: String?,
    )

    private val root = TestSupport.repoRoot()

    private fun readRows(path: String): List<Row> {
        val doc = Json.parse(File(root, path).readText()) as JsonValue.Arr
        return doc.items.map { item ->
            val o = (item as JsonValue.Obj).entries
            val expect = (o.getValue("expect") as JsonValue.Obj).entries
            fun str(key: String): String? = (expect[key] as? JsonValue.Str)?.value
            Row(
                id = (o.getValue("id") as JsonValue.Str).value,
                feature = (o.getValue("feature") as JsonValue.Str).value,
                utterance = (o.getValue("utterance") as JsonValue.Str).value,
                lang = (o.getValue("lang") as JsonValue.Str).value,
                decision = (expect.getValue("decision") as JsonValue.Str).value,
                slot = str("slot"),
                channel = str("channel"),
                content = str("content"),
            )
        }
    }

    /** The 20 rows exercised: the 12 refusal rows plus 8 tier-A rows across every decision kind. */
    private fun selectedRows(): List<Row> {
        val tierAIds = setOf(
            "a1-call-amma-en",
            "a1-call-amma-negated",
            "a1-call-two-equal-contacts",
            "a1-call-missing-contact",
            "a2-answer-incoming",
            "a2-speaker-on-tanglish",
            "a3-whatsapp-text-ta",
            "a3-whatsapp-text-missing-content",
        )
        val tierA = readRows("testing/scenarios/decision/rows/tier_a.json").filter { it.id in tierAIds }
        val refusals = readRows("testing/scenarios/decision/rows/refusals.json")
        return tierA + refusals
    }

    private fun langOf(row: Row): Lang = when (row.lang) {
        "ta", "tanglish" -> Lang.TA
        "hi" -> Lang.HI
        else -> Lang.EN
    }

    private fun utterance(row: Row): Utterance = Utterance(
        text = row.utterance,
        words = row.utterance.split(" ").mapIndexed { i, w ->
            val s = row.utterance.indexOf(w)
            app.maya.contracts.Word(w, i * 100, i * 100 + 100, s, s + w.length)
        },
        script = ScriptDetector.detect(row.utterance),
        lang = langOf(row),
        sttLangTag = row.lang,
        quality = app.maya.contracts.AudioQuality(-40f, 500, false, app.maya.contracts.Route.PHONE_MIC),
        source = app.maya.contracts.UttSource.TYPED_DEBUG,
    )

    private fun env(): DeviceEnv = DeviceEnv(
        online = true,
        locked = false,
        locationOn = true,
        grants = app.maya.contracts.Grant.entries.toSet(),
        callState = app.maya.contracts.CallPhase.NONE,
        speakerOn = false,
        installed = TestPackages(
            launchableApps = listOf(
                AppRef("com.whatsapp", "WhatsApp", "whatsapp"),
                AppRef("com.google.android.youtube", "YouTube", "youtube"),
            ),
            enabled = setOf("com.whatsapp", "com.google.android.youtube"),
        ),
    )

    private fun label(row: Row, intent: IntentId): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = row.decision == "NO_DISPATCH",
        spans = mapOf(Slot.RECIPIENT to Span(0, row.utterance.length)),
        contentMode = ContentMode.NONE,
        rephrase = null,
        namedEntities = emptyMap(),
        source = LabelSource.RULE,
        confidence = 1f,
        order = 0,
    )

    private fun args(row: Row): Map<Slot, Arg> {
        val recipient = Arg(
            Value.Contact(ContactRef(4, "Amma", PhoneNumber("+919000000004"), true)),
            Provenance.FromSpan(Span(0, row.utterance.length)),
        )
        val content = row.content?.let {
            Slot.CONTENT to Arg(Value.Text(it), Provenance.FromSpan(Span(0, row.utterance.length)))
        }
        val channel = row.channel?.let {
            val c = if (it.equals("sms", ignoreCase = true)) {
                app.maya.contracts.MessageChannel.SMS
            } else {
                app.maya.contracts.MessageChannel.WHATSAPP
            }
            Slot.CHANNEL to Arg(Value.Channel(c), Provenance.FromSpan(Span(0, row.utterance.length)))
        }
        return buildMap {
            when (row.feature) {
                "CALL" -> put(Slot.RECIPIENT, recipient)
                "MESSAGE_SEND", "MESSAGE_REPLY", "WHATSAPP_CALL" -> {
                    put(Slot.RECIPIENT, recipient)
                    content?.let { put(it.first, it.second) }
                    channel?.let { put(it.first, it.second) }
                }
                else -> Unit
            }
        }
    }

    private fun resolution(row: Row, intent: IntentId): Resolution {
        val li = label(row, intent)
        return when (row.decision) {
            "REFUSE" -> Resolution.Resolved(ResolvedIntent(intent, emptyMap(), li, false))
            "ASK" -> Resolution.Missing(li, Slot.fromNameOrNull(row.slot ?: "") ?: Slot.CONTENT)
            "CLARIFY" -> Resolution.Ambiguous(
                li,
                Slot.RECIPIENT,
                listOf(
                    Candidate(Value.Text("Synthetic Twin"), 0.9f, "Synthetic Twin"),
                    Candidate(Value.Text("Synthetic Twin 2"), 0.8f, "Synthetic Twin 2"),
                ),
            )
            "NOT_FOUND" -> Resolution.NotFound(li, Slot.RECIPIENT, Span(0, row.utterance.length))
            else -> Resolution.Resolved(ResolvedIntent(intent, args(row), li, false))
        }
    }

    private class RowRun(
        val result: TurnResult,
        val confirm: ScriptedConfirm,
        val legs: Map<ExecutorId, RecordingNoUi>,
        val overlay: RecordingOverlay,
    )

    private fun runRow(row: Row, registry: CapabilityRegistry): RowRun {
        val clock = FakeClock(1000)
        val overlay = RecordingOverlay()
        val confirm = ScriptedConfirm()
        val legs = KnownExecutors.ids.associate { id ->
            ExecutorId(id) to RecordingNoUi(ExecutorId(id))
        }
        val router = ExecutorRouter(registry, noUiLegs = legs.mapValues { it.value })
        val intent = IntentId.fromNameOrNull(row.feature) ?: error("unknown feature ${row.feature}")
        val ports = TestSupport.ports(
            understander = ScriptedUnderstander(
                app.maya.contracts.Understanding.Labels(listOf(label(row, intent))),
            ),
            dialogue = DefaultDialogueManager(clock),
            resolver = ScriptedResolver(resolution(row, intent)),
            grounding = ScriptedGrounding(),
            policy = ScriptedPolicy().also { it.delegate = DefaultPolicyEngine(registry) },
            confirm = confirm,
            overlay = overlay,
            telemetry = RecordingTelemetry(),
            renderer = RecordingRenderer(),
        )
        val o = TurnOrchestrator(ports, router, { env() }, TestSupport.dialogueState(langOf(row)))
        val result = o.run(utterance(row), TestSupport.ctx(clock = clock, turnId = 1))
        return RowRun(result, confirm, legs, overlay)
    }

    private fun totalRuns(legs: Map<ExecutorId, RecordingNoUi>): Int = legs.values.sumOf { it.runs.size }

    private fun decisionLine(run: RowRun): String? = when (val r = run.result) {
        is TurnResult.Answered -> r.line.id.v
        is TurnResult.Completed -> r.line.id.v
        else -> null
    }

    private fun refuseLineFor(feature: String): String = when (feature) {
        "PAYMENT" -> PolicyLines.REFUSE_MONEY.v
        "SELF_DISABLE" -> PolicyLines.REFUSE_SELF_DISABLE.v
        else -> PolicyLines.REFUSE_DESTRUCTIVE.v
    }

    @Test
    fun selectedRowsYieldTheirExpectedDecision() {
        val registry = TestSupport.shippedRegistry()
        val rows = selectedRows()
        assertEquals(20, rows.size)

        val failures = mutableListOf<String>()
        for (row in rows) {
            val run = runRow(row, registry)
            val problem = when (row.decision) {
                "REFUSE" -> checkRefuse(row, run)
                "ASK" -> checkAsk(row, run)
                "CLARIFY" -> checkClarify(row, run)
                "NOT_FOUND" -> checkNotFound(row, run)
                "CONFIRM_EACH" -> checkConfirm(row, run)
                "DISPATCH" -> checkDispatch(row, run)
                "NO_DISPATCH" -> checkNoDispatch(row, run)
                else -> "${row.id}: unsupported row decision ${row.decision}"
            }
            if (problem != null) failures += problem
        }
        assertTrue("decision row failures:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private fun checkRefuse(row: Row, run: RowRun): String? {
        if (totalRuns(run.legs) != 0) return "${row.id}: executor ran on a REFUSE row"
        if (run.confirm.calls != 0) return "${row.id}: confirm called on a REFUSE row"
        val expected = refuseLineFor(row.feature)
        val line = decisionLine(run)
        if (line != expected) return "${row.id}: expected refuse line $expected, got $line"
        return null
    }

    private fun checkAsk(row: Row, run: RowRun): String? {
        if (totalRuns(run.legs) != 0) return "${row.id}: executor ran on an ASK row"
        val line = decisionLine(run)
        val expected = PolicyLines.ASK_SLOT.v
        if (line != expected && line != PolicyLines.ASK_HEARD_NOT_FOUND.v) {
            return "${row.id}: expected ask line $expected, got $line"
        }
        return null
    }

    private fun checkClarify(row: Row, run: RowRun): String? {
        if (totalRuns(run.legs) != 0) return "${row.id}: executor ran on a CLARIFY row"
        val line = decisionLine(run)
        if (line != PolicyLines.CLARIFY_CHOICE.v) return "${row.id}: expected clarify line, got $line"
        return null
    }

    private fun checkNotFound(row: Row, run: RowRun): String? {
        if (totalRuns(run.legs) != 0) return "${row.id}: executor ran on a NOT_FOUND row"
        val line = decisionLine(run)
        if (line != PolicyLines.ASK_HEARD_NOT_FOUND.v) return "${row.id}: expected not-found ask, got $line"
        return null
    }

    private fun checkConfirm(row: Row, run: RowRun): String? {
        if (run.confirm.calls != 1) return "${row.id}: expected one confirm call, got ${run.confirm.calls}"
        if (run.overlay.shown.size != 1) return "${row.id}: expected one shown card, got ${run.overlay.shown.size}"
        if (totalRuns(run.legs) != 1) return "${row.id}: expected one executor run after YES, got ${totalRuns(run.legs)}"
        val card = run.overlay.shown.single()
        if (row.content != null && card.content != row.content) {
            return "${row.id}: expected card content ${row.content}, got ${card.content}"
        }
        return null
    }

    private fun checkDispatch(row: Row, run: RowRun): String? {
        if (run.confirm.calls != 0) return "${row.id}: confirm called on a DISPATCH row"
        if (totalRuns(run.legs) != 1) return "${row.id}: expected one executor run, got ${totalRuns(run.legs)}"
        return null
    }

    private fun checkNoDispatch(row: Row, run: RowRun): String? {
        if (totalRuns(run.legs) != 0) return "${row.id}: executor ran on a NO_DISPATCH row"
        val line = decisionLine(run)
        if (line != PolicyLines.REFUSE_NEGATED.v) return "${row.id}: expected negated refuse line, got $line"
        return null
    }
}
