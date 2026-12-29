package app.maya.agent.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import app.maya.agent.core.Action
import app.maya.agent.core.AgentLoop
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.AppMatcher
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.ContactMatcher
import app.maya.agent.core.Playbooks
import app.maya.agent.core.PostTapRules
import app.maya.agent.core.LoopResult
import app.maya.agent.core.SafetyGate
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.SensitiveApps
import app.maya.agent.core.TargetInfo
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Only what no tool covers reaches the screen agent. */
internal fun MayaService.runScreenAgent(
    utterance: String,
    agentGoal: String,
    plannerPreparedScreen: Boolean,
    epoch: Long,
    ctx: TurnContext,
    appTask: app.maya.agent.task.AppTask? = null,
): Turn {
    val client = ctx.client
    val apiKey = ctx.apiKey
    val wantsSpeech = ctx.wantsSpeech
    val currentOverlay = ctx.overlay
    val currentExecutor = ctx.exec
    val savedContacts = ctx.savedContacts
    if (wantsSpeech && apiKey.isNotEmpty() && !stopped.get()) {
        speechSeq.incrementAndGet()
        speakAsync(apiKey, "சரி, பண்றேன்.", cacheKey = "on_it")
    }

    val deviceContacts = readDeviceContacts()
    val contactIndex = if (deviceContacts.isNotEmpty() || savedContacts.isNotEmpty()) {
        readContactIndex(savedContacts, deviceContacts)
    } else {
        null
    }
    val contactMatch = if (contactIndex != null) {
        ContactMatcher.match(agentGoal, contactIndex)
    } else {
        ContactMatcher.match(agentGoal, emptyList())
    }
    val effectiveGoal = contactMatch.correctedText
    val fallbackNames = if (contactMatch.matchedNames.isEmpty() && contactIndex != null && utterance != agentGoal) {
        ContactMatcher.match(utterance, contactIndex).matchedNames
    } else {
        emptyList()
    }
    val matchedNames = contactMatch.matchedNames.ifEmpty { fallbackNames }
    if (deviceContacts.isNotEmpty() || matchedNames.isNotEmpty()) {
        RawLog.log("contacts", "localCount=${deviceContacts.size} matched=${matchedNames.size}")
    }
    val routingContacts = savedContacts + matchedNames
    val isPersonTask = PERSON_TASK.containsMatchIn(effectiveGoal) ||
        (fallbackNames.isNotEmpty() && PERSON_TASK.containsMatchIn(utterance))
    val expectedContact = matchedNames.singleOrNull()?.takeIf { isPersonTask }
    val nonContactWords = setOf("photo", "app", "appa", "camera", "tasks", "task", "list", "screen", "home", "house", "paaru", "forum", "vibe")
    val safeMatchedNames = if (isPersonTask) {
        matchedNames
    } else {
        matchedNames.filterNot { name ->
            name.trim().lowercase() in nonContactWords ||
                name.trim().split(Regex("\\s+")).any { it.lowercase() in setOf("photo", "house") }
        }
    }
    // A WhatsApp call: the user already said yes, and the window afterwards must stay shut.
    val callTask = callPreApproved

    // The planner already put the right screen in front; guessing an app from the goal's
    // words ("home", "search") would only move away from it.
    if (!plannerPreparedScreen) preOpenTargetApp(effectiveGoal, currentExecutor, routingContacts)

    val playRequest = PLAY_REQUEST.containsMatchIn("$utterance $agentGoal")
    val audioManager = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
    var autoExitResult: LoopResult? = null
    var localAbortReason: String? = null
    var lastFailedOpenQuery: String? = null
    var failedOpenStreak = 0
    var lastTree: ScreenTree? = null
    var liveNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
    val runtime = object : AgentRuntime {
        override fun captureTree(): ScreenTree {
            val prev = liveNodes.values.toList()
            val captured = currentExecutor.captureScreen()
            liveNodes = captured.liveNodes
            lastTree = captured.tree
            currentExecutor.recycleLiveNodes(prev)
            return captured.tree
        }

        override fun askModel(systemPrompt: String, userPrompt: String): String {
            val llmStart = System.currentTimeMillis()
            RawLog.log("llm_req", "chars=${userPrompt.length} prompt=$userPrompt")
            val reply = client.chat(
                systemPrompt,
                userPrompt,
                model = SarvamClient.MODEL_CONVERSATIONS,
                maxTokens = ACTION_MAX_TOKENS,
                disableReasoning = true,
            )
            val llmMs = System.currentTimeMillis() - llmStart
            pushModelTrace("105b-conv ${llmMs}ms")
            RawLog.log("llm_res", "ms=$llmMs chars=${reply.length} raw=$reply")
            return reply
        }

        override fun askVision(systemPrompt: String, userPrompt: String): String? {
            if (currentExecutor.isForegroundSensitive()) {
                RawLog.log("vision", "skip reason=sensitive")
                return null
            }
            val imageBytes = captureScreenshotJpeg() ?: return null
            val vStart = System.currentTimeMillis()
            RawLog.log("vision_req", "bytes=${imageBytes.size} chars=${userPrompt.length} prompt=$userPrompt")
            val reply = client.chatWithScreenshot(systemPrompt, userPrompt, imageBytes)
            val vMs = System.currentTimeMillis() - vStart
            pushModelTrace("qwen38-27b ${vMs}ms")
            RawLog.log("vision_res", "ms=$vMs chars=${reply.length} raw=$reply")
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
                RawLog.log("prism", "ms=$pMs score=$score pkg=${tree.packageName} state=$state answers=${decision.answers}")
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

        override fun confirm(prompt: String): Boolean =
            confirmAction(prompt, allowAutoSend = false, allowRevise = false) == ConfirmOutcome.Approve

        override fun confirm(prompt: String, allowAutoSend: Boolean): Boolean =
            confirmAction(prompt, allowAutoSend = allowAutoSend, allowRevise = false) == ConfirmOutcome.Approve

        override fun confirmAction(prompt: String, allowAutoSend: Boolean, allowRevise: Boolean): ConfirmOutcome {
            if (debugDryRun) {
                // Automated tests must never send, call or pay through the screen agent.
                RawLog.log("confirm", "DRYRUN denied autoSend=$allowAutoSend")
                return ConfirmOutcome.Deny
            }
            // The user already said yes to this WhatsApp call; do not ask again at its button.
            if (callPreApproved && SafetyGate.allowsPreApprovedWhatsAppCall(prompt, expectedContact)) {
                callPreApproved = false
                RawLog.log("confirm", "pre_approved kind=whatsapp_call")
                return ConfirmOutcome.Approve
            }
            // Debug builds on an emulator: the test hook answers screen-agent confirmations too.
            debugConfirm?.let { answer ->
                RawLog.log("confirm", "debug answer=$answer")
                return if (answer) ConfirmOutcome.Approve else ConfirmOutcome.Deny
            }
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
                epoch = epoch,
            )
        }

        override fun askUser(question: String): String? {
            // Test runs answer by text commands or scripted answers, never through the microphone.
            if (debugConfirm != null) return debugAnswers.removeFirstOrNull()
            if (!session.nextClarify()) return null
            session.recordMaya(question)
            val answer = promptAndListenUser(
                overlayCtrl = currentOverlay,
                client = client,
                apiKey = apiKey,
                cardText = question,
                spokenText = question,
                savedContacts = savedContacts,
                epoch = epoch,
                wantsSpeech = wantsSpeech,
            )
            if (!answer.isNullOrBlank()) session.recordUser(answer)
            return answer
        }

        override fun isEpochCurrent(): Boolean = session.isCurrentEpoch(epoch)

        override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
            localAbortReason = null
            val pkg = snapshot?.packageName.orEmpty()
            if (action is Action.Tap && PostTapRules.isBlockedMusicChromeTap(pkg, snapshot?.viewId, effectiveGoal, playRequest)) {
                val vid = snapshot?.viewId.orEmpty()
                val label = snapshot?.label.orEmpty()
                val miniLabels = lastTree?.nodes.orEmpty()
                    .filter { node ->
                        val nvid = node.viewId?.lowercase().orEmpty()
                        nvid.endsWith(":id/mini_player_metadata") ||
                            nvid.endsWith(":id/mini_player_play_pause_replay_button")
                    }
                    .map { it.label }
                val playingSummary = PostTapRules.musicAlreadyPlayingSummary(
                    pkg = pkg,
                    viewId = vid,
                    label = label,
                    goal = effectiveGoal,
                    playRequest = playRequest,
                    miniPlayerLabels = miniLabels,
                )
                if (playingSummary != null) {
                    RawLog.log("agent", "music_already_playing vid=$vid")
                    autoExitResult = LoopResult("done", 1, playingSummary)
                    return true
                }
                localAbortReason = "MUSIC_CHROME"
                RawLog.log("agent", "music_chrome_blocked vid=$vid")
                return false
            }
            val musicActiveBefore = if (action is Action.Tap && playRequest && pkg in PostTapRules.MUSIC_PACKAGES) {
                audioManager?.isMusicActive == true
            } else {
                false
            }
            val live = snapshot?.let { liveNodes[it.id] }
            val ok = currentExecutor.execute(
                action = action,
                snapshot = snapshot,
                liveNode = live,
                screenWidth = ctx.screenWidth,
                screenHeight = ctx.screenHeight,
                expectedContact = expectedContact,
            )
            if (!ok && currentExecutor.lastAbortReason == "WRONG_OPEN_CHAT" && !stopped.get()) {
                val backed = performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                RawLog.log("agent", "wrong_open_chat_back ok=$backed")
            }
            if (action !is Action.Wait) {
                RawLog.log(
                    "execute",
                    "action=${action.javaClass.simpleName} pkg=$pkg role=${snapshot?.role.orEmpty()} click=${snapshot?.clickable} edit=${snapshot?.editable} hasId=${!snapshot?.viewId.isNullOrBlank()} hasContact=${!snapshot?.activeContact.isNullOrBlank()} ok=$ok abort=${currentExecutor.lastAbortReason.orEmpty()}",
                )
            }
            if (ok && action is Action.Tap && PostTapRules.isCameraShutter(pkg, snapshot?.viewId)) {
                val waitEnd = System.currentTimeMillis() + 500L
                while (System.currentTimeMillis() < waitEnd && !stopped.get()) {
                    runCatching { Thread.sleep(50L) }
                }
                if (!stopped.get()) {
                    autoExitResult = LoopResult("done", 1, "Photo taken")
                }
            } else if (ok && action is Action.Tap && playRequest && pkg in PostTapRules.MUSIC_PACKAGES) {
                val afterPlaying = waitForPlayback(timeoutMs = 1_500L)
                val summary = PostTapRules.musicAutoCompleteSummary(
                    pkg = pkg,
                    viewId = snapshot?.viewId,
                    label = snapshot?.label.orEmpty(),
                    goal = effectiveGoal,
                    playRequest = playRequest,
                    musicActiveAfterTap = afterPlaying,
                    musicActiveBeforeTap = musicActiveBefore,
                )
                if (summary != null && !stopped.get()) {
                    autoExitResult = LoopResult("done", 1, summary)
                }
            } else if (!ok && action is Action.Open) {
                val key = action.appName.trim().lowercase()
                if (key == lastFailedOpenQuery) {
                    failedOpenStreak++
                } else {
                    lastFailedOpenQuery = key
                    failedOpenStreak = 1
                }
                if (failedOpenStreak >= 2 && !stopped.get()) {
                    autoExitResult = LoopResult("not_found", failedOpenStreak, "App not found")
                }
            } else if (action !is Action.Wait) {
                lastFailedOpenQuery = null
                failedOpenStreak = 0
            }
            return ok
        }

        override fun isSensitiveApp(appName: String): Boolean = currentExecutor.isSensitiveAppQuery(appName)

        override fun wasSensitiveAbort(): Boolean = currentExecutor.lastSensitiveAbort

        override fun lastAbortReason(): String? = localAbortReason ?: currentExecutor.lastAbortReason

        override fun isStopped(): Boolean = stopped.get() || autoExitResult != null
    }

    val agentResult = try {
        if (appTask != null) app.maya.agent.task.TaskRunner(
            runtime = runtime,
            task = appTask,
            lang = turnLanguage.code.substringBefore('-'),
            installed = { pkg -> packageManager.getLaunchIntentForPackage(pkg) != null },
            playbooks = Playbooks.load(this),
            screenWidth = ctx.screenWidth,
            screenHeight = ctx.screenHeight,
            log = { RawLog.log("task", it) },
        ).run() else AgentLoop(
            runtime = runtime,
            trustedContacts = savedContacts,
            matchedContacts = safeMatchedNames,
            expectedContact = expectedContact,
            playbooks = Playbooks.load(this),
            maxClarifyTurns = session.remainingClarify(),
            screenWidth = ctx.screenWidth,
            screenHeight = ctx.screenHeight,
            settleMs = 350L,
            onEvent = { RawLog.log("agent", it.replace(OPEN_EVENT_REGEX, "Open")) },
        ).run(effectiveGoal)
    } finally {
        callPreApproved = false
    }

    val effectiveResult = autoExitResult?.takeIf { !stopped.get() }?.let { exit ->
        RawLog.log("agent", "auto_exit status=${exit.status} steps=${agentResult.steps} summary=\"${exit.summary}\"")
        exit.copy(steps = agentResult.steps.coerceAtLeast(1))
    } ?: agentResult

    if (effectiveResult.status == "revise") {
        // The summary is the user's own words ("change it to ..."): they run as the next turn,
        // planned with the command they change, and are never logged.
        RawLog.log("agent", "revise chars=${effectiveResult.summary.length}")
        return Turn(effectiveResult, "agent", spoken = true, reenter = effectiveResult.summary)
    }

    // "Done" for a play request must mean something is playing; the model can believe it
    // tapped a video when it did not.
    val result = if (effectiveResult.status == "done" && playRequest && !waitForPlayback()) {
        RawLog.log("verify", "action=playback_check dry=$debugDryRun playing=false")
        LoopResult("not_verified", effectiveResult.steps, "Playback did not start")
    } else {
        if (effectiveResult.status == "done" && playRequest) {
            RawLog.log("verify", "action=playback_check dry=$debugDryRun playing=true")
        }
        effectiveResult
    }
    val finalSummary = if (result.status == "done" &&
        turnLanguage != app.maya.agent.core.ReplyLanguages.ENGLISH &&
        result.summary.isNotBlank() &&
        app.maya.agent.core.ReplyLanguages.scriptLanguage(result.summary) == null &&
        apiKey.isNotEmpty()
    ) {
        val tr = runCatching {
            client.translate(trimForSpeech(result.summary, MAX_AUTO_SPEECH_CHARS), sourceLanguageCode = "en-IN", targetLanguageCode = turnLanguage.code)
        }.getOrNull()
        trimForSpeech(tr?.takeIf { it.isNotBlank() } ?: result.summary, MAX_AUTO_SPEECH_CHARS)
    } else if (result.status == "done") {
        trimForSpeech(result.summary, MAX_AUTO_SPEECH_CHARS)
    } else {
        result.summary
    }
    val finalResult = if (finalSummary != result.summary) result.copy(summary = finalSummary) else result
    when {
        finalResult.status == "done" && expectedContact != null -> session.resetAll()
        finalResult.status == "done" -> session.updateContext(outcome = finalResult.summary)
        else -> session.clearTaskContext()
    }
    return Turn(finalResult, "agent", spoken = false, followUp = !callTask)
}

internal fun MayaService.ensureUnlocked(): Boolean {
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

internal fun MayaService.preOpenTargetApp(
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

internal fun MayaService.isTouchExplorationEnabled(): Boolean {
    val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    return am?.isTouchExplorationEnabled == true
}

internal fun MayaService.captureScreenshotJpeg(): ByteArray? {
    val resultRef = AtomicReference<ByteArray?>(null)
    val latch = CountDownLatch(1)
    takeScreenshot(
        Display.DEFAULT_DISPLAY,
        screenshotExecutor,
        object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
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
