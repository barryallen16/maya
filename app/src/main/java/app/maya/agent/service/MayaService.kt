package app.maya.agent.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import app.maya.agent.BuildConfig
import app.maya.agent.MainActivity
import app.maya.agent.core.Action
import app.maya.agent.core.CallControl
import app.maya.agent.core.CallPhase
import app.maya.agent.core.ContactEntry
import app.maya.agent.core.ContactMatch
import app.maya.agent.core.ContactMatcher
import app.maya.agent.core.ConversationFlow
import app.maya.agent.core.ConversationSession
import app.maya.agent.core.DirectCommand
import app.maya.agent.core.DirectCommands
import app.maya.agent.core.FlowAction
import app.maya.agent.core.FlowState
import app.maya.agent.core.FollowUp
import app.maya.agent.core.MediaHandoff
import app.maya.agent.core.PersonalFacts
import app.maya.agent.core.PhraseTranslations
import app.maya.agent.core.Phrases
import app.maya.agent.core.Reminder
import app.maya.agent.core.ReminderCommand
import app.maya.agent.core.ReplyLanguage
import app.maya.agent.core.ReplyLanguages
import app.maya.agent.core.PlanCache
import app.maya.agent.core.Plan
import app.maya.agent.core.PlanStep
import app.maya.agent.core.Planner
import app.maya.agent.core.LoopResult
import app.maya.agent.core.QuickCommand
import app.maya.agent.core.QuickIntents
import app.maya.agent.core.SensitiveApps
import app.maya.agent.rebuild.AndroidRebuildBridge
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamEndpoint
import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.StreamingStt
import app.maya.agent.voice.StreamingTts
import app.maya.agent.voice.WakeWordDetector
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal class TurnContext(
    val client: SarvamClient,
    val apiKey: String,
    val wantsSpeech: Boolean,
    val overlay: OverlayController?,
    val exec: ActionExecutor,
    val savedContacts: Set<String>,
    val screenWidth: Int,
    val screenHeight: Int,
    val heard: Boolean = false,
    val followUpDepth: Int = 0,
)

internal class Turn(
    val result: LoopResult,
    val path: String,
    val spoken: Boolean,
    val reenter: String? = null,
    val followUp: Boolean = false,
    val logResult: Boolean = true,
)

internal class PlanOutcome(
    val result: LoopResult?,
    val uiGoal: String?,
    val placedCall: Boolean = false,
    val appTask: app.maya.agent.task.AppTask? = null,
)

internal const val TAG = "Maya"
internal const val STT_MODE = "codemix"
internal const val STREAM_FINAL_WAIT_MS = 2_000L
internal const val LOCAL_SILENCE_STOP_MS = 950L
internal const val UNFINISHED_SILENCE_STOP_MS = 2_500L
internal const val CONTACTS_TTL_MS = 5 * 60_000L
internal const val PLAN_MAX_TOKENS = 512
internal const val PLAN_SETTLE_MS = 1_200L
internal const val SETTLE_POLL_MS = 50L
internal const val LINK_FOREGROUND_MS = 5_000L
internal const val LINK_SETTLE_MS = 800L
internal const val PLANNER_MAX_APPS = 160
internal const val PLAYBACK_CHECK_MS = 3_000L
internal const val MAX_AUTO_SPEECH_CHARS = 240
internal val PLAY_REQUEST = Regex("\\b(play|podu|paatu|song|songs|video)\\b|\\bplay\\s+music\\b", RegexOption.IGNORE_CASE)
internal val EVERYDAY_APPS = setOf(
    "com.whatsapp", "com.google.android.youtube", "com.google.android.apps.maps", "com.android.chrome",
    "com.google.android.gm", "com.google.android.dialer", "com.android.contacts", "com.google.android.apps.messaging",
    "com.android.mms", "com.android.camera", "com.miui.gallery", "com.google.android.apps.photos", "com.android.settings",
    "com.android.deskclock", "com.google.android.deskclock", "com.spotify.music", "com.instagram.android",
    "in.swiggy.android", "com.application.zomato", "com.ubercab", "com.olacabs.customer", "com.rapido.passenger",
    "in.amazon.mShop.android.shopping", "com.flipkart.android", "org.telegram.messenger", "com.google.android.calendar",
    "com.google.android.keep", "com.android.vending", "com.google.android.apps.youtube.music", "com.netflix.mediaclient", "app.morphe.android.youtube", "app.morphe.android.apps.youtube.music", "com.google.android.apps.tasks",
)
internal const val WHATSAPP_PKG = "com.whatsapp"
internal const val KEY_RECENT_PEOPLE = "recent_people"
internal const val PLAN_CACHE_FILE = "plan_cache.json"
internal const val FACTS_FILE = "personal_facts.json"
internal const val SESSION_IDLE_MS = 3 * 60_000L
internal const val FOLLOW_UP_WINDOW_MS = 6_000L
internal const val FOLLOW_UP_DELAY_MS = 150L
internal const val IDLE_WAIT_TRIES = 20
internal const val IDLE_WAIT_STEP_MS = 100L
internal const val SHORT_SILENCE_STOP_MS = 850L
internal const val MAX_REVISE_LOOPS = 3
internal const val FLOW_PENDING_MS = 60_000L
internal const val DEVICE_NAMES_TTL_MS = 60_000L
internal const val FLOW_NAME_MARGIN = 0.05
internal val OPEN_EVENT_REGEX = Regex("Open\\([^)]*\\)")
internal val PERSON_TASK = Regex(
    "\\b(message|msg|whatsapp|chat|text|tell|reply|call|dial|ping|dm|anupp\\w*|bhej\\w*|pamp\\w*|sollu\\w*|kitta)\\b|\\w-?kku\\b",
    RegexOption.IGNORE_CASE,
)
internal const val ANSWER_LISTEN_DELAY_MS = 250L
internal const val MAX_RECENT_PEOPLE = 20
internal const val YOUTUBE_PKG = "com.google.android.youtube"
internal const val SETTINGS_PKG = "com.android.settings"
internal const val RISK_QUESTION = "risky"
internal const val ACTION_MAX_TOKENS = 160
internal const val CONFIRM_TTS_PACE = 1.0
internal const val WAKE_CUE_KEY = "wake_ack"
internal const val WAKE_CUE_TEXT = "சொல்லுங்க?"
internal const val MIC_CHANNEL_ID = "maya_mic_quiet"
internal const val MIC_NOTIFICATION_ID = 1001
internal const val VISION_MAX_WIDTH = 720
internal const val VISION_JPEG_QUALITY = 75
internal const val MAX_DEVICE_CONTACTS = 5000
internal const val PRECACHE_GAP_MS = 1_500L
internal const val PHRASE_TRANSLATIONS_FILE = "phrase_translations.json"
internal const val REMINDER_DUE = "Reminder நேரம் ஆச்சு."
internal const val PHRASE_TRANSLATE_MODE = "modern-colloquial"

internal val FIXED_PHRASES = listOf(
    "no_audio" to "கேக்கல, திரும்ப சொல்லுங்க.",
    "no_hear" to "புரியல, திரும்ப சொல்லுங்க.",
    "stt_err" to "Voice error வந்துச்சு.",
    "cancelled" to "சரி, cancel பண்ணிட்டேன்.",
    "on_it" to "சரி, பண்றேன்.",
    "msg_sent" to "Message அனுப்பியாச்சு.",
    "step_failed" to "அது முடியல.",
    "nav_go" to "சரி, வழி காட்டுறேன்.",
    "checking" to "சரி, பாத்து சொல்றேன்.",
    "what_next" to "என்ன பண்ணணும்?",
)
internal val FIXED_PHRASES_BY_TEXT: Map<String, String> = FIXED_PHRASES.associate { (k, v) -> v to k }
internal val STT_KEYTERMS = listOf(
    "Maya", "Settings", "Wi-Fi", "Bluetooth", "Notifications",
    "Messages", "Camera", "Gallery", "Torch", "Alarm", "Timer",
    "Reminder", "Poll", "Reel", "Reels", "Unread",
)
internal val CONFIRM_KEYTERMS = listOf("allow", "yes", "ok", "send", "cancel", "no", "stop", "wrong", "wait")

class MayaService : AccessibilityService() {
    val stopped = AtomicBoolean(false)
    internal val running = AtomicBoolean(false)
    internal val recording = AtomicBoolean(false)
    internal val transcribing = AtomicBoolean(false)
    internal val mainHandler = Handler(Looper.getMainLooper())
    internal val screenshotExecutor = Executors.newSingleThreadExecutor()
    internal val audioIO = AudioIO()
    internal val speechSeq = AtomicLong(0L)
    internal val modelTrace = ArrayDeque<String>()
    internal var wakeDetector: WakeWordDetector? = null
    internal var wakeEnabled = false
    internal var executor: ActionExecutor? = null
    internal var overlay: OverlayController? = null

    internal val rebuildBridge by lazy { AndroidRebuildBridge(this, BuildConfig.DEBUG) }

    @Volatile
    internal var activeClient: SarvamClient? = null

    @Volatile
    internal var activeSpeechClient: SarvamClient? = null

    @Volatile
    internal var activeStreamTts: StreamingTts? = null

    @Volatile
    internal var activeStreamStt: StreamingStt? = null

    internal val followUpOpen = AtomicBoolean(false)
    internal val followUpCancelled = AtomicBoolean(false)

    @Volatile
    internal var followUpClient: SarvamClient? = null

    internal val stopCount = AtomicLong(0L)

    internal val session = ConversationSession(idleTimeoutMs = SESSION_IDLE_MS)

    @Volatile
    internal var flowState: FlowState = FlowState.Idle
        set(value) {
            field = value
            flowSinceMs = System.currentTimeMillis()
        }

    @Volatile
    internal var flowSinceMs = 0L

    @Volatile
    internal var flowCandidates: List<ContactMatch> = emptyList()

    @Volatile
    internal var cachedDeviceContacts: List<String> = emptyList()

    @Volatile
    internal var cachedContactIndex: ContactMatcher.ContactIndex? = null

    @Volatile
    internal var cachedIndexSavedKey: String = ""

    @Volatile
    internal var deviceContactsCachedAtMs: Long = 0L

    @Volatile
    internal var turnLanguage: ReplyLanguage = ReplyLanguages.DEFAULT

    @Volatile
    internal var lastLanguage: ReplyLanguage? = null

    @Volatile
    internal var lastLanguageAtMs = 0L

    @Volatile
    internal var lastMicEndedAtMs: Long = 0L

    @Volatile
    private var activeMediaSession: MediaSession? = null

    @Volatile
    private var listenFocusReq: android.media.AudioFocusRequest? = null

    internal val phraseTranslations by lazy { PhraseTranslations.load(File(filesDir, PHRASE_TRANSLATIONS_FILE)) }

    internal val memoryStore by lazy {
        app.maya.agent.memory.MayaMemoryStore.openAndroid(
            this,
            logger = object : app.maya.agent.memory.MemoryLogger {
                override fun log(event: String, detail: String) {
                    RawLog.log("mem_$event", detail)
                }
            },
        )
    }

    @Suppress("DEPRECATION")
    internal fun activateInterruptSession() {
        if (activeMediaSession != null) return
        runCatching {
            val stopActions = PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_SKIP_TO_NEXT
            val state = PlaybackState.Builder()
                .setActions(stopActions)
                .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                .build()
            val session = MediaSession(this, "MayaInterrupt").apply {
                setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
                setPlaybackState(state)
                setCallback(object : MediaSession.Callback() {
                    private fun interruptFrom(source: String, code: Int = -1) {
                        RawLog.log("interrupt", "source=$source code=$code")
                        mainHandler.post { stopTask() }
                    }

                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        val event = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        }
                        if (event?.action == KeyEvent.ACTION_DOWN) {
                            when (event.keyCode) {
                                KeyEvent.KEYCODE_HEADSETHOOK,
                                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                                KeyEvent.KEYCODE_MEDIA_STOP,
                                KeyEvent.KEYCODE_MEDIA_PAUSE,
                                KeyEvent.KEYCODE_MEDIA_PLAY,
                                KeyEvent.KEYCODE_MEDIA_NEXT,
                                -> {
                                    interruptFrom("media_button", event.keyCode)
                                    return true
                                }
                            }
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }

                    override fun onPause() = interruptFrom("media_pause")
                    override fun onStop() = interruptFrom("media_stop")
                    override fun onPlay() = interruptFrom("media_play")
                    override fun onSkipToNext() = interruptFrom("media_next")
                }, mainHandler)
                isActive = true
            }
            activeMediaSession = session
        }
    }

    internal fun acquireListenFocus() {
        if (listenFocusReq != null) return
        listenFocusReq = AudioIO.requestSpeechFocus(this, exclusive = true)
        RawLog.log("audio_focus", "listen_acquired=${listenFocusReq != null}")
    }

    internal fun releaseListenFocus() {
        val req = listenFocusReq ?: return
        listenFocusReq = null
        AudioIO.abandonSpeechFocus(this, req)
    }

    internal fun releaseInterruptSession() {
        releaseListenFocus()
        val ms = activeMediaSession ?: return
        activeMediaSession = null
        runCatching {
            ms.isActive = false
            ms.release()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        RawLog.init(this, RawLog.isEnabled(this))
        RawLog.log("service", "connected")
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val returnToHome = prefs.getBoolean(MainActivity.KEY_AWAITING_A11Y, false)
        if (returnToHome) {
            prefs.edit().remove(MainActivity.KEY_AWAITING_A11Y).apply()
            RawLog.log("service", "a11y_return_home")
        }
        executor = ActionExecutor(
            service = this,
            isStopped = { stopped.get() },
            ownUiHidden = { hidden -> overlay?.setOverlayHiddenForGesture(hidden) },
        )
        val borderless = prefs.getBoolean(MainActivity.KEY_MASCOT_BORDERLESS, false)
        val onLeft = prefs.getBoolean(MainActivity.KEY_MASCOT_LEFT, true)
        overlay = OverlayController(this).also { ctrl ->
            ctrl.onStatusPillTap = {
                RawLog.log("interrupt", "source=status_pill")
                stopTask()
            }
            ctrl.showMascot(initialBorderless = borderless, initialOnLeft = onLeft) { onMascotTapped() }
        }
        wakeEnabled = prefs.getBoolean(MainActivity.KEY_WAKE_WORD, false)
        if (wakeEnabled) startWakeWordIfPermitted()
        precacheWakeCue()
        precachePhrases()
        Thread({ readLauncherAppLabels() }, "maya-keyterms-warm").start()
        if (returnToHome) {
            runCatching {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(MainActivity.EXTRA_FROM_A11Y_ENABLED, true),
                )
            }
        }
    }

    internal fun settleForPackage(
        targetPkg: String?,
        exec: ActionExecutor,
        timeoutMs: Long = PLAN_SETTLE_MS,
    ): Boolean = settleForPackageWith(
        targetPkg = targetPkg,
        currentPkg = { exec.currentPackageName() },
        timeoutMs = timeoutMs,
        dryRun = debugDryRun,
        isStopped = { stopped.get() },
    )

    fun setMascotBorderless(borderless: Boolean) {
        overlay?.setBorderless(borderless)
    }

    fun setMascotSide(onLeft: Boolean) {
        overlay?.setMascotSide(onLeft)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        wakeEnabled = enabled
        if (enabled) {
            startWakeWordIfPermitted()
        } else {
            wakeDetector?.stop()
            wakeDetector = null
            if (!recording.get()) stopMicForeground()
        }
    }

    internal fun startMicForeground() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.deleteNotificationChannel("maya_mic") }
        val channel = NotificationChannel(
            MIC_CHANNEL_ID,
            "Maya Background",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
        val notification = Notification.Builder(this, MIC_CHANNEL_ID)
            .setContentTitle("Maya")
            .setContentText("Ready")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(Notification.PRIORITY_MIN)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setOngoing(true)
            .build()
        runCatching {
            startForeground(MIC_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            RawLog.log("fgs", "started=true")
        }.onFailure { err ->
            RawLog.log("fgs", "started=false type=${err.javaClass.simpleName}")
        }
    }

    internal fun stopMicForeground() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    internal fun startWakeWordIfPermitted() {
        if (!wakeEnabled) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        startMicForeground()
        val detector = wakeDetector ?: WakeWordDetector(
            context = this,
            isCallActive = { CallControl.phaseOf(audioMode(), AudioIO.isOwnScoActive()) != CallPhase.IDLE || AudioIO.isCallActive(this) },
        ) {
            RawLog.log("wake", "triggered running=${running.get()} recording=${recording.get()}")
            mainHandler.post {
                val phase = CallControl.phaseOf(audioMode(), AudioIO.isOwnScoActive())
                if (phase != CallPhase.IDLE) RawLog.log("wake", "call_phase=${phase.name}")
                if (!running.get() && !recording.get() && !transcribing.get()) {
                    onMascotTapped()
                } else {
                    resumeWakeWordIfIdle()
                }
            }
        }.also { wakeDetector = it }
        if (!running.get() && !recording.get()) {
            detector.start()
        }
    }

    internal fun resumeWakeWordIfIdle() {
        if (wakeEnabled && !running.get() && !recording.get() && !transcribing.get()) {
            wakeDetector?.resume()
        }
    }

    internal fun resetModelTrace() {
        synchronized(modelTrace) { modelTrace.clear() }
        overlay?.clearModelTrace()
    }

    internal fun pushModelTrace(chip: String) {
        val text = synchronized(modelTrace) {
            if (modelTrace.size >= 3) modelTrace.removeFirst()
            modelTrace.addLast(chip)
            modelTrace.joinToString("  ·  ")
        }
        overlay?.showModelTrace(text)
    }

    internal fun listenIfIdle(): Boolean {
        if (cancelFollowUp()) {
            whenIdle { onMascotTapped() }
            return true
        }
        if (running.get() || recording.get() || transcribing.get()) return false
        onMascotTapped()
        return true
    }

    internal fun onMascotTapped() {
        if (running.get() || transcribing.get()) {
            stopTask()
            return
        }
        if (recording.get()) {
            if (cancelFollowUp()) whenIdle { startListening() } else audioIO.stopRecording()
            return
        }
        startListening()
    }

    internal fun readApiKey(): String =
        SarvamEndpoint.keyFor(SecretStore.readApiKey(this))

    fun runTask(
        goal: String,
        speakOutcome: Boolean = false,
        sttLanguage: String? = null,
        onFinished: ((LoopResult) -> Unit)? = null,
        heard: Boolean = false,
        followUpDepth: Int = 0,
    ): Boolean {
        cancelFollowUp()
        if (!running.compareAndSet(false, true)) {
            Toast.makeText(this, "Maya is already running", Toast.LENGTH_SHORT).show()
            return false
        }
        startTurnLanguage(goal, sttLanguage)
        val wantsSpeech = speakOutcome || isTouchExplorationEnabled()
        val apiKey = readApiKey()
        if (apiKey.isEmpty() && QuickIntents.match(goal) == null && !ConversationFlow.isCancelOrStop(goal) &&
            !Planner.isPaymentRequest(goal) && !app.maya.agent.core.AppCapabilities.isCapabilityQuery(goal)
        ) {
            running.set(false)
            val result = LoopResult("parse_error", 0, "Missing Sarvam API key")
            Toast.makeText(this, result.summary, Toast.LENGTH_SHORT).show()
            if (wantsSpeech) {
                Thread({
                    speakBlocking("", "Maya-ல Sarvam key save பண்ணுங்க.", cacheKey = "missing_key", fallbackTone = AudioIO.Tone.ERROR)
                }, "maya-tts-err").start()
            }
            onFinished?.invoke(result)
            return true
        }

        stopped.set(false)
        callPreApproved = false
        val callPhase = CallControl.phaseOf(audioMode(), AudioIO.isOwnScoActive())
        if (callPhase != CallPhase.IDLE) {
            wakeDetector?.pause()
            Thread({ runCallCommand(goal, callPhase, apiKey, onFinished) }, "maya-call").start()
            return true
        }
        if (!speakOutcome) resetModelTrace()
        wakeDetector?.pause()
        val currentExecutor = executor ?: ActionExecutor(
            service = this,
            isStopped = { stopped.get() },
            ownUiHidden = { hidden -> overlay?.setOverlayHiddenForGesture(hidden) },
        ).also { executor = it }
        val currentOverlay = overlay
        currentOverlay?.setMood(MascotMood.THINKING)
        val client = SarvamClient(
            apiKey = apiKey,
            isCancelled = { stopped.get() },
            onChatMeta = { RawLog.log("llm_meta", it) },
        )
        activeClient = client
        val metrics = resources.displayMetrics
        val savedContacts = readTrustedContacts()
        val ctx = TurnContext(
            client, apiKey, wantsSpeech, currentOverlay, currentExecutor, savedContacts, metrics.widthPixels, metrics.heightPixels,
            heard = heard, followUpDepth = followUpDepth,
        )
        var epoch = session.bumpEpoch()
        expireStaleFlow()
        session.recordUser(goal)
        RawLog.log("task", "start chars=${goal.length} wantsSpeech=$wantsSpeech trustedCount=${savedContacts.size} flow=${flowState.javaClass.simpleName}")

        Thread({
            var utterance = goal
            var revisions = 0
            while (true) {
                val turn = runCatching { runTurn(utterance, epoch, ctx) }.getOrElse { err ->
                    RawLog.log("task", "error type=${err.javaClass.simpleName}")
                    resetFlow()
                    if (stopped.get()) Turn(LoopResult("stopped", 0, "Stopped"), "task", spoken = false)
                    else Turn(LoopResult("execute_failed", 0, "Action failed"), "task", spoken = false)
                }
                val next = turn.reenter
                if (next != null && revisions < MAX_REVISE_LOOPS && !stopped.get() && session.isCurrentEpoch(epoch)) {
                    revisions++
                    epoch = session.bumpEpoch()
                    session.recordUser(next)
                    utterance = next
                    activeClient = client
                    currentOverlay?.setMood(MascotMood.THINKING)
                    RawLog.log("task", "reenter n=$revisions chars=${next.length} flow=${flowState.javaClass.simpleName}")
                    continue
                }
                val finalTurn = if (next == null) turn else {
                    resetFlow()
                    if (stopped.get()) Turn(LoopResult("stopped", turn.result.steps, "Stopped"), turn.path, spoken = false)
                    else Turn(LoopResult("denied", turn.result.steps, "Cancelled"), turn.path, spoken = false)
                }
                finishTurn(finalTurn, ctx, onFinished)
                break
            }
        }, "maya-agent-loop").start()
        return true
    }

    internal fun runTurn(utterance: String, epoch: Long, ctx: TurnContext): Turn {
        RawLog.log("turn_in", "utterance=\"$utterance\"")
        val client = ctx.client
        val apiKey = ctx.apiKey
        val wantsSpeech = ctx.wantsSpeech
        val currentOverlay = ctx.overlay
        val currentExecutor = ctx.exec
        val savedContacts = ctx.savedContacts
        if (ConversationFlow.isCancelOrStop(utterance) &&
            (flowPending() || (ConversationFlow.isBareCancel(utterance) && QuickIntents.match(utterance) == null))
        ) {
            if (BuildConfig.DEBUG) rebuildBridge.clearPending()
            return cancelTurn(apiKey)
        }
        if (BuildConfig.DEBUG && rebuildBridge.hasPending()) {
            if (ConversationFlow.looksLikeFreshCommand(utterance)) {
                RawLog.log("rebuild", "escaped_pending utterance=\"$utterance\"")
                rebuildBridge.clearPending()
            } else {
                rebuildBridge.handle(utterance, epoch, ctx)?.let { return it }
            }
        }

        val pending = flowState
        if (pending is FlowState.DraftingMessage || pending is FlowState.EditingDraft || pending is FlowState.ShoppingList || pending is FlowState.PickingPlace) {
            if (ConversationFlow.looksLikeFreshCommand(utterance)) {
                RawLog.log("flow", "escaped state=${pending.javaClass.simpleName} utterance=\"$utterance\"")
                resetFlow()
            } else {
                val names = if (ConversationFlow.needsContactMatch(pending, utterance)) flowNames(utterance, ctx) else emptyList()
                if (stopped.get() || !session.isCurrentEpoch(epoch)) {
                    return Turn(LoopResult("stopped", 0, "Stopped"), "flow", spoken = false)
                }
                when (val action = ConversationFlow.reduce(pending, utterance, names)) {
                    FlowAction.CancelAndReset -> return cancelTurn(apiKey)
                    is FlowAction.Ask -> return askFlowQuestion(action, apiKey)
                    is FlowAction.NeedsInput -> {
                        resetFlow()
                        RawLog.log("flow", "needs_input state=${pending.javaClass.simpleName}")
                        return Turn(LoopResult("needs_input", 0, action.question), "flow", spoken = false)
                    }
                    is FlowAction.RunMessage -> return runFlowMessage(action, ctx)
                    is FlowAction.StartShoppingOrder -> return runStartShoppingOrder(action, ctx)
                    is FlowAction.NavigatePlace -> return runNavigatePlace(action, ctx)
                    is FlowAction.Plan -> Unit
                }
            }
        }

        val directQuick = QuickIntents.match(utterance)
        val english = if (directQuick == null && apiKey.isNotEmpty() && QuickIntents.needsIndicTranslation(utterance)) {
            val trStart = System.currentTimeMillis()
            runCatching {
                client.translate(utterance, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
            }.onSuccess {
                val trMs = System.currentTimeMillis() - trStart
                pushModelTrace("mayura:v1 ${trMs}ms")
                RawLog.log("translate", "ok ms=$trMs in=\"$utterance\" out=\"$it\"")
            }.onFailure { err ->
                RawLog.log("translate", "error type=${err.javaClass.simpleName}")
            }.getOrDefault("")
        } else {
            ""
        }
        if (stopped.get() || !session.isCurrentEpoch(epoch)) {
            return Turn(LoopResult("stopped", 0, "Stopped"), "plan", spoken = false)
        }

        val now = System.currentTimeMillis()
        val reminder = ReminderCommand.parse(utterance, now) ?: english.takeIf { it.isNotBlank() }?.let { ReminderCommand.parse(it, now) }
        if (reminder != null) return runReminder(reminder)

        if (Planner.isPaymentRequest(utterance) || (english.isNotBlank() && Planner.isPaymentRequest(english))) {
            resetFlow()
            verify("refuse", "reason" to "payment")
            RawLog.log("plan", "refused reason=payment stage=pre_model")
            speakBlocking(apiKey, Planner.PAYMENT_REFUSAL)
            return Turn(LoopResult("denied", 0, "Payment refused"), "safety", spoken = true)
        }

        if (BuildConfig.DEBUG) {
            rebuildBridge.handle(utterance, epoch, ctx)?.let { return it }
        }

        val quick = directQuick ?: english.takeIf { it.isNotBlank() }?.let { QuickIntents.match(it) }
        if ((quick is QuickCommand.OpenSettings || quick is QuickCommand.Navigate) && !ensureUnlocked()) return lockedTurn()
        if (quick != null) {
            val quickResult = executeQuickIntent(quick)
            if (quickResult != null) {
                RawLog.log("quick", "cmd=${quick.javaClass.simpleName} status=${quickResult.status}")
                pushModelTrace("quick intent")
                endClarifying()
                session.updateContext(outcome = quickResult.summary)
                val silentMedia = MediaHandoff.isPlaybackMediaAction(quick)
                return Turn(quickResult, "quick", spoken = silentMedia, followUp = !silentMedia, logResult = false)
            }
        }

        if (app.maya.agent.core.AppCapabilities.isCapabilityQuery(utterance) ||
            (english.isNotBlank() && app.maya.agent.core.AppCapabilities.isCapabilityQuery(english))
        ) {
            val installedPkgs = currentExecutor.listLaunchableApps().map { it.packageName }.toSet()
            val snap = app.maya.agent.core.AppCapabilities.snapshot(installedPkgs)
            val summary = app.maya.agent.core.AppCapabilities.spokenSummary(snap, turnLanguage)
            pushModelTrace("capabilities")
            endClarifying()
            if (apiKey.isNotEmpty()) speakBlocking(apiKey, summary)
            return Turn(LoopResult("done", 0, summary), "quick", spoken = apiKey.isNotEmpty(), followUp = true, logResult = false)
        }

        if (!ensureUnlocked()) return lockedTurn()

        val factCmd = PersonalFacts.parseCommand(utterance) ?: english.takeIf { it.isNotBlank() }?.let { PersonalFacts.parseCommand(it) }
        if (factCmd != null && !stopped.get()) {
            pushModelTrace("fact")
            endClarifying()
            return Turn(runFactCommand(factCmd, client, apiKey, currentOverlay), "facts", spoken = true, followUp = true)
        }

        val numberNote = app.maya.agent.core.NumberNote.parse(utterance)
            ?: english.takeIf { it.isNotBlank() }?.let { app.maya.agent.core.NumberNote.parse(it) }
        if (numberNote != null && !stopped.get()) {
            pushModelTrace("number note")
            endClarifying()
            val digits = numberNote.digits
            if (digits == null) {
                val ask = when (turnLanguage) {
                    app.maya.agent.core.ReplyLanguages.TAMIL -> "எந்த நம்பர்? சொல்லுங்க."
                    app.maya.agent.core.ReplyLanguages.HINDI -> "कौन सा नंबर? बोलिए।"
                    else -> "Which number should I note down?"
                }
                speakBlocking(apiKey, ask)
                return Turn(LoopResult("ask", 0, ask), "quick", spoken = true, followUp = false)
            }
            val confirm = app.maya.agent.core.NumberNote.confirmMessage(digits, turnLanguage)
            val approved = apiKey.isNotEmpty() && askYesNo(confirm, client, apiKey, currentOverlay)
            if (approved) {
                val spec = app.maya.agent.core.NumberNote.dialIntent(digits)
                if (spec != null) launchIntentSpec(spec)
                val doneMsg = "Opened dialer with $digits"
                return Turn(LoopResult("done", 1, doneMsg), "quick", spoken = true, followUp = false)
            }
            return Turn(LoopResult("denied", 0, "Okay, skipped."), "quick", spoken = false, followUp = false)
        }

        val featureReq = app.maya.agent.core.FeatureRequest.parse(utterance)
            ?: english.takeIf { it.isNotBlank() }?.let { app.maya.agent.core.FeatureRequest.parse(it) }
        if (featureReq != null && !stopped.get()) {
            pushModelTrace("feature request")
            endClarifying()
            val body = featureReq.text
            if (body == null) {
                val ask = when (turnLanguage) {
                    app.maya.agent.core.ReplyLanguages.TAMIL -> "என்ன feature வேணும்? சொல்லுங்க."
                    app.maya.agent.core.ReplyLanguages.HINDI -> "कौन सा feature चाहिए? बोलिए।"
                    else -> "What feature would you like to request?"
                }
                speakBlocking(apiKey, ask)
                return Turn(LoopResult("ask", 0, ask), "quick", spoken = true, followUp = false)
            }
            val confirm = when (turnLanguage) {
                app.maya.agent.core.ReplyLanguages.TAMIL -> "Feature request share பண்ணவா: $body?"
                app.maya.agent.core.ReplyLanguages.HINDI -> "Feature request share करूँ: $body?"
                else -> "Share this feature request: $body?"
            }
            val approved = apiKey.isNotEmpty() && askYesNo(confirm, client, apiKey, currentOverlay)
            if (approved) {
                val payload = app.maya.agent.core.FeatureRequest.buildPayloadJson(body, BuildConfig.VERSION_NAME, System.currentTimeMillis()) ?: body
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Maya feature request")
                    putExtra(Intent.EXTRA_TEXT, payload)
                }
                runCatching { startActivity(Intent.createChooser(send, "Share feature request").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return Turn(LoopResult("done", 1, "Opened share sheet for feature request"), "quick", spoken = true, followUp = false)
            }
            return Turn(LoopResult("denied", 0, "Okay, cancelled."), "quick", spoken = false, followUp = false)
        }

        val englishForRouting = english.ifBlank { utterance }
        val direct = (DirectCommands.parse(utterance) ?: DirectCommands.parse(englishForRouting))
            ?.takeIf { it is DirectCommand.Call }
        if (direct != null && !stopped.get()) {
            val directResult = runCatching { executeDirect(direct, client, apiKey, currentOverlay) }
                .onFailure { RawLog.log("direct", "error type=${it.javaClass.simpleName}") }
                .getOrNull()
            if (directResult != null) {
                pushModelTrace("direct call")
                endClarifying()
                return Turn(directResult, "direct", spoken = true)
            }
        }

        Planner.plainOpenTarget(utterance)?.let { name ->
            val app = if (name.equals("screen", ignoreCase = true) || name.equals("home screen", ignoreCase = true)) {
                null
            } else {
                app.maya.agent.core.DeepLinks.matchInstalledApp(name, currentExecutor.listLaunchableApps())
            }
            RawLog.log("plain_open", "target=\"$name\" matched=${app?.packageName ?: "none"}")
            if (app != null && !SensitiveApps.isSensitive(app.packageName, readExtraSensitiveApps()) &&
                performDeviceStep(PlanStep.OpenApp(app.packageName))
            ) {
                pushModelTrace("instant open")
                endClarifying()
                session.updateContext(app = app.packageName, outcome = "Opened ${app.label}")
                val say = if (utterance.any { it in '\u0B80'..'\u0BFF' } || Regex("\\b(pannu|panni|pannunga)\\b", RegexOption.IGNORE_CASE).containsMatchIn(utterance)) {
                    "என்ன பண்ணணும்?"
                } else {
                    "What should I do now?"
                }
                if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) speakBlocking(apiKey, say, localize = false)
                return Turn(LoopResult("done", 1, "Opened ${app.label}"), "quick", spoken = true, followUp = true)
            }
        }

        var agentGoal = utterance
        var plannerPreparedScreen = false
        var appTask: app.maya.agent.task.AppTask? = null
        if (!stopped.get()) {
            val outcome = runCatching { planAndRun(utterance, english, client, apiKey, currentOverlay, currentExecutor) }
                .onFailure { RawLog.log("plan", "error type=${it.javaClass.simpleName}") }
                .getOrNull()
            val planResult = outcome?.result
            if (planResult != null) {
                return Turn(planResult, "plan", spoken = planResult.status != "needs_input", followUp = !outcome.placedCall)
            }
            outcome?.uiGoal?.let {
                agentGoal = it
                plannerPreparedScreen = true
            }
            appTask = outcome?.appTask
        }
        if (stopped.get() || !session.isCurrentEpoch(epoch)) {
            return Turn(LoopResult("stopped", 0, "Stopped"), "plan", spoken = false)
        }
        return runScreenAgent(utterance, agentGoal, plannerPreparedScreen, epoch, ctx, appTask)
    }

    internal fun finishTurn(turn: Turn, ctx: TurnContext, onFinished: ((LoopResult) -> Unit)?) {
        val result = turn.result
        if (activeClient === ctx.client) activeClient = null
        if (turn.logResult) {
            RawLog.log(turn.path, "finished status=${result.status} steps=${result.steps}")
            RawLog.log("result", "status=${result.status} steps=${result.steps} path=${turn.path}")
            RawLog.scheduleUpload(this)
        }
        if (result.status == "masked") pushModelTrace("masked")
        val silentMedia = MediaHandoff.shouldSilenceOutcome(turn.path, result.status, result.summary)
        val askedQuestion = result.status == "ask" ||
            (result.status == "done" && result.summary.trim().endsWith("?"))
        val autoListen = !silentMedia && askedQuestion && ctx.wantsSpeech && debugConfirm == null && !stopped.get() &&
            !AudioIO.isCallActive(this)
        running.set(false)
        val mood = when (result.status) {
            "done" -> if (turn.path == "quick") MascotMood.WINK else MascotMood.DONE
            "masked", "locked" -> MascotMood.GUARD
            "ask" -> MascotMood.LISTENING
            "stopped" -> MascotMood.PUFF
            "denied", "not_found", "max_steps" -> MascotMood.DEADPAN
            "parse_error", "needs_input" -> MascotMood.CONFUSED
            else -> MascotMood.ERROR
        }
        val stopsNow = stopCount.get()
        val (pillState, pillTitle, pillHideMs) = when (result.status) {
            "done" -> Triple(MayaUiState.DONE, result.summary.ifBlank { "Done" }, 1_800L)
            "stopped" -> Triple(MayaUiState.STOPPED, "Stopped", 1_200L)
            "ask" -> Triple(MayaUiState.LISTENING, "Waiting for answer...", 0L)
            else -> Triple(MayaUiState.ERROR, result.summary.ifBlank { result.status }, 2_500L)
        }
        mainHandler.post {
            ctx.overlay?.setMood(mood, autoResetMs = 2_500L)
            ctx.overlay?.showStatus(pillState, pillTitle, "", autoHideMs = pillHideMs)
            onFinished?.invoke(result)
        }
        if (!silentMedia && !turn.spoken && ctx.wantsSpeech && result.summary.isNotBlank() && result.status != "stopped" && !stopped.get()) {
            speakOutcome(result, turn.path, ctx.apiKey)
        }
        if (result.status != "stopped") session.recordMaya(result.summary)
        if (autoListen) {
            mainHandler.postDelayed({
                if (stopCount.get() == stopsNow && !running.get() && !recording.get() && !stopped.get()) onMascotTapped()
            }, ANSWER_LISTEN_DELAY_MS)
            return
        }
        val followUpReason = when {
            silentMedia -> "media_playing"
            !turn.followUp -> "turn_disabled"
            !FollowUp.mayOpenWindow(result.status, ctx.heard, ctx.followUpDepth) -> "status_${result.status}_depth_${ctx.followUpDepth}"
            !ctx.wantsSpeech -> "no_speech"
            debugConfirm != null -> "debug"
            stopped.get() -> "stopped"
            CallControl.phaseOf(audioMode(), AudioIO.isOwnScoActive()) != CallPhase.IDLE || AudioIO.isCallActive(this) -> "call_active"
            (getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager)?.isMusicActive == true -> "music_active"
            overlay?.isConfirmPending() == true -> "confirm_pending"
            else -> null
        }
        val followUp = followUpReason == null
        if (followUp) {
            mainHandler.postDelayed({
                if (stopCount.get() == stopsNow && !running.get() && !recording.get() && !transcribing.get() && !stopped.get()) {
                    openFollowUpWindow(ctx.followUpDepth)
                } else {
                    RawLog.log("followup", "skipped reason=busy")
                    releaseInterruptSession()
                    resumeWakeWordIfIdle()
                }
            }, FOLLOW_UP_DELAY_MS)
        } else {
            RawLog.log("followup", "skipped reason=$followUpReason")
            releaseInterruptSession()
            resumeWakeWordIfIdle()
        }
    }

    internal fun followUpAllowedNow(): Boolean {
        if (CallControl.phaseOf(audioMode(), AudioIO.isOwnScoActive()) != CallPhase.IDLE || AudioIO.isCallActive(this)) return false
        val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        if (am?.isMusicActive == true) return false
        return overlay?.isConfirmPending() != true
    }

    internal fun speakOutcome(result: LoopResult, path: String, apiKey: String) {
        when {
            result.status == "needs_input" -> {
                val prompt = result.summary.trim()
                if (prompt.isNotEmpty()) {
                    speakBlocking(apiKey, prompt, fallbackTone = AudioIO.Tone.ERROR)
                } else {
                    speakBlocking(apiKey, "புரியல, திரும்ப சொல்லுங்க.", cacheKey = "no_hear", fallbackTone = AudioIO.Tone.ERROR)
                }
            }
            path == "quick" -> if (apiKey.isNotEmpty()) speakBlocking(apiKey, Phrases.tamilOutcome(result.summary))
            else -> {
                val online = result.status != "offline" && result.status != "api_error"
                val cacheKey = when {
                    result.status == "done" && result.summary.equals("Message sent", ignoreCase = true) -> "msg_sent"
                    result.status == "denied" -> "cancelled"
                    result.status == "offline" -> "offline"
                    result.status == "masked" -> "masked"
                    result.status == "stuck" -> "stuck"
                    result.status == "max_steps" -> "max_steps"
                    result.status == "execute_failed" -> "exec_fail"
                    else -> null
                }
                val tone = if (result.status == "done") null else AudioIO.Tone.ERROR
                if (result.status == "done" && result.summary.trim().trimEnd('.', '!').equals("Playing", ignoreCase = true)) {
                    audioIO.playTone(AudioIO.Tone.CONFIRM, this)
                    return
                }
                speakBlocking(
                    apiKey = if (online) apiKey else "",
                    text = Phrases.tamilOutcome(result.summary, appendDone = result.status == "done"),
                    cacheKey = cacheKey,
                    fallbackTone = tone,
                    pace = if (cacheKey == null) CONFIRM_TTS_PACE else 1.0,
                )
            }
        }
    }

    internal fun lockedTurn(): Turn = Turn(LoopResult("locked", 0, "Unlock your phone first"), "locked", spoken = false)

    @Volatile
    var debugConfirm: Boolean? = null

    @Volatile
    var debugDryRun: Boolean = false

    @Volatile
    var debugAnswers: ArrayDeque<String> = ArrayDeque()

    @Volatile
    internal var contactsCache: Pair<Long, List<ContactEntry>>? = null

    fun resetConversation() {
        session.bumpEpoch()
        resetFlow()
    }

    @Volatile
    internal var callPreApproved = false

    internal val planCache by lazy { PlanCache.fromJson(readMemory(PLAN_CACHE_FILE)) }
    internal val personalFacts by lazy { PersonalFacts.fromJson(readMemory(FACTS_FILE)) }

    fun stopTask() {
        val wasPlaying = audioIO.isPlaying() || activeStreamTts != null
        val wasActive = running.get() || recording.get() || transcribing.get() || overlay?.isConfirmPending() == true || wasPlaying
        RawLog.log("stop", "requested running=${running.get()} recording=${recording.get()} transcribing=${transcribing.get()} playing=$wasPlaying")
        stopped.set(true)
        stopCount.incrementAndGet()
        session.bumpEpoch()
        resetFlow()
        speechSeq.incrementAndGet()
        audioIO.stopRecording()
        audioIO.stopPlayback()
        audioIO.releaseBtMic(this)
        releaseInterruptSession()
        activeClient?.cancel()
        cancelSpeech()
        activeStreamStt?.close()
        overlay?.cancelConfirm()
        overlay?.setMood(MascotMood.PUFF, autoResetMs = 2_000L)
        overlay?.showStatus(MayaUiState.STOPPED, "Stopped", "", autoHideMs = 1_200L)
        if (wasActive) {
            vibrateWake(durationMs = 60L, amplitude = 200)
            Thread({ audioIO.playTone(AudioIO.Tone.LISTEN_END, this) }, "maya-stop-tone").start()
        }
        if (!wakeEnabled) stopMicForeground()
        resumeWakeWordIfIdle()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
        stopTask()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val isInterruptKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_HEADSETHOOK ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_STOP
        if (isInterruptKey &&
            event.action == KeyEvent.ACTION_DOWN &&
            (running.get() || recording.get() || transcribing.get() || overlay?.isConfirmPending() == true || audioIO.isPlaying() || activeStreamTts != null)
        ) {
            RawLog.log("interrupt", "source=key code=${event.keyCode}")
            stopTask()
            if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return true
        }
        return super.onKeyEvent(event)
    }

    override fun onDestroy() {
        stopTask()
        releaseInterruptSession()
        runCatching { memoryStore.close() }
        audioIO.releaseBtMic(this)
        wakeDetector?.stop()
        wakeDetector = null
        stopMicForeground()
        screenshotExecutor.shutdownNow()
        overlay?.destroy()
        overlay = null
        executor = null
        instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: MayaService? = null
            private set
    }
}

internal fun settleForPackageWith(
    targetPkg: String?,
    currentPkg: () -> String?,
    timeoutMs: Long = PLAN_SETTLE_MS,
    dryRun: Boolean = false,
    isStopped: () -> Boolean = { false },
    sleep: (Long) -> Unit = Thread::sleep,
    clockMs: () -> Long = System::currentTimeMillis,
): Boolean {
    if (dryRun || isStopped() || targetPkg.isNullOrBlank()) return true
    val deadline = clockMs() + timeoutMs
    while (true) {
        if (isStopped()) return false
        if (currentPkg() == targetPkg) return true
        val remaining = deadline - clockMs()
        if (remaining <= 0L) return false
        sleep(minOf(SETTLE_POLL_MS, remaining))
    }
}
