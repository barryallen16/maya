package app.maya.agent.service

import android.Manifest
import android.content.pm.PackageManager
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.ContactEntry
import app.maya.agent.core.ContactMatch
import app.maya.agent.core.ConversationFlow
import app.maya.agent.core.FlowAction
import app.maya.agent.core.FlowState
import app.maya.agent.core.Phrases
import app.maya.agent.core.ReplyLanguages
import app.maya.agent.core.Plan
import app.maya.agent.core.PlanStep
import app.maya.agent.core.Planner
import app.maya.agent.core.LoopResult
import app.maya.agent.core.QuickIntents
import app.maya.agent.core.VoiceConfirm
import app.maya.agent.core.VoiceReply
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.StreamingStt

internal fun MayaService.cancelTurn(apiKey: String): Turn {
    val pending = flowState !is FlowState.Idle
    resetFlow()
    verify("cancel", "pending" to pending)
    speakBlocking(apiKey, "சரி, cancel பண்ணிட்டேன்.", cacheKey = "cancelled")
    return Turn(LoopResult("denied", 0, "Cancelled"), "flow", spoken = true)
}

/** Asks the next question of a message being drafted, within the clarify budget. */
internal fun MayaService.askFlowQuestion(action: FlowAction.Ask, apiKey: String): Turn {
    if (!session.nextClarify()) {
        resetFlow()
        RawLog.log("flow", "needs_input reason=clarify_budget")
        return Turn(LoopResult("needs_input", 0, action.question), "flow", spoken = false)
    }
    flowState = action.nextState
    session.recordMaya(action.question)
    verify("ask", "kind" to "flow")
    speakBlocking(apiKey, action.question)
    return Turn(LoopResult("ask", 0, action.question), "flow", spoken = true)
}

/** A drafted message is complete: send it through the same spoken yes/no as a planned one. */
internal fun MayaService.runFlowMessage(action: FlowAction.RunMessage, ctx: TurnContext): Turn {
    flowState = FlowState.Idle
    if (!ensureUnlocked()) {
        resetFlow()
        return lockedTurn()
    }
    val match = flowContact(action.contact)
    if (match == null) {
        resetFlow()
        RawLog.log("flow", "contact_missing")
        speakBlocking(ctx.apiKey, "அந்த contact கிடைக்கல.", fallbackTone = AudioIO.Tone.ERROR)
        return Turn(LoopResult("not_found", 0, "Contact not found"), "flow", spoken = true)
    }
    session.updateContext(app = WHATSAPP_PKG, contact = match.contact.name, draft = action.draft)
    val plan = Plan(say = "", steps = listOf(PlanStep.WhatsAppMessage(0, action.draft)))
    val outcome = runPlan(plan, listOf(match), ctx.client, ctx.apiKey, ctx.overlay, ctx.exec)
    val result = outcome.result ?: LoopResult("execute_failed", 0, "Step failed")
    // Sent, cancelled or failed, this message is finished.
    resetFlow()
    return Turn(result, "flow", spoken = true, followUp = true)
}

internal fun MayaService.runStartShoppingOrder(action: FlowAction.StartShoppingOrder, ctx: TurnContext): Turn {
    flowState = FlowState.Idle
    if (!ensureUnlocked()) {
        resetFlow()
        return lockedTurn()
    }
    val itemsText = action.items.joinToString(", ")
    val appLabel = when {
        action.appPackage == "in.swiggy.android" && action.category == "grocery" -> "Instamart"
        action.appPackage == "com.grofers.customerapp" -> "Blinkit"
        action.appPackage == "com.application.zomato" -> "Zomato"
        else -> "Swiggy"
    }
    val launch = packageManager.getLaunchIntentForPackage(action.appPackage)
    if (launch == null) {
        val fallback = ConversationFlow.fallbackAppFor(action.appPackage, action.category)
        if (fallback != null) {
            val q = "$appLabel is not installed. Try ${fallback.second} instead?"
            flowState = FlowState.ShoppingList(
                items = action.items,
                category = action.category,
                targetApp = action.appPackage,
                stage = FlowState.ShoppingList.Stage.CONFIRM_FALLBACK,
            )
            session.recordMaya(q)
            speakBlocking(ctx.apiKey, q)
            return Turn(LoopResult("ask", 0, q), "flow", spoken = true)
        }
        resetFlow()
        speakBlocking(ctx.apiKey, "$appLabel is not installed.", fallbackTone = AudioIO.Tone.ERROR)
        return Turn(LoopResult("not_found", 0, "$appLabel not installed"), "flow", spoken = true)
    }
    startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    waitForPackage(action.appPackage, LINK_FOREGROUND_MS)
    Thread.sleep(PLAN_SETTLE_MS)
    val instamartPrefix = if (action.appPackage == "in.swiggy.android" && action.category == "grocery") {
        "Tap the Instamart tab first, never search in Swiggy Food. "
    } else {
        ""
    }
    val goal = "${instamartPrefix}Check delivery address label, search and add these items: $itemsText. " +
        "If any item is unavailable, finish with 'MISSING: <item name>'. " +
        "Otherwise open cart, apply the best coupon, select Cash on Delivery if available, and read back address, ETA, discount, and final total without placing the order."
    val epoch = session.bumpEpoch()
    val turn = runScreenAgent(itemsText, goal, plannerPreparedScreen = true, epoch = epoch, ctx = ctx, appTask = null)
    val summary = turn.result.summary
    val missingMatch = Regex("MISSING:\\s*(.+)", RegexOption.IGNORE_CASE).find(summary)
    if (missingMatch != null) {
        val missingItems = missingMatch.groupValues[1]
            .split(Regex("\\s*,\\s*"))
            .map { it.trim().trimEnd('.') }
            .filter { it.isNotEmpty() }
        val fallback = ConversationFlow.fallbackAppFor(action.appPackage, action.category)
        if (missingItems.isNotEmpty() && fallback != null) {
            val q = "Couldn't find ${missingItems.joinToString(", ")} on $appLabel. Try ${fallback.second} instead?"
            flowState = FlowState.ShoppingList(
                items = missingItems,
                category = action.category,
                targetApp = action.appPackage,
                stage = FlowState.ShoppingList.Stage.CONFIRM_FALLBACK,
            )
            session.recordMaya(q)
            speakBlocking(ctx.apiKey, q)
            return Turn(LoopResult("ask", turn.result.steps, q), "flow", spoken = true)
        }
    }
    resetFlow()
    return turn
}

internal fun MayaService.runNavigatePlace(action: FlowAction.NavigatePlace, ctx: TurnContext): Turn {
    flowState = FlowState.Idle
    if (!ensureUnlocked()) {
        resetFlow()
        return lockedTurn()
    }
    val ok = performDeviceStep(PlanStep.Navigate(action.place))
    if (!ok) {
        speakBlocking(ctx.apiKey, "Could not start navigation to ${action.place}.", fallbackTone = AudioIO.Tone.ERROR)
        return Turn(LoopResult("execute_failed", 0, "Navigation failed"), "flow", spoken = true)
    }
    val msg = "Starting navigation to ${action.place}."
    speakBlocking(ctx.apiKey, msg)
    session.updateContext(outcome = msg)
    return Turn(LoopResult("done", 1, msg), "flow", spoken = true, followUp = true)
}

/**
 * Contact names an answer may mean, for the conversation flow: the strong matches only, so
 * "Akka" with two close contacts asks which one, and a clear name resolves at once.
 */
internal fun MayaService.flowNames(utterance: String, ctx: TurnContext): List<String> {
    // A name said in Tamil script ("அக்கா") matches a saved "Akka" only through its English form.
    val english = if (ctx.apiKey.isNotEmpty() && QuickIntents.needsIndicTranslation(utterance)) {
        runCatching { ctx.client.translate(utterance, sourceLanguageCode = "auto", targetLanguageCode = "en-IN") }
            .onFailure { RawLog.log("translate", "error type=${it.javaClass.simpleName}") }
            .getOrDefault("")
    } else {
        ""
    }
    val matches = Planner.contactCandidates(listOf(utterance, english).filter { it.isNotBlank() }, loadContacts())
    val top = matches.firstOrNull()?.score ?: return emptyList()
    val strong = matches.filter { it.score >= top - FLOW_NAME_MARGIN }
    flowCandidates = (strong + flowCandidates).distinctBy { it.contact }
    return strong.map { it.contact.name }.distinct()
}

/** The entry to message for [name]: the number WhatsApp has, else the primary or mobile one. */
internal fun MayaService.flowContact(name: String): ContactMatch? {
    val pool = flowCandidates.filter { it.contact.name.equals(name, ignoreCase = true) }.map { it.contact }
        .ifEmpty { loadContacts().filter { it.name.equals(name, ignoreCase = true) } }
    val best = pool.maxWithOrNull(
        compareBy<ContactEntry>({ it.onWhatsApp }, { it.primary }, { it.mobile }, { it.timesContacted }),
    ) ?: return null
    return ContactMatch(best, 1.0)
}

/** Forgets the conversation: after a cancel, a stop, a finished message or a test reset. */
internal fun MayaService.resetFlow() {
    session.resetAll()
    flowState = FlowState.Idle
    flowCandidates = emptyList()
}

/** True while Maya's last question still waits for its answer. */
internal fun MayaService.flowPending(): Boolean =
    flowState !is FlowState.Idle && System.currentTimeMillis() - flowSinceMs <= FLOW_PENDING_MS

/** A question nobody answered for a minute is dropped, so a later command is never read as its answer. */
internal fun MayaService.expireStaleFlow() {
    if (flowState is FlowState.Idle || flowPending()) return
    RawLog.log("flow", "expired state=${flowState.javaClass.simpleName}")
    flowState = FlowState.Idle
    flowCandidates = emptyList()
    session.resetClarify()
}

/** A command that is not an answer ends any open question. */
internal fun MayaService.endClarifying() {
    if (flowState is FlowState.ClarifyingPlan) flowState = FlowState.Idle
    flowCandidates = emptyList()
    session.resetClarify()
}

internal fun MayaService.runConfirmInteraction(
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
    val canRevise = allowRevise && isWhatsAppSend
    val voiceGrace = wantsSpeech && apiKey.isNotEmpty() &&
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val cardPrompt = when {
        voiceGrace && canRevise -> "$prompt\n(Say send, cancel, or a change)"
        voiceGrace && isWhatsAppSend -> "$prompt\n(Say send or cancel, or tap below)"
        voiceGrace -> "$prompt\n(Say allow or cancel, or tap below)"
        else -> prompt
    }
    val spokenPrompt = if (isWhatsAppSend) {
        formatMessagePreviewSpeech(prompt, canRevise)
    } else {
        "${formatConfirmForSpeech(prompt)} Allow இல்ல cancel?"
    }
    val allowText = if (isWhatsAppSend) "Send" else "Allow"
    val isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) }
    if (!overlayCtrl.startConfirmPrompt(
            message = cardPrompt,
            spokenAnnouncement = spokenPrompt,
            allowLabel = allowText,
            showAllowButton = true,
            showReplyButton = canRevise,
            isStopped = isCancelled,
        )
    ) {
        RawLog.log("confirm", "start_failed autoSend=$allowAutoSend")
        return ConfirmOutcome.Deny
    }
    RawLog.log("confirm", "start autoSend=$allowAutoSend voiceGrace=$voiceGrace revise=$canRevise")
    return try {
        speechSeq.incrementAndGet()
        cancelSpeech()
        audioIO.stopPlayback()
        if (voiceGrace) {
            var btHeld = false
            try {
                audioIO.playTone(AudioIO.Tone.CONFIRM, this)
                val spokenOk = speakBlocking(
                    apiKey = apiKey,
                    text = spokenPrompt,
                    fallbackTone = AudioIO.Tone.CONFIRM,
                    stopIf = { !overlayCtrl.isConfirmPending() || !session.isCurrentEpoch(epoch) },
                    pace = CONFIRM_TTS_PACE,
                )
                if (!overlayCtrl.isConfirmPending() || isCancelled()) {
                    return handleOverlayChoice(overlayCtrl, client, canRevise, epoch)
                }
                if (!spokenOk) {
                    RawLog.log("confirm", "speech_failed_manual_wait")
                    val choice = overlayCtrl.awaitConfirmChoice(isCancelled, timeoutMs = 30_000L)
                    RawLog.log("confirm", "end source=manual_no_speech choice=$choice")
                    return resolveChoice(choice, client, canRevise, epoch)
                }
                audioIO.playTone(AudioIO.Tone.LISTEN_START, this)
                btHeld = audioIO.holdBtMic(this, isCancelled)
                overlayCtrl.showStatus(MayaUiState.LISTENING, "Listening...", if (isWhatsAppSend) "Say send or cancel" else "Say allow or cancel")
                waitCancelOrAutoSend(overlayCtrl, client, apiKey, savedContacts, canRevise, epoch,
                    onBeforeRetrySpeak = {
                        if (btHeld) {
                            audioIO.releaseBtMic(this)
                            btHeld = false
                        }
                    },
                    onBeforeRetryListen = {
                        if (!btHeld) btHeld = audioIO.holdBtMic(this, isCancelled)
                    },
                ) {
                    if (btHeld) {
                        audioIO.releaseBtMic(this)
                        btHeld = false
                    }
                }
            } finally {
                if (btHeld) audioIO.releaseBtMic(this)
            }
        } else {
            audioIO.playTone(AudioIO.Tone.CONFIRM, this)
            if (wantsSpeech && apiKey.isNotEmpty() && !isCancelled()) {
                speechSeq.incrementAndGet()
                cancelSpeech()
                speakAsync(apiKey, spokenPrompt, pace = CONFIRM_TTS_PACE)
            }
            val choice = overlayCtrl.awaitConfirmChoice(isCancelled, timeoutMs = 30_000L)
            RawLog.log("confirm", "end source=tap_or_timeout choice=$choice stopped=${stopped.get()}")
            resolveChoice(choice, client, canRevise, epoch)
        }
    } finally {
        speechSeq.incrementAndGet()
        cancelSpeech()
        audioIO.stopPlayback()
        overlayCtrl.cancelConfirm()
    }
}

/** The card was answered by a tap while Maya spoke or listened. */
internal fun MayaService.handleOverlayChoice(overlayCtrl: OverlayController, client: SarvamClient, allowRevise: Boolean, epoch: Long): ConfirmOutcome {
    val choice = overlayCtrl.awaitConfirmChoice({ stopped.get() || !session.isCurrentEpoch(epoch) }, timeoutMs = 1L)
    return resolveChoice(choice, client, allowRevise, epoch)
}

/** A tap on Reply records the change the user wants; a bare "no" there still cancels. */
internal fun MayaService.resolveChoice(choice: ConfirmChoice, client: SarvamClient, allowRevise: Boolean, epoch: Long): ConfirmOutcome {
    return when (choice) {
        ConfirmChoice.ALLOW -> ConfirmOutcome.Approve
        ConfirmChoice.CANCEL -> ConfirmOutcome.Deny
        ConfirmChoice.REPLY -> {
            if (!allowRevise || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return ConfirmOutcome.Deny
            }
            overlay?.setMood(MascotMood.LISTENING)
            vibrateWake(durationMs = 20L, amplitude = 120)
            audioIO.playTone(AudioIO.Tone.LISTEN_START, this)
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

internal fun MayaService.waitCancelOrAutoSend(
    overlayCtrl: OverlayController,
    client: SarvamClient,
    apiKey: String,
    savedContacts: Set<String>,
    allowRevise: Boolean,
    epoch: Long,
    onBeforeRetrySpeak: () -> Unit = {},
    onBeforeRetryListen: () -> Unit = {},
    onMicDone: () -> Unit = {},
): ConfirmOutcome {
    val isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) }
    var audio: AudioIO.RecordResult.Audio? = null
    var lastResult: AudioIO.RecordResult = AudioIO.RecordResult.NoSpeech
    try {
        for (attempt in 1..2) {
            if (attempt == 2) {
                if (isCancelled() || !overlayCtrl.isConfirmPending()) break
                onBeforeRetrySpeak()
                speakBlocking(
                    apiKey = apiKey,
                    text = Phrases.YES_OR_NO,
                    fallbackTone = AudioIO.Tone.CONFIRM,
                    stopIf = { !overlayCtrl.isConfirmPending() || isCancelled() },
                    pace = CONFIRM_TTS_PACE,
                )
                if (isCancelled() || !overlayCtrl.isConfirmPending()) break
                audioIO.playTone(AudioIO.Tone.LISTEN_START, this)
                onBeforeRetryListen()
            }
            RawLog.log("confirm_mic", "start attempt=$attempt maxMs=5500 noSpeechMs=3500")
            val result = audioIO.recordWav(
                context = this,
                maxDurationMs = 5_500L,
                noSpeechTimeoutMs = 3_500L,
                silenceStopMs = SHORT_SILENCE_STOP_MS,
                isCancelled = { isCancelled() || !overlayCtrl.isConfirmPending() },
                onReady = { vibrateWake(durationMs = 20L, amplitude = 120) },
                onStats = { RawLog.log("confirm_mic_stats", it) },
                onStop = { reason -> signalMicStopped(reason) },
            )
            lastResult = result
            audio = result as? AudioIO.RecordResult.Audio
            val savedWav = audio?.wav?.let { RawLog.saveVoiceAudio("confirm", it) }
            RawLog.log("confirm_mic", "end attempt=$attempt bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} pending=${overlayCtrl.isConfirmPending()} wav=$savedWav")
            if (audio != null || result != AudioIO.RecordResult.NoSpeech || isCancelled() || !overlayCtrl.isConfirmPending()) break
        }
    } finally {
        onMicDone()
    }
    if (!overlayCtrl.isConfirmPending()) {
        val choice = overlayCtrl.awaitConfirmChoice(isCancelled, timeoutMs = 1L)
        RawLog.log("confirm", "end source=tap_during_mic choice=$choice")
        return resolveChoice(choice, client, allowRevise, epoch)
    }
    if (isCancelled()) {
        overlayCtrl.finishConfirmChoice(ConfirmChoice.CANCEL)
        RawLog.log("confirm", "end source=stopped choice=CANCEL")
        return ConfirmOutcome.Deny
    }
    val capturedAudio = audio
    if (capturedAudio == null) {
        val reason = when (lastResult) {
            AudioIO.RecordResult.NoSpeech -> "no_speech"
            AudioIO.RecordResult.Failed -> "mic_failed"
            AudioIO.RecordResult.Cancelled -> "cancelled"
            is AudioIO.RecordResult.Audio -> "empty"
        }
        RawLog.log("confirm", "mic_empty_manual_wait reason=$reason")
        val choice = overlayCtrl.awaitConfirmChoice(isCancelled, timeoutMs = 30_000L)
        RawLog.log("confirm", "end source=manual_after_$reason choice=$choice")
        return resolveChoice(choice, client, allowRevise, epoch)
    }
    val outcome = runCatching {
        val keyterms = (CONFIRM_KEYTERMS + savedContacts).distinctBy { it.lowercase() }.take(50)
        val raw = client.transcribe(capturedAudio.wav, mode = STT_MODE, keyterms = keyterms)
        val (parsed, translatedChars) = parseVoiceConfirmWithIndicGuard(client, raw, allowRevise)
        RawLog.log("confirm_stt", "raw=\"$raw\" translatedChars=$translatedChars outcome=$parsed")
        parsed
    }.onFailure { err ->
        RawLog.log("confirm_stt", "error type=${err.javaClass.simpleName}")
    }.getOrDefault(ConfirmOutcome.Deny)
    if (!overlayCtrl.isConfirmPending()) {
        return handleOverlayChoice(overlayCtrl, client, allowRevise, epoch)
    }
    if (isCancelled()) {
        overlayCtrl.finishConfirmChoice(ConfirmChoice.CANCEL)
        return ConfirmOutcome.Deny
    }
    overlayCtrl.finishConfirmChoice(if (outcome == ConfirmOutcome.Approve) ConfirmChoice.ALLOW else ConfirmChoice.CANCEL)
    RawLog.log("confirm", "end source=voice_confirm outcome=${outcome.javaClass.simpleName}")
    return outcome
}

/**
 * Reads a spoken send/cancel/change. Indic-script replies are judged on their English meaning,
 * so "வேண்டாம்" cancels, but a change keeps the user's own words.
 */
internal fun MayaService.parseVoiceConfirmWithIndicGuard(client: SarvamClient, raw: String, allowRevise: Boolean): Pair<ConfirmOutcome, Int> {
    if (!QuickIntents.needsIndicTranslation(raw)) return VoiceConfirm.parseConfirm(raw, allowRevise = allowRevise) to 0
    val translated = client.translate(raw, sourceLanguageCode = "auto", targetLanguageCode = "en-IN")
    RawLog.log("confirm_translate", "raw=\"$raw\" translated=\"$translated\"")
    val outcome = when (VoiceConfirm.parseConfirm(translated, allowRevise = allowRevise)) {
        ConfirmOutcome.Approve -> ConfirmOutcome.Approve
        ConfirmOutcome.Deny -> ConfirmOutcome.Deny
        is ConfirmOutcome.Revise -> ConfirmOutcome.Revise(raw.trim())
    }
    return outcome to translated.length
}

/** Speaks [spokenText], shows it on a card with a Reply button, and records the answer. */
internal fun MayaService.promptAndListenUser(
    overlayCtrl: OverlayController?,
    client: SarvamClient,
    apiKey: String,
    cardText: String,
    spokenText: String,
    savedContacts: Set<String>,
    epoch: Long,
    wantsSpeech: Boolean,
): String? {
    val isCancelled = { stopped.get() || !session.isCurrentEpoch(epoch) }
    if (isCancelled()) return null
    val canRecord = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    overlayCtrl?.startConfirmPrompt(
        message = cardText,
        spokenAnnouncement = spokenText,
        showAllowButton = false,
        showReplyButton = true,
        isStopped = isCancelled,
    )
    var btHeld = false
    try {
        if (wantsSpeech && apiKey.isNotEmpty() && !isCancelled()) {
            speakBlocking(
                apiKey = apiKey,
                text = spokenText,
                stopIf = { !session.isCurrentEpoch(epoch) || (overlayCtrl != null && !overlayCtrl.isConfirmPending()) },
                pace = CONFIRM_TTS_PACE,
            )
        }
        if (isCancelled()) return null
        if (!canRecord) {
            overlayCtrl?.awaitConfirmChoice(isCancelled, timeoutMs = 20_000L)
            return null
        }
        val choiceIfEarly = if (overlayCtrl != null && !overlayCtrl.isConfirmPending()) {
            overlayCtrl.awaitConfirmChoice(isCancelled, timeoutMs = 1L)
        } else {
            null
        }
        if (choiceIfEarly == ConfirmChoice.CANCEL) return null
        audioIO.playTone(AudioIO.Tone.LISTEN_START, this)
        btHeld = audioIO.holdBtMic(this, isCancelled)
        val transcript = captureAndTranscribe(
            client = client,
            savedContacts = savedContacts,
            maxDurationMs = 8_000L,
            noSpeechTimeoutMs = 5_500L,
            silenceStopMs = SHORT_SILENCE_STOP_MS,
            includeAppKeyterms = false,
            isCancelled = { isCancelled() || (overlayCtrl != null && overlayCtrl.wasCancelPressed()) },
            logPrefix = "ask",
        )
        if (overlayCtrl != null && overlayCtrl.wasCancelPressed()) return null
        return transcript?.takeIf { it.isNotBlank() }
    } finally {
        if (btHeld) audioIO.releaseBtMic(this)
        overlayCtrl?.cancelConfirm()
    }
}

/** One short recording, transcribed with the REST call: for answers inside a running task. */
internal fun MayaService.captureAndTranscribe(
    client: SarvamClient,
    savedContacts: Set<String>,
    maxDurationMs: Long,
    noSpeechTimeoutMs: Long,
    silenceStopMs: Long,
    includeAppKeyterms: Boolean,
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
        onStop = { reason -> signalMicStopped(reason) },
    )
    val audio = result as? AudioIO.RecordResult.Audio
    val savedWav = audio?.wav?.let { RawLog.saveVoiceAudio(logPrefix, it) }
    RawLog.log("${logPrefix}_mic", "end bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} wav=$savedWav")
    if (audio == null || isCancelled()) return null
    return runCatching {
        val keyterms = if (includeAppKeyterms) {
            buildSttKeyterms(savedContacts)
        } else {
            savedContacts.map { it.trim() }.filter { it.length in 2..64 }.distinctBy { it.lowercase() }.take(50)
        }
        val text = client.transcribe(audio.wav, mode = STT_MODE, keyterms = keyterms)
        RawLog.log("${logPrefix}_stt", "chars=${text.length} keyterms=${keyterms.size} text=\"$text\"")
        text.trim()
    }.onFailure { err ->
        RawLog.log("${logPrefix}_stt", "error type=${err.javaClass.simpleName}")
    }.getOrNull()
}

/**
 * Speaks [question] and listens for an explicit yes. Silence, "no" or anything unclear counts as
 * no: calls and messages only happen on a clear yes.
 */
internal fun MayaService.askYesNo(question: String, client: SarvamClient, apiKey: String, overlayCtrl: OverlayController?): Boolean {
    overlayCtrl?.setMood(MascotMood.CONFIRM)
    val canHoldBt = debugConfirm == null &&
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    for (attempt in 1..2) {
        if (attempt == 1) audioIO.playTone(AudioIO.Tone.CONFIRM, this)
        speakBlocking(apiKey, question, fallbackTone = AudioIO.Tone.CONFIRM, stopIf = { stopped.get() }, pace = CONFIRM_TTS_PACE)
        if (stopped.get()) return false
        if (attempt == 1) {
            debugConfirm?.let { answer ->
                RawLog.log("yesno", "debug answer=$answer")
                overlayCtrl?.setMood(MascotMood.THINKING)
                return answer
            }
        }
        val reply = listenForYesNo(client, apiKey, holdBt = canHoldBt)
        overlayCtrl?.setMood(MascotMood.THINKING)
        RawLog.log("yesno", "attempt=$attempt parsed=$reply")
        when (reply) {
            VoiceReply.ALLOW -> return true
            VoiceReply.DENY -> return false
            else -> if (stopped.get()) return false
        }
    }
    return false
}

/** One listening window for a yes/no answer; UNKNOWN when nothing clear was heard. */
internal fun MayaService.listenForYesNo(client: SarvamClient, apiKey: String, holdBt: Boolean = false): VoiceReply {
    val stream = StreamingStt(
        apiKey = apiKey,
        mode = STT_MODE,
        languageCode = "auto",
        keyterms = CONFIRM_KEYTERMS,
        onLog = { RawLog.log("yesno_stream", it) },
    ).also { it.start() }
    audioIO.playTone(AudioIO.Tone.LISTEN_START, this)
    val btHeld = if (holdBt) audioIO.holdBtMic(this) { stopped.get() } else false
    val rec = try {
        audioIO.recordWav(
            context = this,
            maxDurationMs = 6_000L,
            noSpeechTimeoutMs = 6_000L,
            isCancelled = { stopped.get() },
            onReady = { vibrateWake(durationMs = 20L, amplitude = 120) },
            onStats = { RawLog.log("yesno_mic", it) },
            onPcm = { stream.sendAudio(it) },
            onStop = { reason -> signalMicStopped(reason) },
            externalStop = { stream.hasFinal() },
            silenceStopMs = SHORT_SILENCE_STOP_MS,
        )
    } finally {
        if (btHeld) audioIO.releaseBtMic(this)
    }
    val streamed = stream.awaitFinal(timeoutMs = STREAM_FINAL_WAIT_MS)
    val recAudio = rec as? AudioIO.RecordResult.Audio
    val savedWav = recAudio?.wav?.let { RawLog.saveVoiceAudio("yesno", it) }
    val raw = streamed?.text ?: recAudio?.let { audio ->
        runCatching { client.transcribe(audio.wav, mode = STT_MODE, keyterms = CONFIRM_KEYTERMS) }.getOrNull()
    }
    RawLog.log("yesno_stt", "stream=${streamed != null} wav=$savedWav raw=\"${raw.orEmpty()}\"")
    if (raw.isNullOrBlank()) {
        RawLog.log("yesno", "no_reply")
        return VoiceReply.UNKNOWN
    }
    val direct = VoiceConfirm.parse(raw)
    // Tamil yes/no words are known as written. An answer in another Indian script is judged on
    // its English meaning, so "हाँ" or "হ্যাঁ" can confirm; a failed translation stays unclear.
    val script = ReplyLanguages.scriptLanguage(raw)
    if (direct != VoiceReply.UNKNOWN || script == null || script == ReplyLanguages.TAMIL) return direct
    val translated = runCatching { client.translate(raw, sourceLanguageCode = "auto", targetLanguageCode = "en-IN") }
        .onFailure { RawLog.log("yesno", "translate_error type=${it.javaClass.simpleName}") }
        .getOrDefault("")
    RawLog.log("yesno", "translated raw=\"$raw\" translated=\"$translated\"")
    return if (translated.isBlank()) VoiceReply.UNKNOWN else VoiceConfirm.parse(translated)
}
