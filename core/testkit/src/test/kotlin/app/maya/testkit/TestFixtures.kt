package app.maya.testkit

import app.maya.contracts.A11yAction
import app.maya.contracts.AudioQuality
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.Fingerprint
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.LineSpec
import app.maya.contracts.MessageChannel
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.PhraseId
import app.maya.contracts.Rect
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Route
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.Script
import app.maya.contracts.Slot
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.UttSource
import app.maya.contracts.Utterance
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType
import app.maya.contracts.Word

internal object TestFixtures {
    fun ctx(
        turnId: Long = 1L,
        epoch: Long = 1L,
        cancel: CancelToken = FakeCancelToken(),
        clock: Clock = FakeClock(),
    ): TurnCtx = TurnCtx(TurnId(turnId), epoch, cancel, clock)

    fun utterance(text: String = "test", lang: Lang = Lang.EN): Utterance = Utterance(
        text = text,
        words = text.split(" ").mapIndexed { i, w -> Word(w, i * 100, (i + 1) * 100, 0, text.length) },
        script = Script.LATIN,
        lang = lang,
        sttLangTag = lang.name.lowercase(),
        quality = AudioQuality(-40f, 500, false, Route.PHONE_MIC),
        source = UttSource.TYPED_DEBUG,
    )

    fun snapshot(seq: Long = 1L, text: String = "screen"): ScreenSnapshot = ScreenSnapshot(
        seq = seq,
        eventSeq = seq,
        capturedAtMs = seq * 100,
        windows = listOf(WindowInfo(1, WindowType.APPLICATION, "app.test", "Main", 1, true, true)),
        nodes = listOf(
            Node(
                key = NodeKey(1),
                parent = null,
                depth = 0,
                windowId = 1,
                pkg = "app.test",
                cls = "android.view.View",
                viewId = "root",
                text = text,
                desc = "",
                hint = "",
                stateDesc = "",
                rawText = text,
                bounds = Rect(0, 0, 100, 100),
                flags = NodeFlags(
                    clickable = true,
                    longClickable = false,
                    editable = false,
                    scrollable = false,
                    checkable = false,
                    checked = false,
                    enabled = true,
                    selected = false,
                    focused = false,
                    focusable = true,
                    password = false,
                    visibleToUser = true,
                    showingHintText = false,
                ),
                actions = setOf(A11yAction.CLICK),
                drawOrder = 0,
            ),
        ),
        fingerprint = Fingerprint("app.test", "Main", listOf("root"), 42L),
        masked = false,
    )

    fun dialogueState(lang: Lang = Lang.EN): DialogueState = DialogueState(
        turnId = TurnId(1),
        epoch = 1,
        lang = lang,
        queue = emptyList(),
        partial = null,
        flowCursor = null,
        filled = emptyMap(),
        pending = null,
        lastOutcome = null,
        clarifyBudget = 2,
        lastUtteranceText = null,
    )

    fun confirmationSpec(): ConfirmSpec = ConfirmSpec(
        line = LineSpec(PhraseId("test.confirm")),
        card = ConfirmCard(
            appName = "Test App",
            channel = MessageChannel.WHATSAPP,
            recipient = "Synthetic Contact",
            content = "hello",
            items = emptyList(),
            total = null,
            payment = null,
        ),
        perTarget = true,
        readBack = listOf(Slot.RECIPIENT, Slot.CONTENT),
        windowMs = 6000,
    )

    fun labelled(intent: IntentId = IntentId.CALL): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = false,
        spans = emptyMap(),
        contentMode = ContentMode.NONE,
        rephrase = null,
        namedEntities = emptyMap(),
        source = LabelSource.RULE,
        confidence = 1f,
        order = 0,
    )

    fun resolved(intent: IntentId = IntentId.CALL): ResolvedIntent = ResolvedIntent(
        intent = intent,
        args = emptyMap(),
        label = labelled(intent),
        needsGps = false,
    )

    fun deviceEnv(packages: FakePackagesPort = FakePackagesPort()): app.maya.contracts.DeviceEnv =
        app.maya.contracts.DeviceEnv(
            online = true,
            locked = false,
            locationOn = true,
            grants = emptySet(),
            callState = app.maya.contracts.CallPhase.NONE,
            speakerOn = false,
            installed = packages,
        )
}
