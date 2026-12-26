package app.maya.agent.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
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
import app.maya.agent.core.FollowUp
import app.maya.agent.core.GraceCapture
import app.maya.agent.core.GraceDecision
import app.maya.agent.core.LoopResult
import app.maya.agent.core.MessageGoal
import app.maya.agent.core.Phrases
import app.maya.agent.core.QuickCommand
import app.maya.agent.core.QuickIntents
import app.maya.agent.core.ReminderCommand
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.SensitiveApps
import app.maya.agent.core.TargetInfo
import app.maya.agent.core.VoiceConfirm
import app.maya.agent.core.VoiceReply
import app.maya.agent.core.graceDecision
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamException
import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.WakeWordDetector
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.UnknownHostException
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val audioIO = AudioIO()
    private val speechSeq = AtomicLong(0L)
    private var wakeDetector: WakeWordDetector? = null
    private var wakeEnabled = false
    private var executor: ActionExecutor? = null
    private var overlay: OverlayController? = null

    @Volatile
    private var activeClient: SarvamClient? = null

    @Volatile
    private var activeSpeechClient: SarvamClient? = null

    @Volatile
    private var sttLanguageCode: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        RawLog.init(this)
        RawLog.log("service", "connected")
        executor = ActionExecutor(this) { stopped.get() }
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val borderless = prefs.getBoolean(MainActivity.KEY_MASCOT_BORDERLESS, false)
        overlay = OverlayController(this).also { ctrl ->
            ctrl.showMascot(initialBorderless = borderless) { onMascotTapped() }
        }
        wakeEnabled = prefs.getBoolean(MainActivity.KEY_WAKE_WORD, false)
        if (wakeEnabled) startWakeWordIfPermitted()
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
        }
    }

    private fun startWakeWordIfPermitted() {
        if (!wakeEnabled) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val detector = wakeDetector ?: WakeWordDetector(this) {
            RawLog.log("wake", "triggered running=${running.get()} recording=${recording.get()}")
            mainHandler.post {
                if (!running.get() && !recording.get()) {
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

    private fun resumeWakeWordIfIdle() {
        if (wakeEnabled && !running.get() && !recording.get()) {
            wakeDetector?.resume()
        }
    }

    private fun onMascotTapped() {
        if (running.get()) {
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
                speakBlocking("", Phrases.cue(Phrases.CUE_MISSING_KEY, replyLanguage()), cacheKey = "missing_key_v2", fallbackTone = AudioIO.Tone.ERROR)
            }, "maya-tts-err").start()
            return
        }
        if (!recording.compareAndSet(false, true)) return
        wakeDetector?.pause()
        stopped.set(false)
        speechSeq.incrementAndGet()
        activeSpeechClient?.cancel()
        audioIO.stopPlayback()
        overlay?.setMood(MascotMood.LISTENING)
        Toast.makeText(this, "Listening...", Toast.LENGTH_SHORT).show()
        sttLanguageCode = null

        Thread({
            wakeDetector?.pauseAndWait(timeoutMs = 1_500L, isCancelled = { stopped.get() })
            if (stopped.get()) {
                recording.set(false)
                resumeWakeWordIfIdle()
                return@Thread
            }
            RawLog.log("mic", "start maxMs=7000")
            val micStartMs = System.currentTimeMillis()
            val result = audioIO.recordWav(
                context = this,
                maxDurationMs = 7_000L,
                isCancelled = { stopped.get() },
                onReady = { audioIO.playTone(AudioIO.Tone.LISTEN_START) },
                onStats = { RawLog.log("mic_stats", it) },
            )
            val audio = result as? AudioIO.RecordResult.Audio
            val micMs = System.currentTimeMillis() - micStartMs
            RawLog.log("mic", "end ms=$micMs bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} stopped=${stopped.get()}")
            recording.set(false)
            if (!stopped.get()) {
                audioIO.playTone(AudioIO.Tone.LISTEN_END)
            }
            if (stopped.get()) {
                resumeWakeWordIfIdle()
                return@Thread
            }
            if (audio == null) {
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "No audio captured", Toast.LENGTH_SHORT).show() }
                speakBlocking(apiKey, Phrases.cue(Phrases.CUE_NO_AUDIO, replyLanguage()), cacheKey = "no_audio_v2", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            }
            val wav = audio.wav
            overlay?.setMood(MascotMood.THINKING)
            val sttClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
            activeClient = sttClient
            val sttKeyterms = buildSttKeyterms()
            val sttStartMs = System.currentTimeMillis()
            val transcript = try {
                sttClient.transcribe(wav, mode = "translate", keyterms = sttKeyterms)
            } catch (e: SarvamException) {
                if (e.statusCode == 499 || stopped.get()) {
                    RawLog.log("stt", "cancelled status=${e.statusCode}")
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                RawLog.log("stt", "error status=${e.statusCode} msg=${e.message.orEmpty().take(200)}")
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                mainHandler.post { Toast.makeText(this, "STT error ${e.statusCode}", Toast.LENGTH_SHORT).show() }
                speakBlocking(apiKey, Phrases.cue(Phrases.CUE_STT_ERROR, replyLanguage()), cacheKey = "stt_err_v2", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            } catch (e: Exception) {
                if (stopped.get()) {
                    RawLog.log("stt", "cancelled type=${e.javaClass.simpleName}")
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                RawLog.log("stt", "error type=${e.javaClass.simpleName} msg=${e.message.orEmpty().take(200)}")
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                mainHandler.post { Toast.makeText(this, "No internet or mic error", Toast.LENGTH_SHORT).show() }
                val errKey = if (e is UnknownHostException) "" else apiKey
                speakBlocking(errKey, Phrases.cue(Phrases.CUE_OFFLINE_MIC, replyLanguage()), cacheKey = "offline_mic_v2", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            } finally {
                if (activeClient === sttClient) activeClient = null
            }
            val sttMs = System.currentTimeMillis() - sttStartMs
            sttLanguageCode = sttClient.lastLanguageCode
            RawLog.log("stt", "ok mode=translate keyterms=${sttKeyterms.size} ms=$sttMs chars=${transcript.length} text=\"$transcript\"")
            if (stopped.get()) {
                resumeWakeWordIfIdle()
                return@Thread
            }
            if (!AppMatcher.isUsableCommand(transcript)) {
                RawLog.log("stt", "rejected text=\"$transcript\"")
                overlay?.setMood(MascotMood.CONFUSED, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "Could not hear command", Toast.LENGTH_SHORT).show() }
                speakBlocking(apiKey, Phrases.cue(Phrases.CUE_NO_HEAR, replyLanguage()), cacheKey = "no_hear_v2", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            }
            Log.d(TAG, "stt_ok chars=${transcript.length}")
            activeClient = sttClient
            val originalWords = try {
                if (MessageGoal.isMessageGoal(transcript, readTrustedContacts())) {
                    val cmStart = System.currentTimeMillis()
                    sttClient.transcribe(wav, mode = "codemix", keyterms = sttKeyterms)
                        .takeIf { it.isNotBlank() }
                        .also {
                            RawLog.log("stt", "ok mode=codemix ms=${System.currentTimeMillis() - cmStart} chars=${it?.length ?: 0} text=\"${it.orEmpty()}\"")
                        }
                } else {
                    null
                }
            } catch (e: Exception) {
                RawLog.log("stt", "codemix error type=${e.javaClass.simpleName} msg=${e.message.orEmpty().take(160)}")
                null
            } finally {
                if (activeClient === sttClient) activeClient = null
            }
            mainHandler.post {
                if (stopped.get()) {
                    resumeWakeWordIfIdle()
                    return@post
                }
                Toast.makeText(this, transcript.take(60), Toast.LENGTH_SHORT).show()
                runTask(transcript, speakOutcome = true, originalWords = originalWords, voiceInitiated = true)
            }
        }, "maya-voice-in").start()
    }

    private fun buildSttKeyterms(): List<String> {
        val currentExecutor = executor ?: ActionExecutor(this) { stopped.get() }.also { executor = it }
        val defaults = listOf(
            "YouTube", "WhatsApp", "Instagram", "Rapido", "Spotify",
            "Messages", "Chrome", "Play Store", "Maya", "Settings", "Wi-Fi",
        )
        val trusted = readTrustedContacts()
            .filter { it.length in 2..32 && it.none { ch -> ch.code > 127 } }
        val installed = currentExecutor.listLaunchableApps()
            .map { it.label.trim() }
            .filter { it.length in 2..32 && it.none { ch -> ch.code > 127 } }
        return (defaults + trusted + installed).distinct().take(50)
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

    private fun readExtraSensitiveApps(): Set<String> =
        SensitiveApps.parseExtra(
            getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(MainActivity.KEY_EXTRA_SENSITIVE_APPS, "").orEmpty(),
        )

    private fun readReplyLanguagePref(): String =
        getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_REPLY_LANGUAGE, Phrases.AUTO).orEmpty().ifBlank { Phrases.AUTO }

    private fun replyLanguage(): String = Phrases.resolve(readReplyLanguagePref(), sttLanguageCode)

    fun runTask(
        goal: String,
        speakOutcome: Boolean = false,
        originalWords: String? = null,
        followUpDepth: Int = 0,
        voiceInitiated: Boolean = false,
        onFinished: ((LoopResult) -> Unit)? = null,
    ) {
        if (!running.compareAndSet(false, true)) {
            Toast.makeText(this, "Maya is already running", Toast.LENGTH_SHORT).show()
            return
        }
        val wantsSpeech = speakOutcome || isTouchExplorationEnabled()
        val lang = replyLanguage()
        val apiKey = readApiKey()
        val reminder = ReminderCommand.parse(goal, System.currentTimeMillis())
        if (reminder != null) {
            stopped.set(false)
            wakeDetector?.pause()
            Thread({
                try {
                    ReminderScheduler.schedule(this, reminder.goal, reminder.triggerAtMillis)
                    val triggerClock = ReminderCommand.clockTime(reminder.triggerAtMillis)
                    val result = LoopResult("done", 0, "Reminder set for $triggerClock")
                    RawLog.log("reminder", "status=done at=$triggerClock")
                    mainHandler.post {
                        overlay?.setMood(MascotMood.WINK, autoResetMs = 2_500L)
                        Toast.makeText(this, "${result.status}: ${result.summary}", Toast.LENGTH_SHORT).show()
                        onFinished?.invoke(result)
                    }
                    if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                        speakBlocking(apiKey, Phrases.spoken(result.summary, lang))
                    }
                } finally {
                    running.set(false)
                    sttLanguageCode = null
                    resumeWakeWordIfIdle()
                }
            }, "maya-reminder").start()
            return
        }
        if (apiKey.isEmpty() && QuickIntents.match(goal) == null) {
            running.set(false)
            val result = LoopResult("parse_error", 0, "Missing Sarvam API key")
            Toast.makeText(this, result.summary, Toast.LENGTH_SHORT).show()
            if (wantsSpeech) {
                Thread({
                    speakBlocking("", Phrases.cue(Phrases.CUE_MISSING_KEY, lang), cacheKey = "missing_key_v2", fallbackTone = AudioIO.Tone.ERROR)
                }, "maya-tts-err").start()
            }
            onFinished?.invoke(result)
            return
        }

        stopped.set(false)
        wakeDetector?.pause()
        val currentExecutor = executor ?: ActionExecutor(this) { stopped.get() }.also { executor = it }
        val currentOverlay = overlay
        currentOverlay?.setMood(MascotMood.THINKING)
        val client = SarvamClient(
            apiKey = apiKey,
            isCancelled = { stopped.get() },
            onChatMeta = { RawLog.log("llm_meta", it) },
        )
        activeClient = client
        val metrics = resources.displayMetrics
        RawLog.log("task", "start goal=\"$goal\" wantsSpeech=$wantsSpeech trustedCount=${readTrustedContacts().size}")

        Thread({
            val effectiveGoal = if (apiKey.isNotEmpty() && goal.any { it.code > 127 }) {
                val trStart = System.currentTimeMillis()
                val translated = runCatching {
                    client.translate(goal, targetLanguageCode = "en-IN")
                }.onSuccess {
                    RawLog.log("translate", "ok ms=${System.currentTimeMillis() - trStart} in=\"$goal\" out=\"$it\"")
                }.onFailure { err ->
                    RawLog.log("translate", "error type=${err.javaClass.simpleName} msg=${err.message.orEmpty().take(160)}")
                }.getOrDefault("")
                translated.ifBlank { goal }
            } else {
                goal
            }

            if (stopped.get()) {
                if (activeClient === client) activeClient = null
                running.set(false)
                sttLanguageCode = null
                resumeWakeWordIfIdle()
                return@Thread
            }

            val quick = QuickIntents.match(effectiveGoal)
            if (quick != null) {
                val quickResult = executeQuickIntent(quick)
                if (quickResult != null) {
                    if (activeClient === client) activeClient = null
                    running.set(false)
                    RawLog.log("quick", "cmd=${quick.javaClass.simpleName} status=${quickResult.status} summaryChars=${quickResult.summary.length}")
                    mainHandler.post {
                        currentOverlay?.setMood(MascotMood.WINK, autoResetMs = 2_500L)
                        Toast.makeText(this, "${quickResult.status}: ${quickResult.summary}", Toast.LENGTH_SHORT).show()
                        onFinished?.invoke(quickResult)
                    }
                    if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                        speakBlocking(apiKey, Phrases.spoken(quickResult.summary, lang))
                    }
                    sttLanguageCode = null
                    followUpAfterTask(quickResult.status, followUpDepth, apiKey, voiceInitiated)
                    return@Thread
                }
            }

            if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                speechSeq.incrementAndGet()
                speakAsync(apiKey, Phrases.cue(Phrases.CUE_ON_IT, lang), cacheKey = "on_it_v2")
            }

            preOpenTargetApp(effectiveGoal, currentExecutor)

            var liveNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
            val runtime = object : AgentRuntime {
                override fun captureTree(): ScreenTree {
                    val captured = currentExecutor.captureScreen()
                    liveNodes = captured.liveNodes
                    return captured.tree
                }

                override fun askModel(systemPrompt: String, userPrompt: String): String {
                    val llmStart = System.currentTimeMillis()
                    RawLog.log("llm_req", "pkg=${currentExecutor.currentPackageName()} nodes=${liveNodes.size} chars=${userPrompt.length}")
                    val reply = client.chat(
                        systemPrompt,
                        userPrompt,
                        model = SarvamClient.MODEL_CONVERSATIONS,
                        maxTokens = ACTION_MAX_TOKENS,
                    )
                    RawLog.log("llm_res", "ms=${System.currentTimeMillis() - llmStart} chars=${reply.length}")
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
                    RawLog.log("vision_res", "ms=${System.currentTimeMillis() - vStart} chars=${reply.length}")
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
                        RawLog.log("prism", "ms=${System.currentTimeMillis() - pStart} score=$score")
                        if (score == null) {
                            val obj = decision.answers[RISK_QUESTION]
                            val sub = obj?.keys()?.asSequence()?.joinToString(",").orEmpty()
                            val probs = obj?.optJSONObject("probabilities")?.keys()?.asSequence()?.joinToString(",").orEmpty()
                            RawLog.log("prism", "null keys=${decision.answers.keys.joinToString(",")} sub=$sub probs=$probs")
                        }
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
                    return confirm(prompt, allowAutoSend = false)
                }

                override fun confirm(prompt: String, allowAutoSend: Boolean): Boolean {
                    val overlayCtrl = currentOverlay ?: return false
                    return runConfirmInteraction(overlayCtrl, client, apiKey, prompt, allowAutoSend, wantsSpeech)
                }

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
                        RawLog.log("execute", "action=$action pkg=$pkg ok=$ok")
                    }
                    return ok
                }

                override fun isStopped(): Boolean = stopped.get()
            }

            val result = try {
                AgentLoop(
                    runtime = runtime,
                    trustedContacts = readTrustedContacts(),
                    screenWidth = metrics.widthPixels,
                    screenHeight = metrics.heightPixels,
                    settleMs = 350L,
                    onEvent = { RawLog.log("agent", it) },
                    replyLanguage = lang,
                ).run(effectiveGoal, originalWords = originalWords)
            } finally {
                if (activeClient === client) activeClient = null
                running.set(false)
            }

            mainHandler.post {
                RawLog.log("result", "status=${result.status} steps=${result.steps} summaryChars=${result.summary.length}")
                val endMood = when (result.status) {
                    "done" -> MascotMood.DONE
                    "masked" -> MascotMood.GUARD
                    "stopped" -> MascotMood.PUFF
                    "denied", "max_steps" -> MascotMood.DEADPAN
                    "parse_error" -> MascotMood.CONFUSED
                    else -> MascotMood.ERROR
                }
                currentOverlay?.setMood(endMood, autoResetMs = 2_500L)
                Toast.makeText(this, "${result.status}: ${result.summary}", Toast.LENGTH_SHORT).show()
                onFinished?.invoke(result)
            }
            if (wantsSpeech && result.summary.isNotBlank() && result.status != "stopped" && !stopped.get()) {
                val online = result.status != "offline" && result.status != "api_error"
                val cacheKey = when {
                    result.status == "done" && result.summary.equals("Message sent", ignoreCase = true) -> "msg_sent_v2"
                    result.status == "denied" -> "cancelled_v2"
                    result.status == "offline" -> "offline_v2"
                    result.status == "masked" -> "masked_v2"
                    result.status == "stuck" -> "stuck_v2"
                    result.status == "max_steps" -> "max_steps_v2"
                    result.status == "execute_failed" -> "exec_fail_v2"
                    else -> null
                }
                val tone = if (result.status == "done") null else AudioIO.Tone.ERROR
                speakBlocking(
                    apiKey = if (online) apiKey else "",
                    text = Phrases.spoken(result.summary, lang),
                    cacheKey = cacheKey,
                    fallbackTone = tone,
                    logText = false,
                )
            }
            sttLanguageCode = null
            followUpAfterTask(result.status, followUpDepth, apiKey, voiceInitiated)
        }, "maya-agent-loop").start()
    }

    private fun followUpAfterTask(status: String, followUpDepth: Int, apiKey: String, voiceInitiated: Boolean) {
        val canListen = FollowUp.shouldListen(status, followUpDepth, stopped.get()) &&
            voiceInitiated &&
            !running.get() &&
            apiKey.isNotEmpty() &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!canListen || !recording.compareAndSet(false, true)) {
            resumeWakeWordIfIdle()
            return
        }
        wakeDetector?.pauseAndWait(timeoutMs = 1_000L, isCancelled = { stopped.get() })
        overlay?.setMood(MascotMood.LISTENING)
        RawLog.log("followup", "listen maxMs=${FollowUp.LISTEN_TIMEOUT_MS} depth=$followUpDepth")
        val result = audioIO.recordWav(
            context = this,
            maxDurationMs = FollowUp.LISTEN_TIMEOUT_MS,
            isCancelled = { stopped.get() },
            onReady = { audioIO.playTone(AudioIO.Tone.LISTEN_START) },
            onStats = { RawLog.log("followup_mic_stats", it) },
        )
        recording.set(false)
        if (!stopped.get()) audioIO.playTone(AudioIO.Tone.LISTEN_END)
        val audio = result as? AudioIO.RecordResult.Audio
        val transcript = if (audio != null && !stopped.get()) {
            val sttClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
            activeClient = sttClient
            try {
                sttClient.transcribe(audio.wav, mode = "translate", keyterms = buildSttKeyterms()).also {
                    sttLanguageCode = sttClient.lastLanguageCode
                }
            } catch (e: Exception) {
                RawLog.log("followup_stt", "error type=${e.javaClass.simpleName} msg=${e.message.orEmpty().take(160)}")
                null
            } finally {
                if (activeClient === sttClient) activeClient = null
            }
        } else {
            null
        }
        val action = FollowUp.afterListen(transcript, stopped.get())
        RawLog.log("followup", "end result=${result.javaClass.simpleName} action=$action chars=${transcript?.length ?: 0} text=\"${transcript.orEmpty()}\"")
        if (action == FollowUp.Action.RUN && transcript != null) {
            var codemixClient: SarvamClient? = null
            val originalWords = try {
                if (audio != null && MessageGoal.isMessageGoal(transcript, readTrustedContacts())) {
                    val client = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
                    codemixClient = client
                    activeClient = client
                    client.transcribe(audio.wav, mode = "codemix", keyterms = buildSttKeyterms())
                        .takeIf { it.isNotBlank() }
                } else {
                    null
                }
            } catch (e: Exception) {
                RawLog.log("followup_stt", "codemix error type=${e.javaClass.simpleName} msg=${e.message.orEmpty().take(160)}")
                null
            } finally {
                if (activeClient === codemixClient) activeClient = null
            }
            mainHandler.post {
                if (stopped.get()) {
                    resumeWakeWordIfIdle()
                    return@post
                }
                Toast.makeText(this, transcript.take(60), Toast.LENGTH_SHORT).show()
                runTask(
                    transcript,
                    speakOutcome = true,
                    originalWords = originalWords,
                    followUpDepth = followUpDepth + 1,
                    voiceInitiated = true,
                )
            }
            return
        }
        sttLanguageCode = null
        overlay?.setMood(MascotMood.IDLE)
        resumeWakeWordIfIdle()
    }

    private fun preOpenTargetApp(goal: String, currentExecutor: ActionExecutor) {
        if (stopped.get()) return
        val target = AppMatcher.findTargetApp(goal, currentExecutor.listLaunchableApps(), readTrustedContacts()) ?: return
        if (SensitiveApps.isSensitive(target.packageName, readExtraSensitiveApps())) return
        if (currentExecutor.currentPackageName() == target.packageName) return
        RawLog.log("preopen", "pkg=${target.packageName}")
        if (!currentExecutor.openPackageComponent(target.packageName, target.activityName)) return
        val deadline = System.currentTimeMillis() + AgentLoop.OPEN_SETTLE_MS
        while (System.currentTimeMillis() < deadline && !stopped.get()) {
            Thread.sleep(150L)
            if (currentExecutor.currentPackageName() == target.packageName) break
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
        wantsSpeech: Boolean,
    ): Boolean {
        val voiceGrace = allowAutoSend && wantsSpeech && apiKey.isNotEmpty() &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val cardPrompt = if (voiceGrace) "$prompt\n(Tap Send to confirm, or say yes/no)" else prompt
        val lang = replyLanguage()
        val spokenPrompt = if (allowAutoSend) {
            formatMessagePreviewSpeech(prompt, lang)
        } else {
            "${formatConfirmForSpeech(prompt)} ${Phrases.confirmSuffix(lang)}"
        }
        val allowText = if (allowAutoSend) "Send" else "Allow"
        if (!overlayCtrl.startConfirmPrompt(cardPrompt, spokenPrompt, allowLabel = allowText) { stopped.get() }) {
            RawLog.log("confirm", "start_failed promptChars=${prompt.length}")
            return false
        }
        RawLog.log("confirm", "start autoSend=$allowAutoSend voiceGrace=$voiceGrace promptChars=${prompt.length}")
        return try {
            if (voiceGrace) {
                audioIO.playTone(AudioIO.Tone.CONFIRM)
                val spokenOk = speakBlocking(
                    apiKey = apiKey,
                    text = spokenPrompt,
                    fallbackTone = AudioIO.Tone.CONFIRM,
                    stopIf = { !overlayCtrl.isConfirmPending() },
                    logText = false,
                )
                if (!overlayCtrl.isConfirmPending() || stopped.get()) {
                    return overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L)
                }
                Thread.sleep(150L)
                if (!overlayCtrl.isConfirmPending() || stopped.get()) {
                    return overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L)
                }
                if (!spokenOk) {
                    RawLog.log("confirm", "speech_failed_manual_wait promptChars=${prompt.length}")
                    val tapped = overlayCtrl.awaitConfirmPrompt({ stopped.get() || !overlayCtrl.isConfirmPending() }, timeoutMs = 30_000L)
                    RawLog.log("confirm", "end source=manual_no_speech allowed=$tapped")
                    return tapped
                }
                val (decided, source) = waitCancelOrAutoSend(overlayCtrl, client)
                RawLog.log("confirm", "end source=$source allowed=$decided")
                decided
            } else {
                audioIO.playTone(AudioIO.Tone.CONFIRM)
                if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                    speechSeq.incrementAndGet()
                    activeSpeechClient?.cancel()
                    speakAsync(apiKey, spokenPrompt, logText = false)
                }
                val tapped = overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 30_000L)
                RawLog.log("confirm", "end source=tap_or_timeout allowed=$tapped stopped=${stopped.get()}")
                tapped
            }
        } finally {
            speechSeq.incrementAndGet()
            activeSpeechClient?.cancel()
            audioIO.stopPlayback()
            overlayCtrl.cancelConfirm()
        }
    }

    private fun waitCancelOrAutoSend(overlayCtrl: OverlayController, client: SarvamClient): Pair<Boolean, String> {
        RawLog.log("confirm_mic", "start maxMs=2800")
        val result = audioIO.recordWav(
            context = this,
            maxDurationMs = 2_800L,
            noSpeechTimeoutMs = 2_800L,
            isCancelled = { stopped.get() || !overlayCtrl.isConfirmPending() },
            onStats = { RawLog.log("confirm_mic_stats", it) },
        )
        RawLog.log("confirm_mic", "end bytes=${(result as? AudioIO.RecordResult.Audio)?.wav?.size ?: 0} result=${result.javaClass.simpleName} pending=${overlayCtrl.isConfirmPending()}")
        if (!overlayCtrl.isConfirmPending()) {
            return overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L) to "cancelled"
        }
        if (stopped.get()) {
            overlayCtrl.finishConfirmPrompt(false)
            return overlayCtrl.awaitConfirmPrompt({ true }, timeoutMs = 1L) to "cancelled"
        }
        val audio = result as? AudioIO.RecordResult.Audio
        val capture = when (result) {
            is AudioIO.RecordResult.Audio -> GraceCapture.SPEECH
            AudioIO.RecordResult.NoSpeech -> GraceCapture.NO_SPEECH
            AudioIO.RecordResult.Failed -> GraceCapture.FAILED
            AudioIO.RecordResult.Cancelled -> GraceCapture.CANCELLED
        }
        val reply = audio?.let {
            runCatching {
                val raw = client.transcribe(it.wav, mode = "translate", keyterms = CONFIRM_KEYTERMS)
                var parsed = VoiceConfirm.parse(raw)
                var translated = ""
                if (parsed == VoiceReply.UNKNOWN && raw.any { c -> c.code > 127 }) {
                    translated = client.translate(raw, targetLanguageCode = "en-IN")
                    parsed = VoiceConfirm.parse(translated)
                }
                RawLog.log("confirm_stt", "raw=\"$raw\" translated=\"$translated\" parsed=$parsed")
                parsed
            }.onFailure { err ->
                RawLog.log("confirm_stt", "error type=${err.javaClass.simpleName}")
            }.getOrDefault(VoiceReply.UNKNOWN)
        }
        return when (VoiceConfirm.graceDecision(capture, reply)) {
            GraceDecision.SEND -> {
                overlayCtrl.finishConfirmPrompt(true)
                overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L) to "auto_send_grace"
            }
            GraceDecision.CANCEL -> {
                overlayCtrl.finishConfirmPrompt(false)
                overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L) to "voice_cancel"
            }
            GraceDecision.WAIT_FOR_TAP -> {
                val tapped = overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 30_000L)
                tapped to "mic_failed_manual"
            }
        }
    }

    private fun formatMessagePreviewSpeech(prompt: String, lang: String): String {
        val lines = prompt.lineSequence().toList()
        val header = lines.getOrNull(0).orEmpty().replace(Regex("^\\[[^\\]]+\\]\\s*"), "")
        val recipient = Regex("Send to\\s+(.+?):?$").find(header)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val body = lines.getOrNull(1).orEmpty().replace("\"", "").trim()
        val hasRecipient = recipient.isNotEmpty() && !recipient.equals("chat", ignoreCase = true)
        val hasBody = body.isNotEmpty() && !body.equals("this message", ignoreCase = true)
        return Phrases.messagePreview(
            recipient = recipient.takeIf { hasRecipient },
            body = body.takeIf { hasBody },
            lang = lang,
        )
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
        return if (joined.endsWith("?") || joined.endsWith(".")) joined else "$joined."
    }

    private fun isSpeechAborted(expectedSeq: Long?, stopIf: () -> Boolean): Boolean {
        if (stopped.get() || stopIf()) return true
        return expectedSeq != null && speechSeq.get() != expectedSeq
    }

    private fun speakAsync(apiKey: String, text: String, cacheKey: String? = null, logText: Boolean = true) {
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
                logText = logText,
            )
        }, "maya-tts-async").start()
    }

    private fun speakBlocking(
        apiKey: String,
        text: String,
        cacheKey: String? = null,
        fallbackTone: AudioIO.Tone? = null,
        stopIf: () -> Boolean = { false },
        logText: Boolean = true,
    ): Boolean {
        val expectedSeq = speechSeq.incrementAndGet()
        activeSpeechClient?.cancel()
        return speakPhrase(
            apiKey = apiKey,
            text = text,
            cacheKey = cacheKey,
            waitForCompletion = true,
            fallbackTone = fallbackTone,
            expectedSeq = expectedSeq,
            stopIf = stopIf,
            logText = logText,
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
        logText: Boolean,
    ): Boolean {
        val clean = text.trim().take(260)
        if (clean.isEmpty() || isSpeechAborted(expectedSeq, stopIf)) return false
        val lang = replyLanguage()
        val profile = Phrases.profile(lang)
        val cacheFile = cacheKey?.let { File(cacheDir, "maya_cue_${it}_$lang.wav") }
        var bytes: ByteArray? = if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 44L) {
            runCatching { cacheFile.readBytes() }.getOrNull()
        } else {
            null
        }
        val cacheHit = bytes != null
        val spoken = if (logText) "text=\"$clean\"" else "chars=${clean.length}"
        RawLog.log("tts_req", "$spoken cacheKey=$cacheKey lang=$lang cacheHit=$cacheHit wait=$waitForCompletion")
        if (bytes == null && apiKey.isNotEmpty() && !isSpeechAborted(expectedSeq, stopIf)) {
            val ttsClient = SarvamClient(apiKey = apiKey, isCancelled = { isSpeechAborted(expectedSeq, stopIf) })
            activeSpeechClient = ttsClient
            val ttsStart = System.currentTimeMillis()
            bytes = try {
                ttsClient.synthesize(clean, languageCode = profile.ttsLanguageCode, speaker = profile.speaker)
            } catch (err: Exception) {
                if (!isSpeechAborted(expectedSeq, stopIf)) {
                    RawLog.log("tts_err", "type=${err.javaClass.simpleName} msg=${err.message.orEmpty().take(160)}")
                }
                null
            } finally {
                if (activeSpeechClient === ttsClient) activeSpeechClient = null
            }
            RawLog.log("tts_synth", "ms=${System.currentTimeMillis() - ttsStart} bytes=${bytes?.size ?: 0} $spoken")
            if (bytes != null && bytes.isNotEmpty() && cacheFile != null) {
                runCatching { cacheFile.writeBytes(bytes) }
            }
        }
        if (isSpeechAborted(expectedSeq, stopIf)) {
            RawLog.log("tts_play", "aborted $spoken")
            return false
        }
        if (bytes == null || bytes.isEmpty()) {
            RawLog.log("tts_play", "fallbackTone=$fallbackTone $spoken")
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
        RawLog.log("tts_play", "ok=$played ms=${System.currentTimeMillis() - playStart} wait=$waitForCompletion bytes=${bytes.size} $spoken")
        if (!played && !isSpeechAborted(expectedSeq, stopIf) && fallbackTone != null) {
            audioIO.playTone(fallbackTone)
        }
        return played
    }

    fun stopTask() {
        RawLog.log("stop", "requested running=${running.get()} recording=${recording.get()}")
        stopped.set(true)
        speechSeq.incrementAndGet()
        audioIO.stopRecording()
        audioIO.stopPlayback()
        activeClient?.cancel()
        activeSpeechClient?.cancel()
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
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    val label = if (cmd.seconds % 60 == 0) "${cmd.seconds / 60} min" else "${cmd.seconds}s"
                    LoopResult("done", 0, "Timer set for $label")
                }
                is QuickCommand.SetAlarm -> {
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
                        .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, cmd.label)
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    val formatted = "%02d:%02d".format(cmd.hour, cmd.minute)
                    LoopResult("done", 0, "Alarm set for $formatted")
                }
                is QuickCommand.OpenSettings -> {
                    val intent = Intent(cmd.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    LoopResult("done", 0, cmd.summary)
                }
                is QuickCommand.Ask -> LoopResult("done", 0, cmd.question)
            }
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
            (running.get() || recording.get() || overlay?.isConfirmPending() == true || audioIO.isPlaying())
        ) {
            stopTask()
        }
        return super.onKeyEvent(event)
    }

    override fun onDestroy() {
        stopTask()
        wakeDetector?.stop()
        wakeDetector = null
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
        private const val VISION_MAX_WIDTH = 720
        private const val VISION_JPEG_QUALITY = 75
        private val CONFIRM_KEYTERMS = listOf("allow", "yes", "ok", "send", "cancel", "no", "stop", "wrong", "wait")

        @Volatile
        var instance: MayaService? = null
            private set
    }
}
