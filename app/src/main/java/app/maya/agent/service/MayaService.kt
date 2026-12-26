package app.maya.agent.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import app.maya.agent.MainActivity
import app.maya.agent.core.Action
import app.maya.agent.core.AgentLoop
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.AppMatcher
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.ContactMatcher
import app.maya.agent.core.ContactPhoneRow
import app.maya.agent.core.ConversationFlow
import app.maya.agent.core.ConversationSession
import app.maya.agent.core.DeepLinks
import app.maya.agent.core.FlowAction
import app.maya.agent.core.FlowState
import app.maya.agent.core.IntentSpec
import app.maya.agent.core.LinkAction
import app.maya.agent.core.LoopResult
import app.maya.agent.core.MayaPlanner
import app.maya.agent.core.PlanDecision
import app.maya.agent.core.PlannedTask
import app.maya.agent.core.Playbooks
import app.maya.agent.core.QuickCommand
import app.maya.agent.core.QuickIntents
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.SensitiveApps
import app.maya.agent.core.TargetInfo
import app.maya.agent.core.VoiceConfirm
import app.maya.agent.core.redactOtpLabel
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamException
import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.StreamingStt
import app.maya.agent.voice.StreamingTts
import app.maya.agent.voice.WakeWordDetector
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class MayaService : AccessibilityService() {
    val stopped = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val recording = AtomicBoolean(false)
    private val transcribing = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val audioIO = AudioIO()
    private val speechSeq = AtomicLong(0L)
    private val modelTrace = ArrayDeque<String>()
    private val session = ConversationSession()
    private var wakeDetector: WakeWordDetector? = null
    private var wakeEnabled = false
    private var executor: ActionExecutor? = null
    private var overlay: OverlayController? = null

    @Volatile
    private var activeClient: SarvamClient? = null

    @Volatile
    private var activeSpeechClient: SarvamClient? = null

    @Volatile
    private var activeStreamTts: StreamingTts? = null

    @Volatile
    private var activeStreamStt: StreamingStt? = null

    @Volatile
    private var cachedDeviceContacts: List<String> = emptyList()

    @Volatile
    private var cachedContactIndex: ContactMatcher.ContactIndex? = null

    @Volatile
    private var cachedIndexSavedKey: String = ""

    @Volatile
    private var contactsCachedAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        RawLog.init(this)
        RawLog.log("service", "connected")
        executor = ActionExecutor(
            service = this,
            isStopped = { stopped.get() },
            ownUiHidden = { hidden -> overlay?.setOverlayHiddenForGesture(hidden) },
        )
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val borderless = prefs.getBoolean(MainActivity.KEY_MASCOT_BORDERLESS, false)
        overlay = OverlayController(this).also { ctrl ->
            ctrl.showMascot(initialBorderless = borderless) { onMascotTapped() }
        }
        wakeEnabled = prefs.getBoolean(MainActivity.KEY_WAKE_WORD, false)
        if (wakeEnabled) startWakeWordIfPermitted()
        precacheWakeCue()
    }

    private fun precacheWakeCue() {
        val apiKey = readApiKey()
        if (apiKey.isEmpty()) return
        val cacheFile = File(cacheDir, "maya_cue_$WAKE_CUE_KEY.wav")
        if (cacheFile.exists() && cacheFile.length() > 44L) return
        Thread({
            runCatching {
                val client = SarvamClient(apiKey = apiKey)
                val bytes = client.synthesize(WAKE_CUE_TEXT, pace = CONFIRM_TTS_PACE)
                if (bytes.isNotEmpty()) {
                    cacheFile.writeBytes(bytes)
                    RawLog.log("wake_cue", "cached=true bytes=${bytes.size}")
                }
            }
        }, "maya-wake-cue-cache").start()
    }

    fun setMascotBorderless(borderless: Boolean) {
        overlay?.setBorderless(borderless)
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

    private fun startMicForeground() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            MIC_CHANNEL_ID,
            "Maya Listening",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
        val notification = Notification.Builder(this, MIC_CHANNEL_ID)
            .setContentTitle("Maya")
            .setContentText("Listening for Hey Maya")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        runCatching {
            startForeground(MIC_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            RawLog.log("fgs", "started=true")
        }.onFailure { err ->
            RawLog.log("fgs", "started=false type=${err.javaClass.simpleName}")
        }
    }

    private fun stopMicForeground() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private fun startWakeWordIfPermitted() {
        if (!wakeEnabled) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        startMicForeground()
        val detector = wakeDetector ?: WakeWordDetector(this) {
            RawLog.log("wake", "triggered running=${running.get()} recording=${recording.get()}")
            mainHandler.post {
                if (!running.get() && !recording.get() && !transcribing.get()) {
                    onMascotTapped()
                } else {
                    resumeWakeWordIfIdle()
                }
            }
        }.also { wakeDetector = it }
        if (!running.get() && !recording.get() && !transcribing.get()) {
            detector.start()
        }
    }

    private fun resumeWakeWordIfIdle() {
        if (wakeEnabled && !running.get() && !recording.get() && !transcribing.get()) {
            wakeDetector?.resume()
        }
    }

    private fun resetModelTrace() {
        synchronized(modelTrace) { modelTrace.clear() }
        overlay?.clearModelTrace()
    }

    private fun pushModelTrace(chip: String) {
        val text = synchronized(modelTrace) {
            if (modelTrace.size >= 3) modelTrace.removeFirst()
            modelTrace.addLast(chip)
            modelTrace.joinToString("  ·  ")
        }
        overlay?.showModelTrace(text)
    }

    private fun onMascotTapped() {
        if (running.get() || transcribing.get()) {
            stopTask()
            return
        }
        if (recording.get()) {
            audioIO.stopRecording()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioIO.playTone(AudioIO.Tone.ERROR)
            Toast.makeText(this, "Grant mic permission in Maya", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val apiKey = readApiKey()
        if (apiKey.isEmpty()) {
            Toast.makeText(this, "Save Sarvam API key in Maya", Toast.LENGTH_SHORT).show()
            Thread({
                speakBlocking("", "Maya-ல Sarvam key save பண்ணுங்க.", cacheKey = "missing_key_v2", fallbackTone = AudioIO.Tone.ERROR)
            }, "maya-tts-err").start()
            return
        }
        if (!recording.compareAndSet(false, true)) return
        startMicForeground()
        wakeDetector?.pause()
        session.bumpEpoch()
        stopped.set(false)
        resetModelTrace()
        speechSeq.incrementAndGet()
        activeSpeechClient?.cancel()
        activeStreamTts?.stop()
        audioIO.stopPlayback()
        overlay?.setMood(MascotMood.LISTENING)
        vibrateWake(durationMs = 55L)
        Toast.makeText(this, "Listening...", Toast.LENGTH_SHORT).show()
        SarvamClient.prewarm()

        Thread({
            val sttKeyterms = buildSttKeyterms(readTrustedContacts())
            val lastPartial = AtomicReference("")
            val stream = StreamingStt(
                apiKey = apiKey,
                mode = STT_MODE,
                languageCode = "auto",
                keyterms = sttKeyterms,
                onPartial = { lastPartial.set(it) },
                onLog = { RawLog.log("stt_stream", it) },
            )
            activeStreamStt = stream
            var streamClosed = false
            try {
                stream.start()
                playWakeCue(apiKey)
                wakeDetector?.pauseAndWait(timeoutMs = 1_500L, isCancelled = { stopped.get() })
                if (stopped.get()) {
                    recording.set(false)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                RawLog.log("mic", "start maxMs=10000")
                val micStartMs = System.currentTimeMillis()
                val result = audioIO.recordWav(
                    context = this,
                    maxDurationMs = 10_000L,
                    isCancelled = { stopped.get() },
                    onReady = { vibrateWake(durationMs = 20L, amplitude = 120) },
                    onStats = { RawLog.log("mic_stats", it) },
                    onPcm = { stream.sendAudio(it) },
                    externalStop = {
                        stream.speechEnded() && stream.hasFinal() &&
                            stream.currentText().isNotBlank() && !looksUnfinished(stream.currentText())
                    },
                    silenceStopProvider = {
                        if (looksUnfinished(lastPartial.get())) UNFINISHED_SILENCE_STOP_MS else 1_100L
                    },
                )
                val audio = result as? AudioIO.RecordResult.Audio
                val micMs = System.currentTimeMillis() - micStartMs
                val streamHasFinal = stream.hasFinal()
                RawLog.log("mic", "end ms=$micMs bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} stopped=${stopped.get()}")
                if ((audio != null || streamHasFinal) && !stopped.get()) {
                    transcribing.set(true)
                }
                recording.set(false)
                if (!stopped.get()) {
                    audioIO.playTone(AudioIO.Tone.LISTEN_END)
                }
                if (stopped.get()) {
                    transcribing.set(false)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                if (audio == null && !streamHasFinal) {
                    transcribing.set(false)
                    overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_000L)
                    mainHandler.post { Toast.makeText(this, "No audio captured", Toast.LENGTH_SHORT).show() }
                    speakBlocking(apiKey, "கேக்கல, திரும்ப சொல்லுங்க.", cacheKey = "no_audio_v2", fallbackTone = AudioIO.Tone.ERROR)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                overlay?.setMood(MascotMood.THINKING)
                val sttStartMs = System.currentTimeMillis()
                val streamResult = stream.awaitFinal(STREAM_FINAL_WAIT_MS)
                streamClosed = true
                if (activeStreamStt === stream) activeStreamStt = null
                val usedStream: Boolean
                val transcript = if (streamResult != null) {
                    usedStream = true
                    streamResult.text
                } else if (audio != null) {
                    usedStream = false
                    val sttClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
                    activeClient = sttClient
                    try {
                        sttClient.transcribe(audio.wav, mode = STT_MODE, keyterms = sttKeyterms)
                    } catch (e: SarvamException) {
                        transcribing.set(false)
                        if (e.statusCode == 499 || stopped.get()) {
                            RawLog.log("stt", "cancelled status=${e.statusCode}")
                            resumeWakeWordIfIdle()
                            return@Thread
                        }
                        RawLog.log("stt", "error status=${e.statusCode}")
                        overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                        mainHandler.post { Toast.makeText(this, "STT error ${e.statusCode}", Toast.LENGTH_SHORT).show() }
                        speakBlocking(apiKey, "Voice error வந்துச்சு.", cacheKey = "stt_err_v2", fallbackTone = AudioIO.Tone.ERROR)
                        resumeWakeWordIfIdle()
                        return@Thread
                    } catch (e: Exception) {
                        transcribing.set(false)
                        if (stopped.get()) {
                            RawLog.log("stt", "cancelled type=${e.javaClass.simpleName}")
                            resumeWakeWordIfIdle()
                            return@Thread
                        }
                        RawLog.log("stt", "error type=${e.javaClass.simpleName}")
                        overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                        mainHandler.post { Toast.makeText(this, "No internet or mic error", Toast.LENGTH_SHORT).show() }
                        val errKey = if (e is UnknownHostException) "" else apiKey
                        speakBlocking(errKey, "Internet இல்ல, இல்ல mic error.", cacheKey = "offline_mic_v2", fallbackTone = AudioIO.Tone.ERROR)
                        resumeWakeWordIfIdle()
                        return@Thread
                    } finally {
                        if (activeClient === sttClient) activeClient = null
                    }
                } else {
                    transcribing.set(false)
                    overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_000L)
                    mainHandler.post { Toast.makeText(this, "No audio captured", Toast.LENGTH_SHORT).show() }
                    speakBlocking(apiKey, "கேக்கல, திரும்ப சொல்லுங்க.", cacheKey = "no_audio_v2", fallbackTone = AudioIO.Tone.ERROR)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                val sttMs = System.currentTimeMillis() - sttStartMs
                pushModelTrace(if (usedStream) "saaras:v4-stream ${sttMs}ms" else "saaras:v4 ${sttMs}ms")
                RawLog.log("stt", "ok mode=$STT_MODE stream=$usedStream keyterms=${sttKeyterms.size} ms=$sttMs chars=${transcript.length}")
                if (stopped.get()) {
                    transcribing.set(false)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                if (!AppMatcher.isUsableCommand(transcript)) {
                    transcribing.set(false)
                    RawLog.log("stt", "rejected chars=${transcript.length}")
                    overlay?.setMood(MascotMood.CONFUSED, autoResetMs = 2_000L)
                    mainHandler.post { Toast.makeText(this, "Could not hear command", Toast.LENGTH_SHORT).show() }
                    speakBlocking(apiKey, "புரியல, திரும்ப சொல்லுங்க.", cacheKey = "no_hear_v2", fallbackTone = AudioIO.Tone.ERROR)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                Log.d(TAG, "stt_ok chars=${transcript.length}")
                mainHandler.post {
                    if (stopped.get()) {
                        transcribing.set(false)
                        resumeWakeWordIfIdle()
                        return@post
                    }
                    Toast.makeText(this, transcript.take(60), Toast.LENGTH_SHORT).show()
                    runTask(transcript, speakOutcome = true)
                    transcribing.set(false)
                }
            } finally {
                if (!streamClosed) stream.close()
                if (activeStreamStt === stream) activeStreamStt = null
            }
        }, "maya-voice-in").start()
    }

    private fun playWakeCue(apiKey: String) {
        val expectedSeq = speechSeq.incrementAndGet()
        val cacheFile = File(cacheDir, "maya_cue_$WAKE_CUE_KEY.wav")
        val start = System.currentTimeMillis()
        val bytes = if (cacheFile.exists() && cacheFile.length() > 44L) {
            runCatching { cacheFile.readBytes() }.getOrNull()
        } else {
            precacheWakeCue()
            null
        }
        if (isSpeechAborted(expectedSeq) { false }) return
        val playedVoice = if (bytes != null && bytes.isNotEmpty()) {
            audioIO.playAudio(
                context = this,
                audioBytes = bytes,
                waitForCompletion = true,
                isCancelled = { isSpeechAborted(expectedSeq) { false } },
            )
        } else {
            false
        }
        if (!playedVoice && !isSpeechAborted(expectedSeq) { false }) {
            audioIO.playTone(AudioIO.Tone.LISTEN_START)
        }
        RawLog.log("wake_cue", "voice=$playedVoice ms=${System.currentTimeMillis() - start}")
    }

    @Suppress("DEPRECATION")
    private fun vibrateWake(durationMs: Long, amplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
        }
    }

    private fun readApiKey(): String {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(MainActivity.KEY_API, "").orEmpty().trim()
    }

    private fun readTrustedContacts(): Set<String> {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(MainActivity.KEY_TRUSTED_CONTACTS, "")
            .orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun buildSttKeyterms(savedContacts: Set<String>): List<String> {
        val saved = savedContacts
            .map { it.trim() }
            .filter { it.length in 2..64 }
        return (STT_KEYTERMS + saved).distinctBy { it.lowercase() }.take(50)
    }

    private fun readDeviceContacts(): List<String> {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val now = System.currentTimeMillis()
        if (cachedDeviceContacts.isNotEmpty() && now - contactsCachedAtMs < CONTACTS_CACHE_TTL_MS) {
            return cachedDeviceContacts
        }
        val names = LinkedHashSet<String>()
        runCatching {
            contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} IS NOT NULL AND ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} != ''",
                null,
                "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC",
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                if (idx >= 0) {
                    while (cursor.moveToNext() && names.size < MAX_DEVICE_CONTACTS) {
                        val name = cursor.getString(idx)?.trim().orEmpty()
                        if (name.length in 2..64) names.add(name)
                    }
                }
            }
        }
        val list = names.toList()
        cachedDeviceContacts = list
        cachedContactIndex = null
        contactsCachedAtMs = now
        return list
    }

    private fun readContactIndex(savedContacts: Set<String>, deviceContacts: List<String>): ContactMatcher.ContactIndex {
        val savedKey = savedContacts.sortedBy { it.lowercase() }.joinToString("|")
        val existing = cachedContactIndex
        if (existing != null && cachedIndexSavedKey == savedKey) return existing
        val built = ContactMatcher.buildIndex(savedContacts.toList() + deviceContacts)
        cachedContactIndex = built
        cachedIndexSavedKey = savedKey
        return built
    }

    private fun readExtraSensitiveApps(): Set<String> =
        SensitiveApps.parseExtra(
            getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(MainActivity.KEY_EXTRA_SENSITIVE_APPS, "").orEmpty(),
        )

    fun runTask(
        goal: String,
        speakOutcome: Boolean = false,
        onFinished: ((LoopResult) -> Unit)? = null,
    ): Boolean {
        if (!running.compareAndSet(false, true)) {
            Toast.makeText(this, "Maya is already running", Toast.LENGTH_SHORT).show()
            return false
        }
        val wantsSpeech = speakOutcome || isTouchExplorationEnabled()
        val apiKey = readApiKey()
        if (apiKey.isEmpty() && QuickIntents.match(goal) == null) {
            running.set(false)
            val result = LoopResult("parse_error", 0, "Missing Sarvam API key")
            Toast.makeText(this, result.summary, Toast.LENGTH_SHORT).show()
            if (wantsSpeech) {
                Thread({
                    speakBlocking("", "Maya-ல Sarvam key save பண்ணுங்க.", cacheKey = "missing_key_v2", fallbackTone = AudioIO.Tone.ERROR)
                }, "maya-tts-err").start()
            }
            onFinished?.invoke(result)
            return true
        }

        stopped.set(false)
        if (!speakOutcome) resetModelTrace()
        wakeDetector?.pause()
        val initialEpoch = session.bumpEpoch()
        session.resetClarify()
        session.clearPendingTasks()
        session.recordUser(goal)
        val currentExecutor = executor ?: ActionExecutor(
            service = this,
            isStopped = { stopped.get() },
            ownUiHidden = { hidden -> overlay?.setOverlayHiddenForGesture(hidden) },
        ).also { executor = it }
        val playbooks = Playbooks.load(this)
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
        RawLog.log("task", "start chars=${goal.length} wantsSpeech=$wantsSpeech trustedCount=${savedContacts.size} epoch=$initialEpoch")

        Thread({
            var epoch = initialEpoch
            var utterance = goal
            var revisionCount = 0
            var flowState: FlowState = FlowState.Idle
            var finalResult = LoopResult("stopped", 0, "Stopped")
            var lockedAlreadyHandled = false
            var alreadySpokeFinal = false

            try {
                while (!stopped.get() && session.isCurrentEpoch(epoch)) {
                    activeClient = client
                    if (ConversationFlow.isCancelOrStop(utterance)) {
                        session.resetAll()
                        finalResult = LoopResult("denied", 0, "Cancelled")
                        break
                    }
                    if (flowState !is FlowState.DraftingMessage && flowState !is FlowState.EditingDraft && MayaPlanner.isPaymentRequest(utterance)) {
                        session.resetAll()
                        finalResult = LoopResult("denied", 0, MayaPlanner.PAYMENT_REFUSAL)
                        break
                    }
                    if (flowState !is FlowState.DraftingMessage && flowState !is FlowState.EditingDraft) {
                        val fastQuick = QuickIntents.match(utterance)
                        if (fastQuick != null) {
                            if ((fastQuick is QuickCommand.OpenSettings || fastQuick is QuickCommand.Navigate) && !ensureUnlocked()) {
                                lockedAlreadyHandled = true
                                finishLocked(client, currentOverlay, wantsSpeech, apiKey, onFinished)
                                return@Thread
                            }
                            val quickResult = executeQuickIntent(fastQuick)
                            if (quickResult != null) {
                                RawLog.log("quick", "cmd=${fastQuick.javaClass.simpleName} status=${quickResult.status}")
                                pushModelTrace("quick intent")
                                session.updateContext(outcome = quickResult.summary)
                                finalResult = quickResult
                                val cue = formatOutcomeSpeech(quickResult)
                                session.recordMaya(cue)
                                postTaskResult(currentOverlay, quickResult, null)
                                if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get() && session.isCurrentEpoch(epoch)) {
                                    speakBlocking(apiKey, cue, pace = CONFIRM_TTS_PACE)
                                    val followUp = listenFollowUpWindow(apiKey, savedContacts, epoch)
                                    if (followUp != null && !stopped.get()) {
                                        epoch = session.bumpEpoch()
                                        revisionCount = 0
                                        flowState = FlowState.Idle
                                        session.resetClarify()
                                        session.recordUser(followUp)
                                        utterance = followUp
                                        currentOverlay?.setMood(MascotMood.THINKING)
                                        continue
                                    }
                                }
                                mainHandler.post { onFinished?.invoke(quickResult) }
                                return@Thread
                            }
                        }
                    }
                    val launchableApps = currentExecutor.listLaunchableApps()
                    val canMatchContacts = ConversationFlow.needsContactMatch(flowState, utterance) &&
                        (flowState is FlowState.DraftingMessage || flowState is FlowState.EditingDraft || shouldMatchContacts(utterance, launchableApps))
                    val deviceContacts = if (canMatchContacts) readDeviceContacts() else emptyList()
                    val contactMatch = if (canMatchContacts && (deviceContacts.isNotEmpty() || savedContacts.isNotEmpty())) {
                        ContactMatcher.match(utterance, readContactIndex(savedContacts, deviceContacts))
                    } else {
                        app.maya.agent.core.ContactMatchResult(utterance, emptyList())
                    }
                    if (deviceContacts.isNotEmpty() || contactMatch.matchedNames.isNotEmpty()) {
                        RawLog.log("contacts", "localCount=${deviceContacts.size} matched=${contactMatch.matchedNames.size}")
                    }

                    var directMessageDecision: PlanDecision.RunTasks? = null
                    if (flowState is FlowState.DraftingMessage || flowState is FlowState.EditingDraft) {
                        when (val action = ConversationFlow.reduce(flowState, utterance, contactMatch.matchedNames)) {
                            FlowAction.CancelAndReset -> {
                                session.resetAll()
                                finalResult = LoopResult("denied", 0, "Cancelled")
                                break
                            }
                            is FlowAction.Ask -> {
                                flowState = action.nextState
                                session.recordMaya(action.question)
                                val answer = promptAndListenUser(
                                    overlayCtrl = currentOverlay,
                                    client = client,
                                    apiKey = apiKey,
                                    cardText = action.question,
                                    spokenText = action.question,
                                    savedContacts = if ((action.nextState as? FlowState.DraftingMessage)?.contact == null) savedContacts else emptySet(),
                                    epoch = epoch,
                                    wantsSpeech = wantsSpeech,
                                    includeAppKeyterms = false,
                                )
                                if (stopped.get() || !session.isCurrentEpoch(epoch)) {
                                    finalResult = LoopResult("stopped", 0, "Stopped")
                                    break
                                }
                                if (answer.isNullOrBlank()) {
                                    finalResult = LoopResult("needs_input", 0, action.question)
                                    alreadySpokeFinal = true
                                    break
                                }
                                session.recordUser(answer)
                                utterance = answer
                                epoch = session.bumpEpoch()
                                continue
                            }
                            is FlowAction.NeedsInput -> {
                                session.resetAll()
                                finalResult = LoopResult("needs_input", 0, action.question)
                                break
                            }
                            is FlowAction.RunMessage -> {
                                flowState = FlowState.Idle
                                directMessageDecision = PlanDecision.RunTasks(
                                    tasks = listOf(
                                        PlannedTask(
                                            goal = "Send message to ${action.contact} on ${action.app}",
                                            app = action.app,
                                            contact = action.contact,
                                            draft = action.draft,
                                        ),
                                    ),
                                    spokenAck = "Sari, anuppuren.",
                                )
                            }
                            is FlowAction.Plan -> Unit
                        }
                    }

                    if (directMessageDecision == null && apiKey.isEmpty()) {
                        finalResult = LoopResult("parse_error", 0, "Missing Sarvam API key")
                        break
                    }

                    val resolvedDecision = if (directMessageDecision != null) {
                        directMessageDecision
                    } else {
                        val fgPkg = currentExecutor.currentPackageName()
                        val screenSummary = if (fgPkg == "com.whatsapp") "" else buildScreenSummary(currentExecutor)
                        val plannerStart = System.currentTimeMillis()
                        val originalReq = (flowState as? FlowState.ClarifyingPlan)?.originalUtterance?.takeIf { it.isNotBlank() }
                        val maxRecent = if (originalReq != null) 3 else 2
                        val plannerPrompt = MayaPlanner.buildUserPrompt(
                            utterance = utterance,
                            sessionSummary = session.formatForPrompt(maxRecentTurns = maxRecent),
                            matchedContacts = contactMatch.matchedNames,
                            foregroundPackage = fgPkg,
                            activeDraftOverride = if (revisionCount > 0) session.activeDraft else null,
                            screenSummary = screenSummary,
                            originalRequest = originalReq,
                        )
                        val decision = try {
                            val rawPlan = callPlannerChat(client, plannerPrompt, epoch)
                            val planMs = System.currentTimeMillis() - plannerStart
                            pushModelTrace("planner ${planMs}ms")
                            val parsed = MayaPlanner.parse(rawPlan)
                            RawLog.log("planner", "ms=$planMs type=${parsed?.javaClass?.simpleName ?: "null"}")
                            parsed
                        } catch (e: SarvamException) {
                            if (e.statusCode == 499 || stopped.get() || !session.isCurrentEpoch(epoch)) {
                                finalResult = LoopResult("stopped", 0, "Stopped")
                            } else {
                                finalResult = LoopResult("api_error", 0, "Sarvam API ${e.statusCode}")
                            }
                            RawLog.log("planner", "error status=${e.statusCode}")
                            break
                        } catch (_: UnknownHostException) {
                            finalResult = LoopResult("offline", 0, "No internet connection")
                            RawLog.log("planner", "error offline")
                            break
                        } catch (e: Exception) {
                            finalResult = if (stopped.get() || !session.isCurrentEpoch(epoch)) {
                                LoopResult("stopped", 0, "Stopped")
                            } else {
                                LoopResult("api_error", 0, e.message?.take(60) ?: "Request failed")
                            }
                            RawLog.log("planner", "error type=${e.javaClass.simpleName}")
                            break
                        }

                        if (stopped.get() || !session.isCurrentEpoch(epoch)) {
                            finalResult = LoopResult("stopped", 0, "Stopped")
                            break
                        }

                        val rawDecision = decision ?: run {
                            if (revisionCount > 0) {
                                PlanDecision.Ask("Enna maathanum? Konjam clear-a sollunga.")
                            } else if (contactMatch.matchedNames.size == 1 || !looksLikeAmbiguousMessage(utterance)) {
                                PlanDecision.RunTasks(
                                    listOf(
                                        PlannedTask(
                                            goal = contactMatch.correctedText,
                                            contact = contactMatch.matchedNames.singleOrNull(),
                                        ),
                                    ),
                                )
                            } else {
                                PlanDecision.Ask("Puriyala, konjam detail-a sollunga?")
                            }
                        }
                        sanitizePlannerDecision(rawDecision, utterance, launchableApps)
                    }

                    when (resolvedDecision) {
                        is PlanDecision.Reply -> {
                            val spokeCancel = ConversationFlow.isCancelOrStop(resolvedDecision.spoken) ||
                                resolvedDecision.spoken.contains("cancel", ignoreCase = true)
                            finalResult = LoopResult(if (spokeCancel) "denied" else "done", 0, resolvedDecision.spoken)
                            if (spokeCancel) {
                                session.resetAll()
                            } else {
                                session.recordMaya(resolvedDecision.spoken)
                                session.updateContext(outcome = resolvedDecision.spoken)
                            }
                            postTaskResult(currentOverlay, finalResult, null)
                            if (wantsSpeech && !stopped.get() && session.isCurrentEpoch(epoch)) {
                                speakBlocking(apiKey, resolvedDecision.spoken, pace = CONFIRM_TTS_PACE)
                                if (!spokeCancel) {
                                    val followUp = listenFollowUpWindow(apiKey, savedContacts, epoch)
                                    if (followUp != null && !stopped.get()) {
                                        epoch = session.bumpEpoch()
                                        revisionCount = 0
                                        flowState = FlowState.Idle
                                        session.resetClarify()
                                        session.recordUser(followUp)
                                        utterance = followUp
                                        currentOverlay?.setMood(MascotMood.THINKING)
                                        continue
                                    }
                                }
                            }
                            mainHandler.post { onFinished?.invoke(finalResult) }
                            return@Thread
                        }
                        is PlanDecision.Ask -> {
                            if (!session.nextClarify()) {
                                session.resetAll()
                                finalResult = LoopResult("needs_input", 0, resolvedDecision.question)
                                alreadySpokeFinal = true
                                break
                            }
                            val promptText = ConversationFlow.formatAskSpeech(resolvedDecision.question, resolvedDecision.candidates)
                            val carriedOrigin = (flowState as? FlowState.ClarifyingPlan)?.originalUtterance?.takeIf { it.isNotBlank() } ?: utterance
                            flowState = FlowState.ClarifyingPlan(promptText, originalUtterance = carriedOrigin)
                            session.recordMaya(promptText)
                            val answer = promptAndListenUser(
                                overlayCtrl = currentOverlay,
                                client = client,
                                apiKey = apiKey,
                                cardText = promptText,
                                spokenText = promptText,
                                savedContacts = savedContacts,
                                epoch = epoch,
                                wantsSpeech = wantsSpeech,
                                includeAppKeyterms = false,
                            )
                            if (stopped.get() || !session.isCurrentEpoch(epoch)) {
                                finalResult = LoopResult("stopped", 0, "Stopped")
                                break
                            }
                            if (answer.isNullOrBlank()) {
                                session.resetAll()
                                finalResult = LoopResult("needs_input", 0, promptText)
                                alreadySpokeFinal = true
                                break
                            }
                            session.recordUser(answer)
                            utterance = answer
                            epoch = session.bumpEpoch()
                            continue
                        }
                        is PlanDecision.RunTasks -> {
                            val gatedTasks = mutableListOf<PlannedTask>()
                            var gateAsk: FlowAction.Ask? = null
                            var gateNeedsInput: String? = null
                            for (rawTask in resolvedDecision.tasks) {
                                val uttLower = utterance.lowercase()
                                val uttIsReadOnly = uttLower.contains("unread") ||
                                    uttLower.contains("read ") ||
                                    uttLower.contains("check ") ||
                                    uttLower.contains("open whatsapp") ||
                                    uttLower.contains("inbox") ||
                                    uttLower.contains("yaar message") ||
                                    uttLower.contains("enna message")
                                val isReadOnlyWhatsApp = rawTask.contact.isNullOrBlank() && rawTask.draft.isNullOrBlank() && uttIsReadOnly
                                val isMsgTask = rawTask.quick == null && !isReadOnlyWhatsApp && (
                                    rawTask.app.equals("whatsapp", ignoreCase = true) ||
                                        (rawTask.app == null && looksLikeAmbiguousMessage(utterance))
                                    )
                                if (isMsgTask && directMessageDecision == null) {
                                    when (val gated = ConversationFlow.gatePlannedMessage(rawTask, utterance, contactMatch.matchedNames, session.remainingClarify())) {
                                        is FlowAction.Ask -> {
                                            gateAsk = gated
                                            break
                                        }
                                        is FlowAction.NeedsInput -> {
                                            gateNeedsInput = gated.question
                                            break
                                        }
                                        is FlowAction.RunMessage -> {
                                            gatedTasks.add(
                                                PlannedTask(
                                                    goal = "Send message to ${gated.contact} on ${gated.app}",
                                                    app = gated.app,
                                                    contact = gated.contact,
                                                    draft = gated.draft,
                                                ),
                                            )
                                        }
                                        else -> gatedTasks.add(rawTask)
                                    }
                                } else {
                                    gatedTasks.add(rawTask)
                                }
                            }
                            if (gateAsk != null) {
                                session.nextClarify()
                                flowState = gateAsk.nextState
                                session.recordMaya(gateAsk.question)
                                val wantContactHint = (gateAsk.nextState as? FlowState.DraftingMessage)?.contact == null
                                val answer = promptAndListenUser(
                                    overlayCtrl = currentOverlay,
                                    client = client,
                                    apiKey = apiKey,
                                    cardText = gateAsk.question,
                                    spokenText = gateAsk.question,
                                    savedContacts = if (wantContactHint) savedContacts else emptySet(),
                                    epoch = epoch,
                                    wantsSpeech = wantsSpeech,
                                    includeAppKeyterms = false,
                                )
                                if (stopped.get() || !session.isCurrentEpoch(epoch)) {
                                    finalResult = LoopResult("stopped", 0, "Stopped")
                                    break
                                }
                                if (answer.isNullOrBlank()) {
                                    session.resetAll()
                                    finalResult = LoopResult("needs_input", 0, gateAsk.question)
                                    alreadySpokeFinal = true
                                    break
                                }
                                session.recordUser(answer)
                                utterance = answer
                                epoch = session.bumpEpoch()
                                continue
                            }
                            if (gateNeedsInput != null) {
                                session.resetAll()
                                finalResult = LoopResult("needs_input", 0, gateNeedsInput)
                                break
                            }
                            flowState = FlowState.Idle
                            session.setPendingTasks(gatedTasks)
                            if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get() && session.isCurrentEpoch(epoch)) {
                                speechSeq.incrementAndGet()
                                val ackText = resolvedDecision.spokenAck.ifBlank { "சரி, பண்றேன்." }
                                val ackKey = if (resolvedDecision.spokenAck.isBlank()) "on_it_v2" else null
                                speakAsync(apiKey, ackText, cacheKey = ackKey)
                            }
                            var revisedNext: String? = null
                            var completedSummary = resolvedDecision.spokenAck.ifBlank { "Done" }
                            while (!stopped.get() && session.isCurrentEpoch(epoch)) {
                                val task = session.popNextTask() ?: break
                                if (task.quick != null) {
                                    if ((task.quick is QuickCommand.OpenSettings || task.quick is QuickCommand.Navigate) && !ensureUnlocked()) {
                                        lockedAlreadyHandled = true
                                        finishLocked(client, currentOverlay, wantsSpeech, apiKey, onFinished)
                                        return@Thread
                                    }
                                    val qRes = executeQuickIntent(task.quick)
                                    if (qRes == null) {
                                        finalResult = LoopResult("execute_failed", 0, "Action failed")
                                        session.clearPendingTasks()
                                        break
                                    }
                                    finalResult = qRes
                                    completedSummary = qRes.summary
                                    session.updateContext(outcome = qRes.summary)
                                    continue
                                }

                                if (!ensureUnlocked()) {
                                    lockedAlreadyHandled = true
                                    finishLocked(client, currentOverlay, wantsSpeech, apiKey, onFinished)
                                    return@Thread
                                }

                                val openedDirect = task.app.equals("whatsapp", ignoreCase = true) &&
                                    !task.contact.isNullOrBlank() &&
                                    !task.draft.isNullOrBlank() &&
                                    openWhatsAppDirect(task.contact, task.draft, currentExecutor, epoch)
                                var loopGoal = task.goal
                                if (!openedDirect) {
                                    val searchLink = deriveSearchDeepLink(task, launchableApps)
                                        ?: if (resolvedDecision.tasks.size == 1) {
                                            deriveSearchDeepLink(task.copy(goal = utterance), launchableApps)
                                        } else {
                                            null
                                        }
                                    if (searchLink != null &&
                                        openAppLink(searchLink.first, LinkAction.SEARCH, searchLink.second, currentExecutor, epoch)
                                    ) {
                                        if (searchLink.third && !FOLLOW_UP_ACTION_REGEX.containsMatchIn(utterance) &&
                                            !FOLLOW_UP_ACTION_REGEX.containsMatchIn(task.goal)
                                        ) {
                                            finalResult = LoopResult("done", 0, "Opened search for ${searchLink.second}")
                                            completedSummary = finalResult.summary
                                            session.updateContext(
                                                app = task.app,
                                                outcome = finalResult.summary,
                                            )
                                            continue
                                        }
                                        loopGoal = DeepLinks.handoffGoal(LinkAction.SEARCH, searchLink.second, task.goal)
                                    } else {
                                        task.app?.let { openPlannedApp(it, currentExecutor, epoch) }
                                    }
                                }
                                val keepPrior = revisionCount > 0
                                session.updateContext(
                                    app = task.app ?: if (keepPrior) session.activeApp else null,
                                    contact = task.contact ?: if (keepPrior) session.activeContact else null,
                                    draft = task.draft ?: if (keepPrior) session.activeDraft else null,
                                )

                                var liveNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
                                val activeEpoch = epoch
                                val runtime = object : AgentRuntime {
                                    override fun captureTree(): ScreenTree {
                                        val prev = liveNodes.values.toList()
                                        val captured = currentExecutor.captureScreen()
                                        liveNodes = captured.liveNodes
                                        currentExecutor.recycleLiveNodes(prev)
                                        return captured.tree
                                    }

                                    override fun askModel(systemPrompt: String, userPrompt: String): String {
                                        val llmStart = System.currentTimeMillis()
                                        RawLog.log("llm_req", "chars=${userPrompt.length}")
                                        val reply = client.chat(
                                            systemPrompt,
                                            userPrompt,
                                            model = SarvamClient.MODEL_CONVERSATIONS,
                                            maxTokens = ACTION_MAX_TOKENS,
                                            disableReasoning = true,
                                        )
                                        val llmMs = System.currentTimeMillis() - llmStart
                                        pushModelTrace("105b-conv ${llmMs}ms")
                                        RawLog.log("llm_res", "ms=$llmMs chars=${reply.length}")
                                        return reply
                                    }

                                    override fun askVision(systemPrompt: String, userPrompt: String): String? {
                                        if (currentExecutor.isForegroundSensitive()) {
                                            RawLog.log("vision", "skip reason=sensitive")
                                            return null
                                        }
                                        val imageBytes = captureScreenshotJpeg() ?: return null
                                        val vStart = System.currentTimeMillis()
                                        RawLog.log("vision_req", "bytes=${imageBytes.size} chars=${userPrompt.length}")
                                        val reply = client.chatWithScreenshot(systemPrompt, userPrompt, imageBytes)
                                        val vMs = System.currentTimeMillis() - vStart
                                        pushModelTrace("qwen38-27b ${vMs}ms")
                                        RawLog.log("vision_res", "ms=$vMs chars=${reply.length}")
                                        return reply
                                    }

                                    override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? {
                                        return try {
                                            val state = JSONObject()
                                                .put("package", tree.packageName)
                                                .put("action", action.toString())
                                                .put("label", target?.label.orEmpty())
                                                .put("viewId", target?.viewId.orEmpty())
                                                .put("role", target?.role.orEmpty())
                                            val riskQuestion = JSONObject()
                                                .put("type", "noul")
                                                .put("instructions", "Is tapping this element risky, irreversible, or financially sensitive?")
                                            val questions = JSONObject()
                                                .put(RISK_QUESTION, riskQuestion)
                                            val pStart = System.currentTimeMillis()
                                            val decision = client.decide(state, questions)
                                            val score = decision.probabilityYes(RISK_QUESTION)
                                            val pMs = System.currentTimeMillis() - pStart
                                            val scoreLabel = score?.let { "%.2f".format(it) } ?: "null"
                                            pushModelTrace("prism $scoreLabel ${pMs}ms")
                                            RawLog.log("prism", "ms=$pMs score=$score pkg=${tree.packageName}")
                                            score
                                        } catch (e: SarvamException) {
                                            RawLog.log("prism", "error status=${e.statusCode}")
                                            null
                                        } catch (e: Exception) {
                                            RawLog.log("prism", "error type=${e.javaClass.simpleName}")
                                            null
                                        }
                                    }

                                    override fun confirm(prompt: String): Boolean {
                                        return confirmAction(prompt, allowAutoSend = false, allowRevise = false) == ConfirmOutcome.Approve
                                    }

                                    override fun confirm(prompt: String, allowAutoSend: Boolean): Boolean {
                                        return confirmAction(prompt, allowAutoSend = allowAutoSend, allowRevise = false) == ConfirmOutcome.Approve
                                    }

                                    override fun confirmAction(
                                        prompt: String,
                                        allowAutoSend: Boolean,
                                        allowRevise: Boolean,
                                    ): ConfirmOutcome {
                                        val overlayCtrl = currentOverlay ?: return ConfirmOutcome.Deny
                                        return runConfirmInteraction(
                                            overlayCtrl = overlayCtrl,
                                            client = client,
                                            apiKey = apiKey,
                                            prompt = prompt,
                                            allowAutoSend = allowAutoSend,
                                            allowRevise = allowRevise,
                                            wantsSpeech = wantsSpeech,
                                            savedContacts = savedContacts,
                                            epoch = activeEpoch,
                                        )
                                    }

                                    override fun askUser(question: String): String? {
                                        if (!session.nextClarify()) return null
                                        session.recordMaya(question)
                                        val answer = promptAndListenUser(
                                            overlayCtrl = currentOverlay,
                                            client = client,
                                            apiKey = apiKey,
                                            cardText = question,
                                            spokenText = question,
                                            savedContacts = savedContacts,
                                            epoch = activeEpoch,
                                            wantsSpeech = wantsSpeech,
                                        )
                                        if (!answer.isNullOrBlank()) session.recordUser(answer)
                                        return answer
                                    }

                                    override fun isEpochCurrent(): Boolean = session.isCurrentEpoch(activeEpoch)

                                    override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                                        val pkg = snapshot?.packageName.orEmpty()
                                        val live = snapshot?.let { liveNodes[it.id] }
                                        val ok = currentExecutor.execute(
                                            action = action,
                                            snapshot = snapshot,
                                            liveNode = live,
                                            screenWidth = metrics.widthPixels,
                                            screenHeight = metrics.heightPixels,
                                        )
                                        if (action !is Action.Wait) {
                                            RawLog.log(
                                                "execute",
                                                "action=${action.javaClass.simpleName} pkg=$pkg role=${snapshot?.role.orEmpty()} click=${snapshot?.clickable} edit=${snapshot?.editable} hasId=${!snapshot?.viewId.isNullOrBlank()} hasContact=${!snapshot?.activeContact.isNullOrBlank()} ok=$ok abort=${currentExecutor.lastAbortReason.orEmpty()}",
                                            )
                                        }
                                        return ok
                                    }

                                    override fun isSensitiveApp(appName: String): Boolean = currentExecutor.isSensitiveAppQuery(appName)

                                    override fun wasSensitiveAbort(): Boolean = currentExecutor.lastSensitiveAbort

                                    override fun lastAbortReason(): String? = currentExecutor.lastAbortReason

                                    override fun isStopped(): Boolean = stopped.get()
                                }

                                val loopContacts = listOfNotNull(task.contact).ifEmpty { contactMatch.matchedNames }
                                val resolvedExpectedContact = task.contact ?: contactMatch.matchedNames.singleOrNull()
                                val isMessagingTask = task.contact != null ||
                                    task.app.equals("whatsapp", ignoreCase = true) ||
                                    task.app.equals("instagram", ignoreCase = true) ||
                                    task.app.equals("telegram", ignoreCase = true) ||
                                    task.app.equals("messages", ignoreCase = true)
                                val taskDraft = if (isMessagingTask) task.draft else null
                                val taskResult = AgentLoop(
                                    runtime = runtime,
                                    trustedContacts = savedContacts,
                                    matchedContacts = loopContacts,
                                    expectedContact = resolvedExpectedContact,
                                    pinnedDraft = taskDraft,
                                    playbooks = playbooks,
                                    maxClarifyTurns = session.remainingClarify(),
                                    screenWidth = metrics.widthPixels,
                                    screenHeight = metrics.heightPixels,
                                    settleMs = 350L,
                                    onEvent = { ev -> RawLog.log("agent", ev.replace(OPEN_EVENT_REGEX, "Open")) },
                                ).run(loopGoal)
                                finalResult = taskResult

                                when (taskResult.status) {
                                    "revise" -> {
                                        if (revisionCount >= MAX_REVISE_LOOPS) {
                                            finalResult = LoopResult("denied", taskResult.steps, "Cancelled")
                                            session.resetAll()
                                            break
                                        }
                                        revisionCount++
                                        val editContact = resolvedExpectedContact ?: session.activeContact.orEmpty()
                                        val editDraft = taskDraft ?: session.activeDraft.orEmpty()
                                        if (editContact.isNotEmpty()) {
                                            flowState = FlowState.EditingDraft(
                                                contact = editContact,
                                                oldDraft = editDraft,
                                                app = task.app ?: "whatsapp",
                                            )
                                        }
                                        session.recordUser(taskResult.summary)
                                        session.clearPendingTasks()
                                        revisedNext = taskResult.summary
                                        break
                                    }
                                    "done" -> {
                                        completedSummary = taskResult.summary
                                        if (isMessagingTask) {
                                            session.resetAll()
                                        } else {
                                            session.updateContext(outcome = taskResult.summary)
                                        }
                                    }
                                    else -> {
                                        session.resetAll()
                                        break
                                    }
                                }
                            }

                            if (revisedNext != null && !stopped.get()) {
                                epoch = session.bumpEpoch()
                                utterance = revisedNext!!
                                currentOverlay?.setMood(MascotMood.THINKING)
                                continue
                            }

                            if (finalResult.status == "done" && resolvedDecision.tasks.size > 1) {
                                finalResult = finalResult.copy(summary = completedSummary.ifBlank { "Done" })
                            }
                            if (finalResult.status == "done" && wantsSpeech && apiKey.isNotEmpty() && !stopped.get() && session.isCurrentEpoch(epoch)) {
                                val speakText = formatOutcomeSpeech(finalResult)
                                session.recordMaya(speakText)
                                postTaskResult(currentOverlay, finalResult, null)
                                speakBlocking(
                                    apiKey = apiKey,
                                    text = speakText,
                                    cacheKey = outcomeCacheKey(finalResult),
                                    pace = if (outcomeCacheKey(finalResult) == null) CONFIRM_TTS_PACE else 1.0,
                                )
                                val followUp = listenFollowUpWindow(apiKey, savedContacts, epoch)
                                if (followUp != null && !stopped.get()) {
                                    epoch = session.bumpEpoch()
                                    revisionCount = 0
                                    session.resetClarify()
                                    session.recordUser(followUp)
                                    utterance = followUp
                                    currentOverlay?.setMood(MascotMood.THINKING)
                                    continue
                                }
                                mainHandler.post { onFinished?.invoke(finalResult) }
                                return@Thread
                            }
                            break
                        }
                    }
                }
            } finally {
                if (activeClient === client) activeClient = null
                if (!lockedAlreadyHandled) {
                    running.set(false)
                    resumeWakeWordIfIdle()
                }
            }

            if (lockedAlreadyHandled) return@Thread

            postTaskResult(currentOverlay, finalResult, onFinished)
            if (!alreadySpokeFinal && wantsSpeech && finalResult.summary.isNotBlank() && finalResult.status != "stopped" && !stopped.get()) {
                val online = finalResult.status != "offline" && finalResult.status != "api_error"
                val cacheKey = outcomeCacheKey(finalResult)
                val tone = if (finalResult.status == "done") null else AudioIO.Tone.ERROR
                val speakText = formatOutcomeSpeech(finalResult)
                session.recordMaya(speakText)
                speakBlocking(
                    apiKey = if (online) apiKey else "",
                    text = speakText,
                    cacheKey = cacheKey,
                    fallbackTone = tone,
                    pace = if (cacheKey == null) CONFIRM_TTS_PACE else 1.0,
                )
            }
        }, "maya-agent-loop").start()
        return true
    }

    private fun postTaskResult(
        currentOverlay: OverlayController?,
        result: LoopResult,
        onFinished: ((LoopResult) -> Unit)?,
    ) {
        mainHandler.post {
            RawLog.log("result", "status=${result.status} steps=${result.steps}")
            if (result.status == "masked") pushModelTrace("masked")
            val endMood = when (result.status) {
                "done" -> MascotMood.DONE
                "masked", "locked" -> MascotMood.GUARD
                "stopped" -> MascotMood.PUFF
                "denied", "max_steps" -> MascotMood.DEADPAN
                "parse_error", "needs_input" -> MascotMood.CONFUSED
                else -> MascotMood.ERROR
            }
            currentOverlay?.setMood(endMood, autoResetMs = 2_500L)
            Toast.makeText(this, "${result.status}: ${result.summary}", Toast.LENGTH_SHORT).show()
            onFinished?.invoke(result)
        }
    }

    private fun callPlannerChat(client: SarvamClient, plannerPrompt: String, epoch: Long): String {
        return try {
            try {
                client.chat(
                    MayaPlanner.SYSTEM_PROMPT,
                    plannerPrompt,
                    model = SarvamClient.MODEL_105B,
                    maxTokens = MayaPlanner.MAX_TOKENS,
                    disableReasoning = true,
                    jsonMode = true,
                )
            } catch (e: SarvamException) {
                if (e.statusCode == 502 && e.message == "truncated reply" && !stopped.get() && session.isCurrentEpoch(epoch)) {
                    RawLog.log("planner", "truncate_retry model=105b")
                    client.chat(
                        MayaPlanner.SYSTEM_PROMPT,
                        plannerPrompt,
                        model = SarvamClient.MODEL_105B,
                        maxTokens = MayaPlanner.MAX_TOKENS,
                        disableReasoning = true,
                        jsonMode = true,
                    )
                } else {
                    throw e
                }
            }
        } catch (e: SarvamException) {
            if (e.statusCode == 400 && !stopped.get() && session.isCurrentEpoch(epoch)) {
                RawLog.log("planner", "fallback_model=105b-conversations reason=400")
                client.chat(
                    MayaPlanner.SYSTEM_PROMPT,
                    plannerPrompt,
                    model = SarvamClient.MODEL_CONVERSATIONS,
                    maxTokens = MayaPlanner.MAX_TOKENS,
                    disableReasoning = true,
                    jsonMode = true,
                )
            } else {
                throw e
            }
        }
    }

    private fun looksLikeAmbiguousMessage(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("message", "msg", "whatsapp", "anuppu", "bhejo", "pampu", "tell ", "text ").any { lower.contains(it) }
    }

    private fun shouldMatchContacts(text: String, apps: List<app.maya.agent.core.AppEntry>): Boolean {
        val lower = text.lowercase()
        val personCues = listOf(
            "message", "msg", "whatsapp", "tell ", "ask ", "reply", "ping", "call", "dial",
            "anuppu", "anuppunga", "bhejo", "pampu", "pampinchu", "kitta", "-ku", "kku",
        )
        if (personCues.any { lower.contains(it) }) return true
        val nonMsgApps = apps.filter { app ->
            val lbl = app.label.trim().lowercase()
            lbl.length >= 4 && lbl !in setOf("maya", "whatsapp", "messages", "instagram", "telegram", "phone", "contacts")
        }
        return nonMsgApps.none { app ->
            Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(app.label.trim().lowercase())}([^\\p{L}\\p{N}]|$)")
                .containsMatchIn(lower)
        }
    }

    private fun sanitizePlannerDecision(
        decision: PlanDecision,
        utterance: String,
        apps: List<app.maya.agent.core.AppEntry>,
    ): PlanDecision {
        if (decision !is PlanDecision.RunTasks) return decision
        val lower = utterance.lowercase()
        if (lower.contains("settings") || lower.contains("wi-fi") || lower.contains("wifi") || lower.contains("bluetooth") || lower.contains("brightness")) {
            return decision
        }
        val explicitApp = apps.firstOrNull { app ->
            val lbl = app.label.trim().lowercase()
            lbl.length >= 4 && lbl !in setOf("maya", "settings", "phone", "files", "camera", "notes") &&
                Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(lbl)}([^\\p{L}\\p{N}]|$)").containsMatchIn(lower)
        } ?: return decision
        val cleaned = decision.tasks
            .filterNot { it.quick is QuickCommand.OpenSettings }
            .map { task ->
                if (task.quick == null && task.app.equals("settings", ignoreCase = true)) {
                    task.copy(app = explicitApp.label.lowercase())
                } else {
                    task
                }
            }
        return if (cleaned.isEmpty()) {
            PlanDecision.RunTasks(listOf(PlannedTask(goal = utterance, app = explicitApp.label.lowercase())), decision.spokenAck)
        } else {
            decision.copy(tasks = cleaned)
        }
    }

    private fun buildScreenSummary(currentExecutor: ActionExecutor): String {
        val captured = runCatching { currentExecutor.captureScreen() }.getOrNull() ?: return ""
        return try {
            val tree = captured.tree
            if (tree.sensitiveMasked) return ""
            tree.nodes
                .asSequence()
                .map { redactOtpLabel(it.label).replace('<', ' ').replace('>', ' ').replace(Regex("\\s+"), " ").trim() }
                .filter { it.length >= 2 }
                .distinct()
                .take(25)
                .map { it.take(80) }
                .joinToString("\n")
        } finally {
            currentExecutor.recycleLiveNodes(captured.liveNodes.values.toList())
        }
    }

    private fun promptAndListenUser(
        overlayCtrl: OverlayController?,
        client: SarvamClient,
        apiKey: String,
        cardText: String,
        spokenText: String,
        savedContacts: Set<String>,
        epoch: Long,
        wantsSpeech: Boolean,
        includeAppKeyterms: Boolean = true,
    ): String? {
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return null
        val canRecord = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (overlayCtrl != null) {
            overlayCtrl.startConfirmPrompt(
                message = cardText,
                spokenAnnouncement = spokenText,
                showAllowButton = false,
                showReplyButton = true,
                isStopped = { stopped.get() || !session.isCurrentEpoch(epoch) },
            )
        }
        try {
            if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get() && session.isCurrentEpoch(epoch)) {
                speakBlocking(
                    apiKey = apiKey,
                    text = spokenText,
                    stopIf = { !session.isCurrentEpoch(epoch) || (overlayCtrl != null && !overlayCtrl.isConfirmPending()) },
                    pace = CONFIRM_TTS_PACE,
                )
            }
            if (stopped.get() || !session.isCurrentEpoch(epoch)) return null
            if (!canRecord) {
                overlayCtrl?.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 20_000L)
                return null
            }
            Thread.sleep(150L)
            if (stopped.get() || !session.isCurrentEpoch(epoch)) return null
            val choiceIfEarly = if (overlayCtrl != null && !overlayCtrl.isConfirmPending()) {
                overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 1L)
            } else {
                null
            }
            if (choiceIfEarly == ConfirmChoice.CANCEL) return null
            val transcript = captureAndTranscribe(
                client = client,
                savedContacts = savedContacts,
                maxDurationMs = 8_000L,
                noSpeechTimeoutMs = 5_500L,
                silenceStopMs = SHORT_SILENCE_STOP_MS,
                includeAppKeyterms = includeAppKeyterms,
                isCancelled = {
                    stopped.get() || !session.isCurrentEpoch(epoch) ||
                        (overlayCtrl != null && overlayCtrl.wasCancelPressed())
                },
                logPrefix = "ask",
            )
            if (overlayCtrl != null && overlayCtrl.wasCancelPressed()) return null
            return transcript?.takeIf { it.isNotBlank() }
        } finally {
            overlayCtrl?.cancelConfirm()
        }
    }

    private fun listenFollowUpWindow(
        apiKey: String,
        savedContacts: Set<String>,
        epoch: Long,
    ): String? {
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return null
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        Thread.sleep(150L)
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return null
        overlay?.setMood(MascotMood.LISTENING)
        val prevClient = activeClient
        val followClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) })
        activeClient = followClient
        return try {
            val raw = captureAndTranscribe(
                client = followClient,
                savedContacts = savedContacts,
                maxDurationMs = 8_000L,
                noSpeechTimeoutMs = FOLLOW_UP_WINDOW_MS,
                silenceStopMs = SHORT_SILENCE_STOP_MS,
                isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) },
                logPrefix = "followup",
            )
            raw?.takeIf { AppMatcher.isUsableCommand(it) && !ConversationFlow.isCancelOrStop(it) }
        } finally {
            if (activeClient === followClient) activeClient = prevClient
            if (!stopped.get() && session.isCurrentEpoch(epoch)) {
                overlay?.setMood(MascotMood.IDLE)
            }
        }
    }

    private fun captureAndTranscribe(
        client: SarvamClient,
        savedContacts: Set<String>,
        maxDurationMs: Long,
        noSpeechTimeoutMs: Long,
        silenceStopMs: Long = 1_100L,
        includeAppKeyterms: Boolean = true,
        isCancelled: () -> Boolean,
        logPrefix: String,
    ): String? {
        RawLog.log("${logPrefix}_mic", "start maxMs=$maxDurationMs noSpeechMs=$noSpeechTimeoutMs")
        val result = audioIO.recordWav(
            context = this,
            maxDurationMs = maxDurationMs,
            noSpeechTimeoutMs = noSpeechTimeoutMs,
            silenceStopMs = silenceStopMs,
            isCancelled = isCancelled,
            onStats = { RawLog.log("${logPrefix}_mic_stats", it) },
        )
        val audio = result as? AudioIO.RecordResult.Audio
        RawLog.log("${logPrefix}_mic", "end bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName}")
        if (audio == null || isCancelled()) return null
        return runCatching {
            val keyterms = if (includeAppKeyterms) {
                buildSttKeyterms(savedContacts)
            } else {
                savedContacts.map { it.trim() }.filter { it.length in 2..64 }.distinctBy { it.lowercase() }.take(50)
            }
            val text = client.transcribe(audio.wav, mode = STT_MODE, keyterms = keyterms)
            RawLog.log("${logPrefix}_stt", "chars=${text.length} keyterms=${keyterms.size}")
            text.trim()
        }.onFailure { err ->
            RawLog.log("${logPrefix}_stt", "error type=${err.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun ensureUnlocked(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return true
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val screenOff = pm != null && !pm.isInteractive
        if (!km.isKeyguardLocked && !screenOff) return true
        if (km.isKeyguardSecure) {
            RawLog.log("unlock", "blocked reason=secure_keyguard")
            return false
        }
        RawLog.log("unlock", "start locked=${km.isKeyguardLocked} screenOff=$screenOff")
        val ok = UnlockActivity.requestUnlock(this, timeoutMs = 2_500L)
        RawLog.log("unlock", "end ok=$ok locked=${km.isKeyguardLocked} interactive=${pm?.isInteractive}")
        return ok && !km.isKeyguardLocked
    }

    private fun finishLocked(
        client: SarvamClient,
        currentOverlay: OverlayController?,
        wantsSpeech: Boolean,
        apiKey: String,
        onFinished: ((LoopResult) -> Unit)?,
    ) {
        if (activeClient === client) activeClient = null
        running.set(false)
        val result = LoopResult("locked", 0, "Unlock your phone first")
        RawLog.log("result", "status=locked steps=0")
        mainHandler.post {
            currentOverlay?.setMood(MascotMood.GUARD, autoResetMs = 2_500L)
            Toast.makeText(this, result.summary, Toast.LENGTH_SHORT).show()
            onFinished?.invoke(result)
        }
        if (wantsSpeech && !stopped.get()) {
            speakBlocking(
                apiKey = apiKey,
                text = formatOutcomeSpeech(result),
                fallbackTone = AudioIO.Tone.ERROR,
                pace = CONFIRM_TTS_PACE,
            )
        }
        resumeWakeWordIfIdle()
    }

    private fun resolveWhatsAppNumber(contactName: String): String? {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val rows = ArrayList<ContactPhoneRow>()
        runCatching {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.RawContacts.ACCOUNT_TYPE,
                    ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED,
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ? COLLATE NOCASE",
                arrayOf(contactName.trim()),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (rows.size >= 200) return null
                    val name = c.getString(0).orEmpty().trim()
                    val number = c.getString(1).orEmpty().trim()
                    if (name.isEmpty() || number.isEmpty()) continue
                    rows.add(
                        ContactPhoneRow(
                            name = name,
                            number = number,
                            contactId = c.getLong(6),
                            onWhatsApp = c.getString(2) == "com.whatsapp",
                            primary = c.getInt(3) == 1,
                            mobile = c.getInt(4) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
                            timesContacted = c.getInt(5),
                        ),
                    )
                }
            }
        }
        return ContactMatcher.pickBestWhatsAppNumber(contactName, rows)
    }

    private fun openWhatsAppDirect(
        contact: String,
        draft: String,
        currentExecutor: ActionExecutor,
        epoch: Long,
    ): Boolean {
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return false
        if (SensitiveApps.isSensitive("com.whatsapp", readExtraSensitiveApps())) return false
        if (packageManager.getLaunchIntentForPackage("com.whatsapp") == null) return false
        val number = resolveWhatsAppNumber(contact) ?: return false
        val uri = android.net.Uri.parse(
            "https://api.whatsapp.com/send?phone=$number&text=" + android.net.Uri.encode(draft),
        )
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage("com.whatsapp")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)
        RawLog.log("preopen", "pkg=com.whatsapp source=whatsapp_deeplink ok=$launched")
        if (!launched) return false
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline && !stopped.get() && session.isCurrentEpoch(epoch)) {
            Thread.sleep(150L)
            val root = rootInActiveWindow ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            var entryNodes: List<AccessibilityNodeInfo>? = null
            try {
                if (pkg == "android") return true
                if (pkg == "com.whatsapp") {
                    entryNodes = root.findAccessibilityNodeInfosByViewId("com.whatsapp:id/entry")
                    if (entryNodes?.any { it.isVisibleToUser } == true) return true
                }
            } finally {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    entryNodes?.forEach { node -> runCatching { @Suppress("DEPRECATION") node.recycle() } }
                    runCatching { @Suppress("DEPRECATION") root.recycle() }
                }
            }
        }
        return currentExecutor.currentPackageName() == "com.whatsapp"
    }

    private fun looksUnfinished(text: String): Boolean {
        val clean = text.trim().trimEnd('.', ',', '?', '!')
        if (clean.isEmpty()) return false
        return UNFINISHED_END_REGEX.containsMatchIn(clean) || BARE_COMMAND_REGEX.matches(clean)
    }

    private fun launchIntentSpec(spec: IntentSpec): Boolean {
        val intent = Intent(spec.action).apply {
            spec.data?.let { data = Uri.parse(it) }
            spec.packageName?.let { setPackage(it) }
            spec.type?.let { type = it }
            spec.extras.forEach { (k, v) -> putExtra(k, v) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(packageManager) == null) return false
        return runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun deriveSearchDeepLink(task: PlannedTask, apps: List<app.maya.agent.core.AppEntry>): Triple<String, String, Boolean>? {
        if (!task.contact.isNullOrBlank() || !task.draft.isNullOrBlank()) return null
        val appKey = task.app?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val target = apps.firstOrNull { app ->
            app.packageName.equals(appKey, ignoreCase = true) ||
                app.label.trim().equals(appKey, ignoreCase = true)
        } ?: return null
        if (!DeepLinks.supports(target.packageName, LinkAction.SEARCH)) return null
        val match = SEARCH_GOAL_REGEX.find(task.goal.trim()) ?: return null
        val verb = match.groupValues[1].lowercase()
        val query = match.groupValues[2].trim().trim('"', '\'', '.', '!', '?')
        if (query.length < 2) return null
        val qLower = query.lowercase()
        if (qLower == target.label.trim().lowercase() || qLower == appKey || qLower in NON_SEARCH_DESTS) return null
        val pureSearch = verb.startsWith("search") || verb.startsWith("find") || verb.startsWith("look")
        return Triple(target.packageName, query, pureSearch)
    }

    private fun openAppLink(
        pkg: String,
        action: LinkAction,
        query: String,
        currentExecutor: ActionExecutor,
        epoch: Long,
    ): Boolean {
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return false
        if (SensitiveApps.isSensitive(pkg, readExtraSensitiveApps())) return false
        val spec = DeepLinks.build(pkg, action, query) ?: return false
        val launched = launchIntentSpec(spec)
        RawLog.log("app_link", "pkg=$pkg action=$action ok=$launched chars=${query.length}")
        if (!launched) return false
        val deadline = System.currentTimeMillis() + LINK_FOREGROUND_MS
        while (System.currentTimeMillis() < deadline && !stopped.get() && session.isCurrentEpoch(epoch)) {
            Thread.sleep(150L)
            if (currentExecutor.currentPackageName() == pkg) {
                Thread.sleep(LINK_SETTLE_MS)
                return !stopped.get() && session.isCurrentEpoch(epoch)
            }
        }
        return currentExecutor.currentPackageName() == pkg
    }

    private fun openPlannedApp(appQuery: String, currentExecutor: ActionExecutor, epoch: Long) {
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return
        val clean = appQuery.trim().lowercase()
        if (clean.isEmpty()) return
        val target = currentExecutor.listLaunchableApps().firstOrNull { app ->
            app.packageName.equals(clean, ignoreCase = true) ||
                app.label.trim().equals(clean, ignoreCase = true)
        } ?: return
        if (SensitiveApps.isSensitive(target.packageName, readExtraSensitiveApps())) return
        val prevPkg = currentExecutor.currentPackageName()
        if (prevPkg == target.packageName) return
        if (stopped.get() || !session.isCurrentEpoch(epoch)) return
        RawLog.log("preopen", "pkg=${target.packageName} source=planner")
        if (!currentExecutor.openPackageComponent(target.packageName, target.activityName)) return
        val deadline = System.currentTimeMillis() + AgentLoop.OPEN_SETTLE_MS
        while (System.currentTimeMillis() < deadline && !stopped.get() && session.isCurrentEpoch(epoch)) {
            Thread.sleep(150L)
            val cur = currentExecutor.currentPackageName()
            if (cur == target.packageName || (cur == "android" && prevPkg != "android")) break
        }
    }

    private fun isTouchExplorationEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        return am?.isTouchExplorationEnabled == true
    }

    private fun runConfirmInteraction(
        overlayCtrl: OverlayController,
        client: SarvamClient,
        apiKey: String,
        prompt: String,
        allowAutoSend: Boolean,
        allowRevise: Boolean,
        wantsSpeech: Boolean,
        savedContacts: Set<String>,
        epoch: Long,
    ): ConfirmOutcome {
        val isWhatsAppSend = allowAutoSend || prompt.startsWith("[whatsapp] Send to ")
        val voiceGrace = isWhatsAppSend && wantsSpeech && apiKey.isNotEmpty() &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val cardPrompt = if (voiceGrace) "$prompt\n(Say send, cancel, or a change)" else prompt
        val spokenPrompt = if (isWhatsAppSend) {
            formatMessagePreviewSpeech(prompt)
        } else {
            "${formatConfirmForSpeech(prompt)} Allow இல்ல cancel?"
        }
        val allowText = if (isWhatsAppSend) "Send" else "Allow"
        if (!overlayCtrl.startConfirmPrompt(
                message = cardPrompt,
                spokenAnnouncement = spokenPrompt,
                allowLabel = allowText,
                showAllowButton = true,
                showReplyButton = allowRevise && isWhatsAppSend,
                isStopped = { stopped.get() || !session.isCurrentEpoch(epoch) },
            )
        ) {
            RawLog.log("confirm", "start_failed autoSend=$allowAutoSend")
            return ConfirmOutcome.Deny
        }
        RawLog.log("confirm", "start autoSend=$allowAutoSend voiceGrace=$voiceGrace revise=$allowRevise")
        return try {
            speechSeq.incrementAndGet()
            activeSpeechClient?.cancel()
            activeStreamTts?.stop()
            audioIO.stopPlayback()
            if (voiceGrace) {
                audioIO.playTone(AudioIO.Tone.CONFIRM)
                val spokenOk = speakBlocking(
                    apiKey = apiKey,
                    text = spokenPrompt,
                    fallbackTone = AudioIO.Tone.CONFIRM,
                    stopIf = { !overlayCtrl.isConfirmPending() || !session.isCurrentEpoch(epoch) },
                    pace = CONFIRM_TTS_PACE,
                )
                if (!overlayCtrl.isConfirmPending() || stopped.get() || !session.isCurrentEpoch(epoch)) {
                    return handleOverlayChoice(overlayCtrl, client, savedContacts, allowRevise, epoch)
                }
                Thread.sleep(150L)
                if (!overlayCtrl.isConfirmPending() || stopped.get() || !session.isCurrentEpoch(epoch)) {
                    return handleOverlayChoice(overlayCtrl, client, savedContacts, allowRevise, epoch)
                }
                if (!spokenOk) {
                    RawLog.log("confirm", "speech_failed_manual_wait")
                    val choice = overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 30_000L)
                    RawLog.log("confirm", "end source=manual_no_speech choice=$choice")
                    return resolveChoice(choice, client, savedContacts, allowRevise, epoch)
                }
                waitCancelOrAutoSend(overlayCtrl, client, savedContacts, allowRevise, epoch)
            } else {
                audioIO.playTone(AudioIO.Tone.CONFIRM)
                if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get() && session.isCurrentEpoch(epoch)) {
                    speechSeq.incrementAndGet()
                    activeSpeechClient?.cancel()
                    activeStreamTts?.stop()
                    speakAsync(apiKey, spokenPrompt, pace = CONFIRM_TTS_PACE)
                }
                val choice = overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 30_000L)
                RawLog.log("confirm", "end source=tap_or_timeout choice=$choice stopped=${stopped.get()}")
                resolveChoice(choice, client, savedContacts, allowRevise, epoch)
            }
        } finally {
            speechSeq.incrementAndGet()
            activeSpeechClient?.cancel()
            activeStreamTts?.stop()
            audioIO.stopPlayback()
            overlayCtrl.cancelConfirm()
        }
    }

    private fun handleOverlayChoice(
        overlayCtrl: OverlayController,
        client: SarvamClient,
        savedContacts: Set<String>,
        allowRevise: Boolean,
        epoch: Long,
    ): ConfirmOutcome {
        val choice = overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 1L)
        return resolveChoice(choice, client, savedContacts, allowRevise, epoch)
    }

    private fun resolveChoice(
        choice: ConfirmChoice,
        client: SarvamClient,
        savedContacts: Set<String>,
        allowRevise: Boolean,
        epoch: Long,
    ): ConfirmOutcome {
        return when (choice) {
            ConfirmChoice.ALLOW -> ConfirmOutcome.Approve
            ConfirmChoice.CANCEL -> ConfirmOutcome.Deny
            ConfirmChoice.REPLY -> {
                if (!allowRevise || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    return ConfirmOutcome.Deny
                }
                overlay?.setMood(MascotMood.LISTENING)
                vibrateWake(durationMs = 20L, amplitude = 120)
                audioIO.playTone(AudioIO.Tone.LISTEN_START)
                val text = captureAndTranscribe(
                    client = client,
                    savedContacts = emptySet(),
                    maxDurationMs = 8_000L,
                    noSpeechTimeoutMs = 5_000L,
                    silenceStopMs = SHORT_SILENCE_STOP_MS,
                    includeAppKeyterms = false,
                    isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) },
                    logPrefix = "revise",
                )?.takeIf { it.isNotBlank() } ?: return ConfirmOutcome.Deny
                if (QuickIntents.needsIndicTranslation(text)) {
                    val translated = runCatching {
                        client.translate(text, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
                    }.getOrDefault("")
                    if (translated.isNotBlank() && VoiceConfirm.parseExplicitReply(translated) == ConfirmOutcome.Deny) {
                        ConfirmOutcome.Deny
                    } else {
                        ConfirmOutcome.Revise(text)
                    }
                } else {
                    VoiceConfirm.parseExplicitReply(text)
                }
            }
        }
    }

    private fun waitCancelOrAutoSend(
        overlayCtrl: OverlayController,
        client: SarvamClient,
        savedContacts: Set<String>,
        allowRevise: Boolean,
        epoch: Long,
    ): ConfirmOutcome {
        RawLog.log("confirm_mic", "start maxMs=5500 noSpeechMs=3500")
        val result = audioIO.recordWav(
            context = this,
            maxDurationMs = 5_500L,
            noSpeechTimeoutMs = 3_500L,
            silenceStopMs = SHORT_SILENCE_STOP_MS,
            isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) || !overlayCtrl.isConfirmPending() },
            onStats = { RawLog.log("confirm_mic_stats", it) },
        )
        val audio = result as? AudioIO.RecordResult.Audio
        RawLog.log("confirm_mic", "end bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} pending=${overlayCtrl.isConfirmPending()}")
        if (!overlayCtrl.isConfirmPending()) {
            val choice = overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 1L)
            RawLog.log("confirm", "end source=tap_during_mic choice=$choice")
            return resolveChoice(choice, client, savedContacts, allowRevise, epoch)
        }
        if (stopped.get() || !session.isCurrentEpoch(epoch)) {
            overlayCtrl.finishConfirmChoice(ConfirmChoice.CANCEL)
            RawLog.log("confirm", "end source=stopped choice=CANCEL")
            return ConfirmOutcome.Deny
        }
        if (audio == null) {
            val reason = when (result) {
                AudioIO.RecordResult.NoSpeech -> "no_speech"
                AudioIO.RecordResult.Failed -> "mic_failed"
                AudioIO.RecordResult.Cancelled -> "cancelled"
                is AudioIO.RecordResult.Audio -> "empty"
            }
            RawLog.log("confirm", "mic_empty_manual_wait reason=$reason")
            val choice = overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 30_000L)
            RawLog.log("confirm", "end source=manual_after_$reason choice=$choice")
            return resolveChoice(choice, client, savedContacts, allowRevise, epoch)
        }
        val wav = audio.wav
        val outcome = runCatching {
            val keyterms = (CONFIRM_KEYTERMS + savedContacts).distinctBy { it.lowercase() }.take(50)
            val raw = client.transcribe(wav, mode = STT_MODE, keyterms = keyterms)
            val (parsed, translatedChars) = parseVoiceConfirmWithIndicGuard(client, raw, allowRevise)
            RawLog.log("confirm_stt", "rawChars=${raw.length} translatedChars=$translatedChars outcome=${parsed.javaClass.simpleName}")
            parsed
        }.onFailure { err ->
            RawLog.log("confirm_stt", "error type=${err.javaClass.simpleName}")
        }.getOrDefault(ConfirmOutcome.Deny)
        if (!overlayCtrl.isConfirmPending()) {
            return handleOverlayChoice(overlayCtrl, client, savedContacts, allowRevise, epoch)
        }
        if (stopped.get() || !session.isCurrentEpoch(epoch)) {
            overlayCtrl.finishConfirmChoice(ConfirmChoice.CANCEL)
            return ConfirmOutcome.Deny
        }
        overlayCtrl.finishConfirmChoice(if (outcome == ConfirmOutcome.Approve) ConfirmChoice.ALLOW else ConfirmChoice.CANCEL)
        RawLog.log("confirm", "end source=voice_confirm outcome=${outcome.javaClass.simpleName}")
        return outcome
    }

    private fun parseVoiceConfirmWithIndicGuard(
        client: SarvamClient,
        raw: String,
        allowRevise: Boolean,
    ): Pair<ConfirmOutcome, Int> {
        if (!QuickIntents.needsIndicTranslation(raw)) {
            return VoiceConfirm.parseConfirm(raw, allowRevise = allowRevise) to 0
        }
        val translated = client.translate(raw, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
        val outcome = when (VoiceConfirm.parseConfirm(translated, allowRevise = allowRevise)) {
            ConfirmOutcome.Approve -> ConfirmOutcome.Approve
            ConfirmOutcome.Deny -> ConfirmOutcome.Deny
            is ConfirmOutcome.Revise -> ConfirmOutcome.Revise(raw.trim())
        }
        return outcome to translated.length
    }

    private fun formatMessagePreviewSpeech(prompt: String): String {
        val lines = prompt.lineSequence().toList()
        val header = lines.getOrNull(0).orEmpty().replace(Regex("^\\[[^\\]]+\\]\\s*"), "")
        val recipient = Regex("Send to\\s+(.+?):?$").find(header)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val body = lines.getOrNull(1).orEmpty().replace("\"", "").trim()
        val hasRecipient = recipient.isNotEmpty() && !recipient.equals("chat", ignoreCase = true)
        val hasBody = body.isNotEmpty() && !body.equals("this message", ignoreCase = true)
        val sep = if (body.endsWith(".") || body.endsWith("!") || body.endsWith("?")) " " else ". "
        return when {
            hasRecipient && hasBody -> "$recipient: $body${sep}Send, cancel, change?"
            hasRecipient -> "$recipient-க்கு send?"
            hasBody -> "$body${sep}Send, cancel, change?"
            else -> "Send, cancel, change?"
        }
    }

    private fun outcomeCacheKey(result: LoopResult): String? = when {
        result.status == "done" && result.summary.equals("Message sent", ignoreCase = true) -> "msg_sent_v2"
        result.status == "denied" -> "cancelled_v2"
        result.status == "offline" -> "offline_v2"
        result.status == "masked" && result.summary.equals("Paused on sensitive app", ignoreCase = true) -> "masked_v2"
        result.status == "stuck" -> "stuck_v2"
        result.status == "max_steps" -> "max_steps_v2"
        result.status == "execute_failed" -> "exec_fail_v2"
        else -> null
    }

    private fun formatOutcomeSpeech(result: LoopResult): String {
        return when (result.status) {
            "denied" -> "Cancel பண்ணிட்டேன்."
            "stopped" -> "நிறுத்தியாச்சு."
            "offline" -> "Internet இல்ல."
            "locked" -> "Phone lock-ல இருக்கு, unlock பண்ணுங்க."
            "masked" -> if (result.summary.contains("password", ignoreCase = true)) "Password field, pause பண்ணிட்டேன்." else "Sensitive app, pause பண்ணிட்டேன்."
            "stuck" -> "Screen மாறல."
            "max_steps" -> "Steps முடிஞ்சிடுச்சு, நிறுத்தியாச்சு."
            "execute_failed" -> "முடியல, error வந்துச்சு."
            "api_error" -> "API error, திரும்ப try பண்ணுங்க."
            "done" -> when {
                result.summary.equals("Message sent", ignoreCase = true) -> "Message அனுப்பியாச்சு."
                result.summary.equals("Done", ignoreCase = true) -> "முடிஞ்சிடுச்சு."
                else -> result.summary.ifBlank { "முடிஞ்சிடுச்சு." }
            }
            else -> result.summary.ifBlank { "புரியல, திரும்ப சொல்லுங்க." }
        }
    }

    private fun formatConfirmForSpeech(prompt: String): String {
        val lines = prompt.lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("(risk") }
            .map { line ->
                line.replace("\"", "")
                    .replace(Regex("^\\[([^\\]]+)\\]\\s*")) { "${it.groupValues[1]}: " }
                    .trim()
            }
            .toList()
        val joined = lines.joinToString(". ")
            .replace(Regex("\\b(RecyclerView|LinearLayout|FrameLayout|ViewGroup|TextView|ImageView|ImageButton)\\b"), "item")
        return if (joined.endsWith("?") || joined.endsWith(".")) joined else "$joined."
    }

    private fun isSpeechAborted(expectedSeq: Long?, stopIf: () -> Boolean): Boolean {
        if (stopped.get() || stopIf()) return true
        return expectedSeq != null && speechSeq.get() != expectedSeq
    }

    private fun speakAsync(apiKey: String, text: String, cacheKey: String? = null, pace: Double = 1.0) {
        val expectedSeq = speechSeq.get()
        Thread({
            speakPhrase(
                apiKey = apiKey,
                text = text,
                cacheKey = cacheKey,
                waitForCompletion = false,
                fallbackTone = null,
                expectedSeq = expectedSeq,
                stopIf = { false },
                pace = pace,
            )
        }, "maya-tts-async").start()
    }

    private fun speakBlocking(
        apiKey: String,
        text: String,
        cacheKey: String? = null,
        fallbackTone: AudioIO.Tone? = null,
        stopIf: () -> Boolean = { false },
        pace: Double = 1.0,
    ): Boolean {
        val expectedSeq = speechSeq.incrementAndGet()
        activeSpeechClient?.cancel()
        activeStreamTts?.stop()
        return speakPhrase(
            apiKey = apiKey,
            text = text,
            cacheKey = cacheKey,
            waitForCompletion = true,
            fallbackTone = fallbackTone,
            expectedSeq = expectedSeq,
            stopIf = stopIf,
            pace = pace,
        )
    }

    private fun speakPhrase(
        apiKey: String,
        text: String,
        cacheKey: String?,
        waitForCompletion: Boolean,
        fallbackTone: AudioIO.Tone?,
        expectedSeq: Long?,
        stopIf: () -> Boolean,
        pace: Double = 1.0,
    ): Boolean {
        val clean = text.trim().take(260)
        if (clean.isEmpty() || isSpeechAborted(expectedSeq, stopIf)) return false
        val cacheFile = cacheKey?.let { File(cacheDir, "maya_cue_$it.wav") }
        var bytes: ByteArray? = if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 44L) {
            runCatching { cacheFile.readBytes() }.getOrNull()
        } else {
            null
        }
        val cacheHit = bytes != null
        RawLog.log("tts_req", "chars=${clean.length} cacheKey=$cacheKey cacheHit=$cacheHit wait=$waitForCompletion")
        if (bytes == null && apiKey.isNotEmpty() && !isSpeechAborted(expectedSeq, stopIf)) {
            val streamTts = StreamingTts(
                apiKey = apiKey,
                onLog = { RawLog.log("tts_stream", it) },
            )
            activeStreamTts = streamTts
            val streamRes = if (isSpeechAborted(expectedSeq, stopIf)) {
                streamTts.stop()
                if (activeStreamTts === streamTts) activeStreamTts = null
                return false
            } else {
                try {
                    streamTts.speak(
                        text = clean,
                        pace = pace,
                        isCancelled = { isSpeechAborted(expectedSeq, stopIf) },
                        beforeFirstAudio = { audioIO.stopPlayback() },
                    )
                } finally {
                    if (activeStreamTts === streamTts) activeStreamTts = null
                }
            }
            if (streamRes.pcm != null && streamRes.pcm.isNotEmpty() && cacheFile != null) {
                runCatching { cacheFile.writeBytes(AudioIO.wrapWav(streamRes.pcm, streamRes.sampleRate, 1, 16)) }
            }
            if (streamRes.startedAudio) {
                if (isSpeechAborted(expectedSeq, stopIf)) {
                    RawLog.log("tts_play", "aborted stream=true chars=${clean.length}")
                    return false
                }
                pushModelTrace("bulbul:v4 ${streamRes.firstAudioMs}ms")
                return streamRes.pcm != null
            }
            if (isSpeechAborted(expectedSeq, stopIf)) {
                RawLog.log("tts_play", "aborted stream=true chars=${clean.length}")
                return false
            }
            val ttsClient = SarvamClient(apiKey = apiKey, isCancelled = { isSpeechAborted(expectedSeq, stopIf) })
            activeSpeechClient = ttsClient
            val ttsStart = System.currentTimeMillis()
            bytes = try {
                ttsClient.synthesize(clean, pace = pace)
            } catch (err: Exception) {
                if (!isSpeechAborted(expectedSeq, stopIf)) {
                    RawLog.log("tts_err", "type=${err.javaClass.simpleName}")
                }
                null
            } finally {
                if (activeSpeechClient === ttsClient) activeSpeechClient = null
            }
            val ttsMs = System.currentTimeMillis() - ttsStart
            if (bytes != null && bytes.isNotEmpty()) pushModelTrace("bulbul:v4 ${ttsMs}ms")
            RawLog.log("tts_synth", "ms=$ttsMs bytes=${bytes?.size ?: 0} chars=${clean.length}")
            if (bytes != null && bytes.isNotEmpty() && cacheFile != null) {
                runCatching { cacheFile.writeBytes(bytes) }
            }
        } else if (cacheHit) {
            pushModelTrace("bulbul:v4 cached")
        }
        if (isSpeechAborted(expectedSeq, stopIf)) {
            RawLog.log("tts_play", "aborted chars=${clean.length}")
            return false
        }
        if (bytes == null || bytes.isEmpty()) {
            RawLog.log("tts_play", "fallbackTone=$fallbackTone chars=${clean.length}")
            if (fallbackTone != null) audioIO.playTone(fallbackTone)
            return false
        }
        val playStart = System.currentTimeMillis()
        val played = audioIO.playAudio(
            context = this,
            audioBytes = bytes,
            waitForCompletion = waitForCompletion,
            isCancelled = { isSpeechAborted(expectedSeq, stopIf) },
        )
        RawLog.log("tts_play", "ok=$played ms=${System.currentTimeMillis() - playStart} wait=$waitForCompletion bytes=${bytes.size} chars=${clean.length}")
        if (!played && !isSpeechAborted(expectedSeq, stopIf) && fallbackTone != null) {
            audioIO.playTone(fallbackTone)
        }
        return played
    }

    fun stopTask() {
        RawLog.log("stop", "requested running=${running.get()} recording=${recording.get()}")
        stopped.set(true)
        session.bumpEpoch()
        session.resetAll()
        speechSeq.incrementAndGet()
        audioIO.stopRecording()
        audioIO.stopPlayback()
        activeClient?.cancel()
        activeSpeechClient?.cancel()
        activeStreamTts?.stop()
        activeStreamStt?.close()
        overlay?.cancelConfirm()
        overlay?.setMood(MascotMood.PUFF, autoResetMs = 2_000L)
        resumeWakeWordIfIdle()
    }

    private fun executeQuickIntent(cmd: QuickCommand): LoopResult? {
        return runCatching {
            when (cmd) {
                is QuickCommand.SetTimer -> {
                    val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, cmd.seconds)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, cmd.label)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val resolved = intent.resolveActivity(packageManager)
                    if (resolved == null) {
                        RawLog.log("quick_fail", "cmd=SetTimer reason=resolve_null")
                        return null
                    }
                    if (resolved.packageName == "android") {
                        startActivity(intent)
                        return LoopResult("done", 0, "Choose a clock app to finish timer")
                    }
                    intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    startActivity(intent)
                    val label = if (cmd.seconds % 60 == 0) "${cmd.seconds / 60} min" else "${cmd.seconds}s"
                    LoopResult("done", 0, "Timer requested for $label")
                }
                is QuickCommand.SetAlarm -> {
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
                        .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, cmd.label)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val resolved = intent.resolveActivity(packageManager)
                    if (resolved == null) {
                        RawLog.log("quick_fail", "cmd=SetAlarm reason=resolve_null")
                        return null
                    }
                    if (resolved.packageName == "android") {
                        startActivity(intent)
                        return LoopResult("done", 0, "Choose a clock app to finish alarm")
                    }
                    intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    startActivity(intent)
                    val formatted = "%02d:%02d".format(cmd.hour, cmd.minute)
                    LoopResult("done", 0, "Alarm requested for $formatted")
                }
                is QuickCommand.SetAlarmIn -> {
                    val cal = Calendar.getInstance().apply { add(Calendar.SECOND, cmd.seconds) }
                    executeQuickIntent(QuickCommand.SetAlarm(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cmd.label))
                }
                is QuickCommand.TellTime -> {
                    val now = Calendar.getInstance().time
                    val text = if (cmd.date) {
                        SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(now)
                    } else {
                        SimpleDateFormat("h:mm a", Locale.ENGLISH).format(now)
                    }
                    LoopResult("done", 0, text)
                }
                is QuickCommand.Media -> {
                    val keyCode = when (cmd.action) {
                        "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                        "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                        "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                        else -> return null
                    }
                    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
                    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                    LoopResult("done", 0, "Media ${cmd.action}")
                }
                is QuickCommand.Volume -> {
                    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
                    when (cmd.direction) {
                        "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                        "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                        "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                        "unmute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                        "max" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), AudioManager.FLAG_SHOW_UI)
                        else -> return null
                    }
                    LoopResult("done", 0, "Volume ${cmd.direction}")
                }
                is QuickCommand.Torch -> {
                    val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
                    val camId = cm.cameraIdList.firstOrNull { id ->
                        val chars = cm.getCameraCharacteristics(id)
                        chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                            chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                    } ?: return null
                    cm.setTorchMode(camId, cmd.on)
                    LoopResult("done", 0, if (cmd.on) "Torch on" else "Torch off")
                }
                is QuickCommand.Navigate -> {
                    if (SensitiveApps.isSensitive(DeepLinks.MAPS, readExtraSensitiveApps())) return null
                    val spec = DeepLinks.build(DeepLinks.MAPS, LinkAction.ENTITY, cmd.place) ?: return null
                    if (!launchIntentSpec(spec)) return null
                    LoopResult("done", 0, "Navigating to ${cmd.place}")
                }
                is QuickCommand.Answer -> LoopResult("done", 0, cmd.text)
                is QuickCommand.OpenSettings -> {
                    val intent = Intent(cmd.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val resolved = intent.resolveActivity(packageManager) ?: return null
                    startActivity(intent)
                    if (resolved.packageName == "android") {
                        LoopResult("done", 0, "Choose an app to open settings")
                    } else {
                        LoopResult("done", 0, cmd.summary)
                    }
                }
            }
        }.onFailure { err ->
            RawLog.log("quick_fail", "cmd=${cmd.javaClass.simpleName} type=${err.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun captureScreenshotJpeg(): ByteArray? {
        val resultRef = AtomicReference<ByteArray?>(null)
        val latch = CountDownLatch(1)
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            screenshotExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    var hw: Bitmap? = null
                    var soft: Bitmap? = null
                    var scaled: Bitmap? = null
                    try {
                        screenshot.hardwareBuffer.use { buffer ->
                            hw = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            if (hw != null) {
                                soft = hw!!.copy(Bitmap.Config.ARGB_8888, false)
                                val src = soft!!
                                val target = if (src.width > VISION_MAX_WIDTH) {
                                    val ratio = VISION_MAX_WIDTH.toFloat() / src.width
                                    val targetH = (src.height * ratio).toInt().coerceAtLeast(1)
                                    scaled = Bitmap.createScaledBitmap(src, VISION_MAX_WIDTH, targetH, true)
                                    scaled!!
                                } else {
                                    src
                                }
                                val out = ByteArrayOutputStream()
                                target.compress(Bitmap.CompressFormat.JPEG, VISION_JPEG_QUALITY, out)
                                resultRef.set(out.toByteArray())
                            }
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "vision_error type=${e.javaClass.simpleName}")
                    } finally {
                        scaled?.recycle()
                        soft?.recycle()
                        hw?.recycle()
                        latch.countDown()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    Log.d(TAG, "vision_error code=$errorCode")
                    latch.countDown()
                }
            },
        )
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline && !stopped.get()) {
            if (latch.await(200L, TimeUnit.MILLISECONDS)) break
        }
        return if (stopped.get()) null else resultRef.get()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
        stopTask()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN &&
            (running.get() || recording.get() || transcribing.get() || overlay?.isConfirmPending() == true || audioIO.isPlaying())
        ) {
            stopTask()
        }
        return super.onKeyEvent(event)
    }

    override fun onDestroy() {
        stopTask()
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
        private const val TAG = "Maya"
        private const val RISK_QUESTION = "risky"
        private const val ACTION_MAX_TOKENS = 64
        private const val CONFIRM_TTS_PACE = 1.2
        private const val STT_MODE = "codemix"
        private const val STREAM_FINAL_WAIT_MS = 1_500L
        private const val UNFINISHED_SILENCE_STOP_MS = 2_200L
        private const val LINK_FOREGROUND_MS = 3_000L
        private const val LINK_SETTLE_MS = 800L
        private val UNFINISHED_END_REGEX = Regex("(?:\\b(?:to|and|with|for|or|about|panni|nu|nnu|ku|kku)|க்கு)$", RegexOption.IGNORE_CASE)
        private val BARE_COMMAND_REGEX = Regex("^(?:hey |hi |ok |okay )?(?:maya )?(?:message|msg|call|call pannu|send)$", RegexOption.IGNORE_CASE)
        private val SEARCH_GOAL_REGEX = Regex(
            "^(?:open\\s+[\\w ]+?\\s+(?:and\\s+|,\\s*)?)?(search(?:\\s+(?:on\\s+|in\\s+)?(?:youtube|spotify|swiggy|zomato|blinkit|maps|google(?:\\s+maps)?|netflix|play\\s+store|chrome))?(?:\\s+for)?|find|look\\s+up|play|watch)\\s+(?:for\\s+)?(.+?)(?:\\s+(?:on|in)\\s+(?:youtube|spotify|swiggy|zomato|blinkit|maps|google(?:\\s+maps)?|netflix|play\\s+store|chrome))?$",
            RegexOption.IGNORE_CASE,
        )
        private val FOLLOW_UP_ACTION_REGEX = Regex("\\b(play|watch|first|tap|click|select|choose|order|add|buy|book|subscribe|download|like|comment|share|scroll)\\b", RegexOption.IGNORE_CASE)
        private val NON_SEARCH_DESTS = setOf("home", "shorts", "subscriptions", "library", "history", "settings", "downloads", "profile", "liked", "playlist", "playlists", "video", "song", "music")
        private const val FOLLOW_UP_WINDOW_MS = 6_000L
        private const val SHORT_SILENCE_STOP_MS = 850L
        private const val CONTACTS_CACHE_TTL_MS = 60_000L
        private const val MAX_REVISE_LOOPS = 3
        private val OPEN_EVENT_REGEX = Regex("Open\\([^)]*\\)")
        private const val WAKE_CUE_KEY = "wake_ack_v1"
        private const val WAKE_CUE_TEXT = "சொல்லுங்க?"
        private const val MIC_CHANNEL_ID = "maya_mic"
        private const val MIC_NOTIFICATION_ID = 1001
        private const val VISION_MAX_WIDTH = 720
        private const val VISION_JPEG_QUALITY = 75
        private const val MAX_DEVICE_CONTACTS = 5000
        private val STT_KEYTERMS = listOf(
            "YouTube", "WhatsApp", "Instagram", "Spotify",
            "Messages", "Chrome", "Play Store", "Settings", "Wi-Fi",
        )
        private val CONFIRM_KEYTERMS = listOf("allow", "yes", "ok", "send", "cancel", "no", "stop", "wrong", "wait")

        @Volatile
        var instance: MayaService? = null
            private set
    }
}
