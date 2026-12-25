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
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import app.maya.agent.MainActivity
import app.maya.agent.core.Action
import app.maya.agent.core.AgentLoop
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.LoopResult
import app.maya.agent.core.QuickCommand
import app.maya.agent.core.QuickIntents
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.TargetInfo
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamException
import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.WakeWordDetector
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class MayaService : AccessibilityService() {
    val stopped = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val recording = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val audioIO = AudioIO()
    private var wakeDetector: WakeWordDetector? = null
    private var wakeEnabled = false
    private var executor: ActionExecutor? = null
    private var overlay: OverlayController? = null

    @Volatile
    private var activeClient: SarvamClient? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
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
            Toast.makeText(this, "Grant mic permission in Maya", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val apiKey = readApiKey()
        if (apiKey.isEmpty()) {
            Toast.makeText(this, "Save Sarvam API key in Maya", Toast.LENGTH_SHORT).show()
            return
        }
        if (!recording.compareAndSet(false, true)) return
        wakeDetector?.pause()
        stopped.set(false)
        audioIO.stopPlayback()
        overlay?.setMood(MascotMood.LISTENING)
        Toast.makeText(this, "Listening...", Toast.LENGTH_SHORT).show()

        Thread({
            val wav = audioIO.recordWav(context = this, maxDurationMs = 7_000L)
            recording.set(false)
            if (stopped.get()) {
                resumeWakeWordIfIdle()
                return@Thread
            }
            if (wav == null) {
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "No audio captured", Toast.LENGTH_SHORT).show() }
                resumeWakeWordIfIdle()
                return@Thread
            }
            overlay?.setMood(MascotMood.THINKING)
            val sttClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
            activeClient = sttClient
            val transcript = try {
                sttClient.transcribe(wav, mode = "codemix")
            } catch (e: SarvamException) {
                if (e.statusCode == 499 || stopped.get()) {
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                Log.d(TAG, "stt_error status=${e.statusCode}")
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                mainHandler.post { Toast.makeText(this, "STT error ${e.statusCode}", Toast.LENGTH_SHORT).show() }
                resumeWakeWordIfIdle()
                return@Thread
            } catch (e: Exception) {
                if (stopped.get()) {
                    resumeWakeWordIfIdle()
                    return@Thread
                }
                Log.d(TAG, "stt_error type=${e.javaClass.simpleName}")
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                mainHandler.post { Toast.makeText(this, "No internet or mic error", Toast.LENGTH_SHORT).show() }
                resumeWakeWordIfIdle()
                return@Thread
            } finally {
                if (activeClient === sttClient) activeClient = null
            }
            if (stopped.get()) {
                resumeWakeWordIfIdle()
                return@Thread
            }
            if (transcript.isBlank()) {
                overlay?.setMood(MascotMood.CONFUSED, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "Could not hear command", Toast.LENGTH_SHORT).show() }
                resumeWakeWordIfIdle()
                return@Thread
            }
            Log.d(TAG, "stt_ok chars=${transcript.length}")
            mainHandler.post {
                if (stopped.get()) {
                    resumeWakeWordIfIdle()
                    return@post
                }
                Toast.makeText(this, transcript.take(60), Toast.LENGTH_SHORT).show()
                runTask(transcript, speakOutcome = true)
            }
        }, "maya-voice-in").start()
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

    fun runTask(
        goal: String,
        speakOutcome: Boolean = false,
        onFinished: ((LoopResult) -> Unit)? = null,
    ) {
        if (!running.compareAndSet(false, true)) {
            Toast.makeText(this, "Maya is already running", Toast.LENGTH_SHORT).show()
            return
        }
        val apiKey = readApiKey()
        if (apiKey.isEmpty() && QuickIntents.match(goal) == null) {
            running.set(false)
            val result = LoopResult("parse_error", 0, "Missing Sarvam API key")
            Toast.makeText(this, result.summary, Toast.LENGTH_SHORT).show()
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
            onChatMeta = { Log.d(TAG, it) },
        )
        activeClient = client
        val metrics = resources.displayMetrics

        Thread({
            val effectiveGoal = if (apiKey.isNotEmpty() && goal.any { it.code > 127 }) {
                val translated = runCatching {
                    client.translate(goal, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
                }.onSuccess {
                    if (it.isNotBlank()) Log.d(TAG, "translate_ok")
                }.onFailure { err ->
                    Log.d(TAG, "translate_error type=${err.javaClass.simpleName}")
                }.getOrDefault("")
                translated.ifBlank { goal }
            } else {
                goal
            }

            if (stopped.get()) {
                if (activeClient === client) activeClient = null
                running.set(false)
                resumeWakeWordIfIdle()
                return@Thread
            }

            val quick = QuickIntents.match(effectiveGoal)
            if (quick != null) {
                val quickResult = executeQuickIntent(quick)
                if (quickResult != null) {
                    if (activeClient === client) activeClient = null
                    running.set(false)
                    Log.d(TAG, "quick_intent=${quick.javaClass.simpleName} status=${quickResult.status}")
                    mainHandler.post {
                        currentOverlay?.setMood(MascotMood.WINK, autoResetMs = 2_500L)
                        Toast.makeText(this, "${quickResult.status}: ${quickResult.summary}", Toast.LENGTH_SHORT).show()
                        onFinished?.invoke(quickResult)
                    }
                    if (speakOutcome && apiKey.isNotEmpty() && !stopped.get()) {
                        speakSummary(apiKey, quickResult.summary)
                    }
                    resumeWakeWordIfIdle()
                    return@Thread
                }
            }

            var liveNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
            val runtime = object : AgentRuntime {
                override fun captureTree(): ScreenTree {
                    val captured = currentExecutor.captureScreen()
                    liveNodes = captured.liveNodes
                    return captured.tree
                }

                override fun askModel(systemPrompt: String, userPrompt: String): String {
                    return client.chat(
                        systemPrompt,
                        userPrompt,
                        model = SarvamClient.MODEL_CONVERSATIONS,
                        maxTokens = ACTION_MAX_TOKENS,
                    )
                }

                override fun askVision(systemPrompt: String, userPrompt: String): String? {
                    if (currentExecutor.isForegroundSensitive()) {
                        Log.d(TAG, "vision_skip reason=sensitive")
                        return null
                    }
                    val imageBytes = captureScreenshotJpeg() ?: return null
                    Log.d(TAG, "vision_call bytes=${imageBytes.size}")
                    return client.chatWithScreenshot(systemPrompt, userPrompt, imageBytes)
                }

                override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? {
                    return try {
                        val state = JSONObject()
                            .put("package", tree.packageName)
                            .put("action", action.toString())
                            .put("label", target?.label.orEmpty())
                        val riskQuestion = JSONObject()
                            .put("type", "noul")
                            .put("instructions", "Is tapping this element risky, irreversible, or financially sensitive?")
                        val questions = JSONObject()
                            .put(RISK_QUESTION, riskQuestion)
                        val decision = client.decide(state, questions)
                        val score = decision.probabilityYes(RISK_QUESTION)
                        if (score == null) {
                            val obj = decision.answers[RISK_QUESTION]
                            val sub = obj?.keys()?.asSequence()?.joinToString(",").orEmpty()
                            val probs = obj?.optJSONObject("probabilities")?.keys()?.asSequence()?.joinToString(",").orEmpty()
                            Log.d(TAG, "prism_null keys=${decision.answers.keys.joinToString(",")} sub=$sub probs=$probs")
                        }
                        score
                    } catch (e: SarvamException) {
                        Log.d(TAG, "prism_error status=${e.statusCode}")
                        null
                    } catch (e: Exception) {
                        Log.d(TAG, "prism_error type=${e.javaClass.simpleName}")
                        null
                    }
                }

                override fun confirm(prompt: String): Boolean {
                    return currentOverlay?.showConfirmPrompt(prompt, { stopped.get() }) ?: false
                }

                override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
                    val live = snapshot?.let { liveNodes[it.id] }
                    return currentExecutor.execute(
                        action = action,
                        snapshot = snapshot,
                        liveNode = live,
                        screenWidth = metrics.widthPixels,
                        screenHeight = metrics.heightPixels,
                    )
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
                    onEvent = { Log.d(TAG, it) },
                ).run(effectiveGoal)
            } finally {
                if (activeClient === client) activeClient = null
                running.set(false)
            }

            mainHandler.post {
                Log.d(TAG, "result=${result.status} steps=${result.steps}")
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
            if (speakOutcome && result.summary.isNotBlank() && result.status != "offline" && result.status != "stopped" && !stopped.get()) {
                speakSummary(apiKey, result.summary)
            }
            resumeWakeWordIfIdle()
        }, "maya-agent-loop").start()
    }

    private fun speakSummary(apiKey: String, summary: String) {
        val ttsClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
        activeClient = ttsClient
        try {
            val tts = ttsClient.synthesize(summary.take(160))
            if (!stopped.get()) audioIO.playAudio(this, tts)
        } catch (err: Exception) {
            if (!stopped.get()) Log.d(TAG, "tts_error type=${err.javaClass.simpleName}")
        } finally {
            if (activeClient === ttsClient) activeClient = null
        }
    }

    fun stopTask() {
        stopped.set(true)
        audioIO.stopRecording()
        audioIO.stopPlayback()
        activeClient?.cancel()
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
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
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

        @Volatile
        var instance: MayaService? = null
            private set
    }
}
