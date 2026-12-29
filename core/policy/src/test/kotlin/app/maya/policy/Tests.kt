package app.maya.policy

import app.maya.contracts.AudioQuality
import app.maya.contracts.CallPhase
import app.maya.contracts.ContactRef
import app.maya.contracts.DeviceEnv
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.PackagesPort
import app.maya.contracts.PhoneNumber
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnId
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource
import app.maya.contracts.Word
import java.io.File

internal class FakePackages(private val launchableApps: List<app.maya.contracts.AppRef>) : PackagesPort {
    override fun launchable(): List<app.maya.contracts.AppRef> = launchableApps
    override fun isEnabled(pkg: String): Boolean = launchableApps.any { it.pkg == pkg }
    override fun resolves(i: app.maya.contracts.IntentSpec): List<String> = emptyList()
}

internal object PolicyTestSupport {
    fun utterance(text: String = "test", lang: Lang = Lang.EN): Utterance = Utterance(
        text = text,
        words = text.split(" ").map { w ->
            val s = text.indexOf(w)
            Word(w, 0, 100, s, s + w.length)
        },
        script = Script.LATIN,
        lang = lang,
        sttLangTag = lang.name.lowercase(),
        quality = AudioQuality(-40f, 500, false, Route.PHONE_MIC),
        source = UttSource.TYPED_DEBUG,
    )

    fun dialogueState(
        queue: List<ResolvedIntent> = emptyList(),
        filled: Map<Slot, app.maya.contracts.Arg> = emptyMap(),
        pendingFor: IntentId? = null,
    ): DialogueState = DialogueState(
        turnId = TurnId(1),
        epoch = 1,
        lang = Lang.EN,
        queue = queue,
        partial = null,
        flowCursor = null,
        filled = filled,
        pending = pendingFor?.let {
            app.maya.contracts.PendingQuestion(
                forIntent = it,
                slot = Slot.CONTENT,
                expected = app.maya.contracts.AnswerType.TextAns,
                askedTurn = TurnId(1),
                askCount = 1,
                lineId = PolicyLines.ASK_SLOT,
            )
        },
        lastOutcome = null,
        clarifyBudget = 2,
        lastUtteranceText = null,
    )

    fun labelled(
        intent: IntentId = IntentId.CALL,
        negated: Boolean = false,
        spans: Map<Slot, Span> = mapOf(Slot.RECIPIENT to Span(0, 4)),
        contentMode: app.maya.contracts.ContentMode = app.maya.contracts.ContentMode.NONE,
        source: LabelSource = LabelSource.RULE,
        order: Int = 0,
    ): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = negated,
        spans = spans,
        contentMode = contentMode,
        rephrase = null,
        namedEntities = emptyMap(),
        source = source,
        confidence = 1f,
        order = order,
    )

    fun resolved(
        intent: IntentId = IntentId.CALL,
        args: Map<Slot, app.maya.contracts.Arg> = mapOf(
            Slot.RECIPIENT to app.maya.contracts.Arg(
                app.maya.contracts.Value.Contact(ContactRef(1L, "Synthetic Contact", PhoneNumber("+919000000000"), true)),
                app.maya.contracts.Provenance.FromSpan(Span(0, 4)),
            ),
        ),
        label: LabelledIntent = labelled(intent),
        needsGps: Boolean = false,
    ): ResolvedIntent = ResolvedIntent(intent, args, label, needsGps)

    fun env(
        online: Boolean = true,
        locked: Boolean = false,
        locationOn: Boolean = true,
        grants: Set<app.maya.contracts.Grant> = app.maya.contracts.Grant.entries.toSet(),
        speakerOn: Boolean = false,
        launchable: List<app.maya.contracts.AppRef> = emptyList(),
    ): DeviceEnv = DeviceEnv(
        online = online,
        locked = locked,
        locationOn = locationOn,
        grants = grants,
        callState = CallPhase.NONE,
        speakerOn = speakerOn,
        installed = FakePackages(launchable),
    )

    /** Repository root found by walking up from the test working directory until `settings.gradle.kts`. */
    fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("cannot locate Maya repository root from ${File("").absolutePath}")
    }
}
