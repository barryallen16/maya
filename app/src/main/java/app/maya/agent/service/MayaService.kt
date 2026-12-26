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
import app.maya.agent.core.ContactMatcher
import app.maya.agent.core.LoopResult
import app.maya.agent.core.QuickCommand
import app.maya.agent.core.QuickIntents
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.SensitiveApps
import app.maya.agent.core.TargetInfo
import app.maya.agent.core.VoiceConfirm
import app.maya.agent.core.VoiceReply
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
    private val transcribing = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val audioIO = AudioIO()
    private val speechSeq = AtomicLong(0L)
    private val modelTrace = ArrayDeque<String>()
    private var wakeDetector: WakeWordDetector? = null
    private var wakeEnabled = false
    private var executor: ActionExecutor? = null
    private var overlay: OverlayController? = null

    @Volatile
    private var activeClient: SarvamClient? = null

    @Volatile
    private var activeSpeechClient: SarvamClient? = null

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
        stopped.set(false)
        resetModelTrace()
        speechSeq.incrementAndGet()
        activeSpeechClient?.cancel()
        audioIO.stopPlayback()
        overlay?.setMood(MascotMood.LISTENING)
        vibrateWake(durationMs = 55L)
        Toast.makeText(this, "Listening...", Toast.LENGTH_SHORT).show()

        Thread({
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
            )
            val audio = result as? AudioIO.RecordResult.Audio
            val micMs = System.currentTimeMillis() - micStartMs
            RawLog.log("mic", "end ms=$micMs bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} stopped=${stopped.get()}")
            if (audio != null && !stopped.get()) {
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
            if (audio == null) {
                transcribing.set(false)
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "No audio captured", Toast.LENGTH_SHORT).show() }
                speakBlocking(apiKey, "கேக்கல, திரும்ப சொல்லுங்க.", cacheKey = "no_audio_v2", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            }
            val wav = audio.wav
            overlay?.setMood(MascotMood.THINKING)
            val sttClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
            activeClient = sttClient
            val sttKeyterms = buildSttKeyterms(readTrustedContacts())
            val sttStartMs = System.currentTimeMillis()
            val transcript = try {
                sttClient.transcribe(wav, mode = "translit", keyterms = sttKeyterms)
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
            val sttMs = System.currentTimeMillis() - sttStartMs
            pushModelTrace("saaras:v4 ${sttMs}ms")
            RawLog.log("stt", "ok mode=translit keyterms=${sttKeyterms.size} ms=$sttMs chars=${transcript.length}")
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
        return names.toList()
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
        val savedContacts = readTrustedContacts()
        RawLog.log("task", "start chars=${goal.length} wantsSpeech=$wantsSpeech trustedCount=${savedContacts.size}")

        Thread({
            val directQuick = QuickIntents.match(goal)
            val translatedForQuick = if (directQuick == null && apiKey.isNotEmpty() && QuickIntents.needsIndicTranslation(goal)) {
                val trStart = System.currentTimeMillis()
                runCatching {
                    client.translate(goal, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
                }.onSuccess {
                    val trMs = System.currentTimeMillis() - trStart
                    pushModelTrace("mayura:v1 ${trMs}ms")
                    RawLog.log("translate", "ok ms=$trMs inChars=${goal.length} outChars=${it.length}")
                }.onFailure { err ->
                    RawLog.log("translate", "error type=${err.javaClass.simpleName}")
                }.getOrDefault("")
            } else {
                ""
            }

            if (stopped.get()) {
                if (activeClient === client) activeClient = null
                running.set(false)
                resumeWakeWordIfIdle()
                return@Thread
            }

            val quick = directQuick ?: translatedForQuick.takeIf { it.isNotBlank() }?.let { QuickIntents.match(it) }
            if (quick is QuickCommand.OpenSettings && !ensureUnlocked()) {
                finishLocked(client, currentOverlay, wantsSpeech, apiKey, onFinished)
                return@Thread
            }
            if (quick != null) {
                val quickResult = executeQuickIntent(quick)
                if (quickResult != null) {
                    if (activeClient === client) activeClient = null
                    running.set(false)
                    RawLog.log("quick", "cmd=${quick.javaClass.simpleName} status=${quickResult.status}")
                    pushModelTrace("quick intent")
                    mainHandler.post {
                        currentOverlay?.setMood(MascotMood.WINK, autoResetMs = 2_500L)
                        Toast.makeText(this, "${quickResult.status}: ${quickResult.summary}", Toast.LENGTH_SHORT).show()
                        onFinished?.invoke(quickResult)
                    }
                    if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                        speakBlocking(apiKey, toTanglish(quickResult.summary))
                    }
                    resumeWakeWordIfIdle()
                    return@Thread
                }
            }

            if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                speechSeq.incrementAndGet()
                speakAsync(apiKey, "சரி, பண்றேன்.", cacheKey = "on_it_v2")
            }

            if (!ensureUnlocked()) {
                finishLocked(client, currentOverlay, wantsSpeech, apiKey, onFinished)
                return@Thread
            }

            val deviceContacts = readDeviceContacts()
            val contactMatch = ContactMatcher.match(goal, savedContacts.toList() + deviceContacts)
            val effectiveGoal = contactMatch.correctedText
            if (deviceContacts.isNotEmpty() || contactMatch.matchedNames.isNotEmpty()) {
                RawLog.log("contacts", "localCount=${deviceContacts.size} matched=${contactMatch.matchedNames.size}")
            }
            val routingContacts = savedContacts + contactMatch.matchedNames

            preOpenTargetApp(effectiveGoal, currentExecutor, routingContacts)

            var liveNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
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

            val result = try {
                AgentLoop(
                    runtime = runtime,
                    trustedContacts = savedContacts,
                    matchedContacts = contactMatch.matchedNames,
                    screenWidth = metrics.widthPixels,
                    screenHeight = metrics.heightPixels,
                    settleMs = 350L,
                    onEvent = { RawLog.log("agent", it) },
                ).run(effectiveGoal)
            } finally {
                if (activeClient === client) activeClient = null
                running.set(false)
            }

            mainHandler.post {
                RawLog.log("result", "status=${result.status} steps=${result.steps}")
                if (result.status == "masked") pushModelTrace("masked")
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
                    text = toTanglish(result.summary),
                    cacheKey = cacheKey,
                    fallbackTone = tone,
                    pace = if (cacheKey == null) CONFIRM_TTS_PACE else 1.0,
                )
            }
            resumeWakeWordIfIdle()
        }, "maya-agent-loop").start()
        return true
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
                text = toTanglish(result.summary),
                fallbackTone = AudioIO.Tone.ERROR,
                pace = CONFIRM_TTS_PACE,
            )
        }
        resumeWakeWordIfIdle()
    }

    private fun preOpenTargetApp(
        goal: String,
        currentExecutor: ActionExecutor,
        knownContacts: Set<String>,
    ) {
        if (stopped.get()) return
        val target = AppMatcher.findTargetApp(goal, currentExecutor.listLaunchableApps(), knownContacts) ?: return
        if (SensitiveApps.isSensitive(target.packageName, readExtraSensitiveApps())) return
        val prevPkg = currentExecutor.currentPackageName()
        if (prevPkg == target.packageName) return
        RawLog.log("preopen", "pkg=${target.packageName}")
        if (!currentExecutor.openPackageComponent(target.packageName, target.activityName)) return
        val deadline = System.currentTimeMillis() + AgentLoop.OPEN_SETTLE_MS
        while (System.currentTimeMillis() < deadline && !stopped.get()) {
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
        wantsSpeech: Boolean,
    ): Boolean {
        val isWhatsAppSend = allowAutoSend || prompt.startsWith("[whatsapp] Send to ")
        val voiceGrace = isWhatsAppSend && wantsSpeech && apiKey.isNotEmpty() &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val cardPrompt = if (voiceGrace) "$prompt\n(Say send or cancel, or tap below)" else prompt
        val spokenPrompt = if (isWhatsAppSend) {
            formatMessagePreviewSpeech(prompt)
        } else {
            "${formatConfirmForSpeech(prompt)} Allow இல்ல cancel?"
        }
        val allowText = if (isWhatsAppSend) "Send" else "Allow"
        if (!overlayCtrl.startConfirmPrompt(cardPrompt, spokenPrompt, allowLabel = allowText) { stopped.get() }) {
            RawLog.log("confirm", "start_failed autoSend=$allowAutoSend")
            return false
        }
        RawLog.log("confirm", "start autoSend=$allowAutoSend voiceGrace=$voiceGrace")
        return try {
            if (voiceGrace) {
                audioIO.playTone(AudioIO.Tone.CONFIRM)
                val spokenOk = speakBlocking(
                    apiKey = apiKey,
                    text = spokenPrompt,
                    fallbackTone = AudioIO.Tone.CONFIRM,
                    stopIf = { !overlayCtrl.isConfirmPending() },
                    pace = CONFIRM_TTS_PACE,
                )
                if (!overlayCtrl.isConfirmPending() || stopped.get()) {
                    return overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L)
                }
                Thread.sleep(150L)
                if (!overlayCtrl.isConfirmPending() || stopped.get()) {
                    return overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L)
                }
                if (!spokenOk) {
                    RawLog.log("confirm", "speech_failed_manual_wait")
                    val tapped = overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 30_000L)
                    RawLog.log("confirm", "end source=manual_no_speech allowed=$tapped")
                    return tapped
                }
                waitCancelOrAutoSend(overlayCtrl, client)
            } else {
                audioIO.playTone(AudioIO.Tone.CONFIRM)
                if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
                    speechSeq.incrementAndGet()
                    activeSpeechClient?.cancel()
                    speakAsync(apiKey, spokenPrompt, pace = CONFIRM_TTS_PACE)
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

    private fun waitCancelOrAutoSend(overlayCtrl: OverlayController, client: SarvamClient): Boolean {
        RawLog.log("confirm_mic", "start maxMs=3500 noSpeechMs=3000")
        val result = audioIO.recordWav(
            context = this,
            maxDurationMs = 3_500L,
            noSpeechTimeoutMs = 3_000L,
            isCancelled = { stopped.get() || !overlayCtrl.isConfirmPending() },
            onStats = { RawLog.log("confirm_mic_stats", it) },
        )
        val audio = result as? AudioIO.RecordResult.Audio
        RawLog.log("confirm_mic", "end bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} pending=${overlayCtrl.isConfirmPending()}")
        if (!overlayCtrl.isConfirmPending()) {
            val tapped = overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L)
            RawLog.log("confirm", "end source=tap_during_mic allowed=$tapped")
            return tapped
        }
        if (stopped.get()) {
            overlayCtrl.finishConfirmPrompt(false)
            RawLog.log("confirm", "end source=stopped allowed=false")
            return overlayCtrl.awaitConfirmPrompt({ true }, timeoutMs = 1L)
        }
        if (audio == null) {
            val reason = when (result) {
                AudioIO.RecordResult.NoSpeech -> "no_speech"
                AudioIO.RecordResult.Failed -> "mic_failed"
                AudioIO.RecordResult.Cancelled -> "cancelled"
                is AudioIO.RecordResult.Audio -> "empty"
            }
            RawLog.log("confirm", "mic_empty_manual_wait reason=$reason")
            val tapped = overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 30_000L)
            RawLog.log("confirm", "end source=manual_after_$reason allowed=$tapped")
            return tapped
        }
        val wav = audio.wav
        val reply = runCatching {
            val raw = client.transcribe(wav, mode = "translate", keyterms = CONFIRM_KEYTERMS)
            var parsed = VoiceConfirm.parse(raw)
            var translated = ""
            if (parsed == VoiceReply.UNKNOWN && QuickIntents.needsIndicTranslation(raw)) {
                translated = client.translate(raw, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
                parsed = VoiceConfirm.parse(translated)
            }
            RawLog.log("confirm_stt", "rawChars=${raw.length} translatedChars=${translated.length} parsed=$parsed")
            parsed
        }.onFailure { err ->
            RawLog.log("confirm_stt", "error type=${err.javaClass.simpleName}")
        }.getOrDefault(VoiceReply.UNKNOWN)
        val accepted = reply == VoiceReply.ALLOW
        overlayCtrl.finishConfirmPrompt(accepted)
        RawLog.log("confirm", "end source=voice_confirm allowed=$accepted")
        return overlayCtrl.awaitConfirmPrompt({ stopped.get() }, timeoutMs = 1L)
    }

    private fun formatMessagePreviewSpeech(prompt: String): String {
        val lines = prompt.lineSequence().toList()
        val header = lines.getOrNull(0).orEmpty().replace(Regex("^\\[[^\\]]+\\]\\s*"), "")
        val recipient = Regex("Send to\\s+(.+?):?$").find(header)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val body = lines.getOrNull(1).orEmpty().replace("\"", "").trim()
        val hasRecipient = recipient.isNotEmpty() && !recipient.equals("chat", ignoreCase = true)
        val hasBody = body.isNotEmpty() && !body.equals("this message", ignoreCase = true)
        return when {
            hasRecipient && hasBody -> "$recipient-க்கு: $body. Send இல்ல cancel?"
            hasRecipient -> "$recipient-க்கு send?"
            hasBody -> "$body. Send இல்ல cancel?"
            else -> "Send இல்ல cancel?"
        }
    }

    private fun toTanglish(summary: String): String {
        val s = summary.trim()
        return when {
            s.equals("Message sent", ignoreCase = true) -> "Message அனுப்பியாச்சு."
            s.equals("Cancelled", ignoreCase = true) -> "Cancel பண்ணிட்டேன்."
            s.equals("Stopped", ignoreCase = true) -> "நிறுத்தியாச்சு."
            s.equals("Paused on sensitive app", ignoreCase = true) -> "Sensitive app, pause பண்ணிட்டேன்."
            s.equals("Paused on password field", ignoreCase = true) -> "Password field, pause பண்ணிட்டேன்."
            s.equals("Unlock your phone first", ignoreCase = true) -> "Phone lock-ல இருக்கு, unlock பண்ணுங்க."
            s.equals("Screen did not change", ignoreCase = true) -> "Screen மாறல."
            s.equals("Action failed", ignoreCase = true) -> "முடியல, error வந்துச்சு."
            s.equals("No internet connection", ignoreCase = true) -> "Internet இல்ல."
            s.equals("Unrecognized action", ignoreCase = true) -> "புரியல, திரும்ப சொல்லுங்க."
            s.equals("Screen unreadable", ignoreCase = true) -> "Screen படிக்க முடியல."
            s.equals("Vision unavailable", ignoreCase = true) -> "Screen பார்க்க முடியல."
            s.startsWith("Sarvam API ", ignoreCase = true) -> "API error, திரும்ப try பண்ணுங்க."
            s.startsWith("Stopped after ", ignoreCase = true) -> "Steps முடிஞ்சிடுச்சு, நிறுத்தியாச்சு."
            s.startsWith("Timer set for ", ignoreCase = true) -> "${s.removePrefix("Timer set for ")}-க்கு timer வச்சிட்டேன்."
            s.startsWith("Alarm set for ", ignoreCase = true) -> "${s.removePrefix("Alarm set for ")}-க்கு alarm வச்சிட்டேன்."
            s.startsWith("Timer requested for ", ignoreCase = true) -> "${s.removePrefix("Timer requested for ")}-க்கு timer open பண்ணிட்டேன்."
            s.startsWith("Alarm requested for ", ignoreCase = true) -> "${s.removePrefix("Alarm requested for ")}-க்கு alarm open பண்ணிட்டேன்."
            s.startsWith("Choose ", ignoreCase = true) -> s
            s.startsWith("Opened ", ignoreCase = true) -> "${s.removePrefix("Opened ")} open பண்ணிட்டேன்."
            s.equals("Done", ignoreCase = true) -> "முடிஞ்சிடுச்சு."
            s.any { it in '\u0B80'..'\u0BFF' } -> s
            else -> "$s, முடிஞ்சிடுச்சு."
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
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val resolved = intent.resolveActivity(packageManager) ?: return null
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
                    val resolved = intent.resolveActivity(packageManager) ?: return null
                    if (resolved.packageName == "android") {
                        startActivity(intent)
                        return LoopResult("done", 0, "Choose a clock app to finish alarm")
                    }
                    intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    startActivity(intent)
                    val formatted = "%02d:%02d".format(cmd.hour, cmd.minute)
                    LoopResult("done", 0, "Alarm requested for $formatted")
                }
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
        private const val WAKE_CUE_KEY = "wake_ack_v1"
        private const val WAKE_CUE_TEXT = "சொல்லுங்க?"
        private const val MIC_CHANNEL_ID = "maya_mic"
        private const val MIC_NOTIFICATION_ID = 1001
        private const val VISION_MAX_WIDTH = 720
        private const val VISION_JPEG_QUALITY = 75
        private const val MAX_DEVICE_CONTACTS = 5000
        private val STT_KEYTERMS = listOf(
            "YouTube", "WhatsApp", "Instagram", "Rapido", "Spotify",
            "Messages", "Chrome", "Play Store", "Maya", "Settings", "Wi-Fi",
        )
        private val CONFIRM_KEYTERMS = listOf("allow", "yes", "ok", "send", "cancel", "no", "stop", "wrong", "wait")

        @Volatile
        var instance: MayaService? = null
            private set
    }
}
