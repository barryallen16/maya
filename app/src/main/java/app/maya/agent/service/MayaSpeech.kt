package app.maya.agent.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.widget.Toast
import app.maya.agent.MainActivity
import app.maya.agent.core.AppMatcher
import app.maya.agent.core.DirectCommands
import app.maya.agent.core.FollowUp
import app.maya.agent.core.Phrases
import app.maya.agent.core.ReplyLanguage
import app.maya.agent.core.ReplyLanguages
import app.maya.agent.core.Spoken
import app.maya.agent.core.SpokenPart
import app.maya.agent.core.VoiceConfirm
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.sarvam.SarvamException
import app.maya.agent.voice.AudioIO
import app.maya.agent.voice.StreamingStt
import app.maya.agent.voice.StreamingTts
import java.io.File
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicReference

/**
 * Synthesises the fixed phrases once, in the background, so even the first error or
 * acknowledgement plays from disk instead of waiting for the network. One request at a time,
 * and only for phrases not cached yet, to stay well inside the API rate limit.
 */
internal fun MayaService.precachePhrases() {
    val apiKey = readApiKey()
    if (apiKey.isEmpty()) return
    val langs = listOf(ReplyLanguages.TAMIL, ReplyLanguages.ENGLISH).distinct()
    val speakerChoice = resolveSpeakerChoice()
    val tasks = langs.flatMap { lang ->
        FIXED_PHRASES.map { (key, text) -> Triple(lang, key, Phrases.say(text, lang).plain()) }
    }.filter { (lang, key, text) ->
        val file = phraseCacheFile(key, text, 1.0, lang)
        !(file.exists() && file.length() > 44L)
    }
    if (tasks.isEmpty()) return
    Thread({
        val client = SarvamClient(apiKey = apiKey)
        var cached = 0
        for ((lang, key, text) in tasks) {
            val bytes = runCatching {
                if (speakerChoice.second == "custom") {
                    client.synthesizeClone(text, languageCode = lang.code, voiceId = speakerChoice.first)
                } else {
                    client.synthesize(text, languageCode = lang.code, speaker = speakerChoice.first)
                }
            }.getOrNull() ?: continue
            if (bytes.size > 44) {
                runCatching { phraseCacheFile(key, text, 1.0, lang).writeBytes(bytes) }.onSuccess { cached++ }
            }
            Thread.sleep(PRECACHE_GAP_MS)
        }
        RawLog.log("phrase_cache", "cached=$cached missing=${tasks.size} speaker=${speakerChoice.second}")
    }, "maya-phrase-cache").start()
}

internal fun MayaService.resolveSpeakerChoice(): Pair<String, String> {
    val customVoiceId = SecretStore.readVoiceId(this)
    if (customVoiceId.isNotEmpty()) return customVoiceId to "custom"
    val locked = ReplyLanguages.pinned(readReplyLanguagePref())?.speaker ?: ReplyLanguages.DEFAULT.speaker
    return locked to locked
}

internal fun MayaService.phraseCacheFile(key: String, clean: String, pace: Double, lang: ReplyLanguage): File {
    val (speaker, mode) = resolveSpeakerChoice()
    val cacheMode = if (mode == "custom") "clone_v2" else mode
    val phraseHash = Integer.toHexString("$clean|$pace|${lang.code}|$cacheMode|$speaker".hashCode())
    return File(cacheDir, "maya_cue_${key}_$phraseHash.wav")
}

/** The pinned language, else the last command's while the conversation lasts, else the default. */
internal fun MayaService.currentLanguage(): ReplyLanguage {
    ReplyLanguages.pinned(readReplyLanguagePref())?.let { return it }
    val last = lastLanguage
    return if (last != null && System.currentTimeMillis() - lastLanguageAtMs < SESSION_IDLE_MS) last else ReplyLanguages.DEFAULT
}

internal fun MayaService.readReplyLanguagePref(): String =
    getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        .getString(MainActivity.KEY_REPLY_LANGUAGE, ReplyLanguages.AUTO).orEmpty().ifBlank { ReplyLanguages.AUTO }

/** Decides the language of a new command and remembers it for the answers that follow. */
internal fun MayaService.startTurnLanguage(goal: String, sttLanguage: String?): ReplyLanguage {
    val last = lastLanguage?.takeIf { System.currentTimeMillis() - lastLanguageAtMs < SESSION_IDLE_MS }
    val lang = ReplyLanguages.resolve(readReplyLanguagePref(), goal, sttLanguage, last, ReplyLanguages.DEFAULT_AUTO_LANGUAGES)
    turnLanguage = lang
    lastLanguage = lang
    lastLanguageAtMs = System.currentTimeMillis()
    RawLog.log("lang", "reply=${lang.code} stt=${ReplyLanguages.byCode(sttLanguage)?.code ?: "none"}")
    return lang
}

/** [line] with each translated part taken from the cache only; null when one is missing. */
internal fun MayaService.renderCached(line: Spoken, lang: ReplyLanguage): String? {
    if (!line.needsTranslation) return line.plain()
    var missing = false
    val text = line.render { part -> phraseTranslations.get(part, lang).also { if (it == null) missing = true } }
    return if (missing) null else text
}

/**
 * [line] in [lang], translating Maya's own parts with Mayura when they are not cached yet. A
 * part that cannot be translated is spoken as written, so a network error never silences Maya.
 */
internal fun shouldSkipTranslation(part: SpokenPart.Translate, lang: ReplyLanguage): Boolean {
    if (part.source.equals(lang.code, ignoreCase = true)) return true
    if (part.source == ReplyLanguages.TAMIL.code && part.text.none { it in '\u0B80'..'\u0BFF' }) return true
    if (part.fixed) return false
    val isTamilSource = part.source == ReplyLanguages.TAMIL.code
    return PROPER_NOUN_WORD.findAll(part.text).any { match ->
        if (match.value in COMMON_CAPITALIZED_WORDS) return@any false
        if (isTamilSource) return@any true
        val before = part.text.substring(0, match.range.first).trimEnd()
        before.isNotEmpty() && !before.endsWith('.') && !before.endsWith('?') && !before.endsWith('!')
    }
}

private val PROPER_NOUN_WORD = Regex("""\b[A-Z][a-z]{2,}\b""")

private val COMMON_CAPITALIZED_WORDS = setOf(
    "Access", "Alarm", "Allow", "Android", "Answer", "Bluetooth", "Call", "Camera",
    "Cancel", "Chrome", "Decline", "End", "Error", "Full", "Google", "Internet",
    "Location", "Maps", "Maya", "Message", "Messages", "Mute", "Notification",
    "Okay", "Open", "Opened", "Password", "Pause", "Phone", "Play", "Please",
    "Reminder", "Reply", "Screen", "Send", "Sensitive", "Settings", "Showing",
    "Sorry", "Spotify", "Timer", "Today", "Torch", "Unmute", "Volume", "What",
    "Which", "Who", "Wifi", "Yes",
)

internal fun MayaService.renderLine(line: Spoken, lang: ReplyLanguage, client: SarvamClient): String {
    if (!line.needsTranslation) return line.plain()
    return line.render { part ->
        if (shouldSkipTranslation(part, lang)) return@render part.text
        phraseTranslations.get(part, lang) ?: run {
            val start = System.currentTimeMillis()
            runCatching {
                client.translate(part.text, sourceLanguageCode = part.source, targetLanguageCode = lang.code, mode = PHRASE_TRANSLATE_MODE)
            }.onSuccess {
                RawLog.log("translate", "ok kind=phrase ms=${System.currentTimeMillis() - start} inChars=${part.text.length} outChars=${it.length} lang=${lang.code}")
                phraseTranslations.put(part, lang, it, persist = part.fixed)
            }.onFailure { err ->
                RawLog.log("translate", "error kind=phrase type=${err.javaClass.simpleName} lang=${lang.code}")
            }.getOrNull()
        }
    }
}

/** Stops any speech still being fetched or played, whichever path it took. */
internal fun MayaService.cancelSpeech() {
    activeSpeechClient?.cancel()
    activeStreamTts?.stop()
}

/** The wake cue's audio file for [text] in [lang]'s voice. */
internal fun MayaService.wakeCueFile(text: String, lang: ReplyLanguage): File =
    phraseCacheFile(WAKE_CUE_KEY, text, CONFIRM_TTS_PACE, lang)

internal fun MayaService.precacheWakeCue(lang: ReplyLanguage = currentLanguage()) {
    val apiKey = readApiKey()
    if (apiKey.isEmpty()) return
    val line = Phrases.say(WAKE_CUE_TEXT, lang)
    renderCached(line, lang)?.let { text ->
        val file = wakeCueFile(text, lang)
        if (file.exists() && file.length() > 44L) return
    }
    Thread({
        runCatching {
            val client = SarvamClient(apiKey = apiKey)
            val text = renderLine(line, lang, client)
            val cacheFile = wakeCueFile(text, lang)
            if (cacheFile.exists() && cacheFile.length() > 44L) return@runCatching
            val (speaker, _) = resolveSpeakerChoice()
            val bytes = if (SecretStore.hasVoiceId(this)) {
                client.synthesizeClone(text, languageCode = lang.code, voiceId = speaker)
            } else {
                client.synthesize(text, languageCode = lang.code, speaker = speaker, pace = CONFIRM_TTS_PACE)
            }
            if (bytes.isNotEmpty()) {
                cacheFile.writeBytes(bytes)
                RawLog.log("wake_cue", "cached=true bytes=${bytes.size}")
            }
        }
    }, "maya-wake-cue-cache").start()
}

/** Records one spoken command and runs it. */
internal fun MayaService.startListening() {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        audioIO.playTone(AudioIO.Tone.ERROR, this)
        Toast.makeText(this, "Grant mic permission in Maya", Toast.LENGTH_SHORT).show()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    }
    val apiKey = readApiKey()
    if (apiKey.isEmpty()) {
        Toast.makeText(this, "Save Sarvam API key in Maya", Toast.LENGTH_SHORT).show()
        Thread({
            speakBlocking("", "Maya-ல Sarvam key save பண்ணுங்க.", cacheKey = "missing_key", fallbackTone = AudioIO.Tone.ERROR)
        }, "maya-tts-err").start()
        return
    }
    if (!recording.compareAndSet(false, true)) return
    // Until the command is heard, Maya speaks in the conversation's language.
    turnLanguage = currentLanguage()
    // The user is about to speak for a second or more: open the API connection now so the
    // planner and the spoken reply do not pay for DNS, TCP and TLS after they stop.
    SarvamClient.prewarm()
    startMicForeground()
    wakeDetector?.pause()
    // A new turn: anything still running for the previous one gives up.
    session.bumpEpoch()
    stopped.set(false)
    resetModelTrace()
    speechSeq.incrementAndGet()
    cancelSpeech()
    audioIO.stopPlayback()
    overlay?.setMood(MascotMood.LISTENING)
    overlay?.showStatus(MayaUiState.LISTENING, "Listening...", "Tap pill to cancel")
    acquireListenFocus()
    activateInterruptSession()
    vibrateWake(durationMs = 55L)

    Thread({
        // Stream audio to Sarvam's realtime STT while the user speaks, so the transcript is
        // ready about when they stop. The REST upload below is the fallback. The socket opens
        // during the wake cue, so it is ready when recording starts.
        val sttKeytermsRef = AtomicReference<List<String>>(STT_KEYTERMS)
        val keytermsThread = Thread({
            sttKeytermsRef.set(buildSttKeyterms(readTrustedContacts()))
        }, "maya-keyterms").apply { start() }
        // The latest partial sentence: a pause right after "Vikram-kku message pannu" comes
        // before the server's final, so the unfinished-sentence wait must look at partials too.
        val latestPartial = AtomicReference("")
        val stream = StreamingStt(
            apiKey = apiKey,
            mode = STT_MODE,
            languageCode = "auto",
            keyterms = sttKeytermsRef.get(),
            onPartial = {
                latestPartial.set(it)
                if (it.isNotBlank()) {
                    overlay?.showStatus(MayaUiState.LISTENING, "Listening...", it.takeLast(60))
                }
            },
            onLog = { RawLog.log("stt_stream", it) },
        )
        activeStreamStt = stream
        var stopCued = false
        var handedOff = false
        var btHeld = false
        fun releaseBtIfHeld() {
            if (btHeld) {
                btHeld = false
                audioIO.releaseBtMic(this)
            }
        }
        try {
            playWakeCue()
            btHeld = audioIO.holdBtMic(this) { stopped.get() }
            stream.start()
            val pauseThread = Thread({
                wakeDetector?.pauseAndWait(timeoutMs = 1_500L, isCancelled = { stopped.get() })
            }, "maya-wake-pause").apply { start() }
            pauseThread.join(1_500L)
            keytermsThread.join(400L)
            val sttKeyterms = sttKeytermsRef.get()
            if (stopped.get()) {
                recording.set(false)
                resumeWakeWordIfIdle()
                return@Thread
            }
            RawLog.log("mic", "start maxMs=15000 keyterms=${sttKeyterms.size}")
            val micStartMs = System.currentTimeMillis()
            val result = audioIO.recordWav(
                context = this,
                maxDurationMs = 15_000L,
                silenceStopMs = LOCAL_SILENCE_STOP_MS,
                isCancelled = { stopped.get() },
                onReady = { vibrateWake(durationMs = 20L, amplitude = 120) },
                onStats = { RawLog.log("mic_stats", it) },
                onPcm = { stream.sendAudio(it) },
                onStop = { reason ->
                    stopCued = true
                    lastMicEndedAtMs = System.currentTimeMillis()
                    signalMicStopped(reason)
                },
                // Stop as soon as the server has the whole command, but not on a pause mid-command.
                externalStop = {
                    stream.hasFinal() && stream.currentText().isNotBlank() &&
                        !DirectCommands.looksUnfinished(stream.currentText())
                },
                silenceStopProvider = {
                    // Once every sentence is final the last partial is stale; before that it is the
                    // sentence still being spoken.
                    val heard = if (stream.hasFinal()) stream.currentText() else "${stream.currentText()} ${latestPartial.get()}".trim()
                    if (heard.isNotEmpty() && DirectCommands.looksUnfinished(heard)) UNFINISHED_SILENCE_STOP_MS
                    else LOCAL_SILENCE_STOP_MS
                },
            )
            val audio = result as? AudioIO.RecordResult.Audio
            releaseBtIfHeld()
            val savedWav = audio?.wav?.let { RawLog.saveVoiceAudio("cmd", it) }
            val micMs = System.currentTimeMillis() - micStartMs
            RawLog.log("mic", "end ms=$micMs bytes=${audio?.wav?.size ?: 0} result=${result.javaClass.simpleName} stopped=${stopped.get()} wav=$savedWav")
            val heardSomething = audio != null || stream.hasFinal()
            if (heardSomething && !stopped.get()) transcribing.set(true)
            recording.set(false)
            if (stopped.get()) {
                transcribing.set(false)
                resumeWakeWordIfIdle()
                return@Thread
            }
            if (!heardSomething) {
                transcribing.set(false)
                if (!stopCued) signalMicStopped("no_speech")
                overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_000L)
                overlay?.showStatus(MayaUiState.ERROR, "No audio heard", "", autoHideMs = 2_000L)
                speakBlocking(apiKey, "கேக்கல, திரும்ப சொல்லுங்க.", cacheKey = "no_audio", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            }
            if (!stopCued) signalMicStopped("speech_end")
            overlay?.setMood(MascotMood.THINKING)
            overlay?.showStatus(MayaUiState.THINKING, "Thinking...")
            val sttStartMs = System.currentTimeMillis()
            val streamed = stream.awaitFinal(timeoutMs = STREAM_FINAL_WAIT_MS)
            val streamTruncated = streamed != null && audio != null && StreamingStt.looksTruncated(audio.wav.size, streamed.text)
            RawLog.log("stt_stream", "result waitMs=${System.currentTimeMillis() - sttStartMs} ok=${streamed != null} truncated=$streamTruncated lang=${streamed?.language} text=\"${streamed?.text.orEmpty()}\" partial=\"${latestPartial.get()}\"")
            val sttClient = SarvamClient(apiKey = apiKey, isCancelled = { stopped.get() })
            activeClient = sttClient
            var usedStream = streamed != null && !streamTruncated
            val transcript = if (streamed != null && !streamTruncated) streamed.text else try {
                val wav = audio?.wav ?: throw SarvamException(204, "no audio")
                val rest = sttClient.transcribe(wav, mode = STT_MODE, keyterms = sttKeyterms)
                if (streamTruncated && rest.length < streamed!!.text.length) {
                    usedStream = true
                    streamed.text
                } else {
                    rest
                }
            } catch (e: SarvamException) {
                if (streamTruncated && e.statusCode != 499 && !stopped.get()) {
                    usedStream = true
                    RawLog.log("stt", "rest_retry_failed status=${e.statusCode} keep_stream=true")
                    streamed.text
                } else {
                    transcribing.set(false)
                    if (e.statusCode == 499 || stopped.get()) {
                        RawLog.log("stt", "cancelled status=${e.statusCode}")
                        resumeWakeWordIfIdle()
                        return@Thread
                    }
                    RawLog.log("stt", "error status=${e.statusCode}")
                    overlay?.setMood(MascotMood.ERROR, autoResetMs = 2_500L)
                    mainHandler.post { Toast.makeText(this, "STT error ${e.statusCode}", Toast.LENGTH_SHORT).show() }
                    speakBlocking(apiKey, "Voice error வந்துச்சு.", cacheKey = "stt_err", fallbackTone = AudioIO.Tone.ERROR)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
            } catch (e: Exception) {
                if (streamTruncated && !stopped.get()) {
                    usedStream = true
                    RawLog.log("stt", "rest_retry_failed type=${e.javaClass.simpleName} keep_stream=true")
                    streamed.text
                } else {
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
                    speakBlocking(errKey, "Internet இல்ல, இல்ல mic error.", cacheKey = "offline_mic", fallbackTone = AudioIO.Tone.ERROR)
                    resumeWakeWordIfIdle()
                    return@Thread
                }
            } finally {
                if (activeClient === sttClient) activeClient = null
            }
            val sttMs = System.currentTimeMillis() - sttStartMs
            pushModelTrace(if (usedStream) "saaras:v4-stream ${sttMs}ms" else "saaras:v4 ${sttMs}ms")
            RawLog.log("stt", "ok mode=$STT_MODE stream=$usedStream keyterms=${sttKeyterms.size} ms=$sttMs chars=${transcript.length} lang=${if (usedStream) streamed?.language else (sttClient.lastLanguageCode ?: streamed?.language)} text=\"$transcript\"")
            if (stopped.get()) {
                transcribing.set(false)
                resumeWakeWordIfIdle()
                return@Thread
            }
            val detectedSttLang = streamed?.language ?: sttClient.lastLanguageCode
            if (readReplyLanguagePref().equals(ReplyLanguages.AUTO, ignoreCase = true) &&
                ReplyLanguages.isUnexpectedAutoLanguage(transcript, detectedSttLang, ReplyLanguages.DEFAULT_AUTO_LANGUAGES)
            ) {
                transcribing.set(false)
                RawLog.log("stt", "rejected reason=unexpected_lang lang=$detectedSttLang text=\"$transcript\"")
                overlay?.setMood(MascotMood.CONFUSED, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "Could not understand language", Toast.LENGTH_SHORT).show() }
                speakBlocking(apiKey, "புரியல, திரும்ப சொல்லுங்க.", cacheKey = "no_hear", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            }
            // An answer to Maya's own question can be one short word ("yes", "Akka").
            val answeringQuestion = flowPending() && transcript.any { it.isLetter() }
            if (!answeringQuestion && !AppMatcher.isUsableCommand(transcript)) {
                transcribing.set(false)
                RawLog.log("stt", "rejected chars=${transcript.length} text=\"$transcript\"")
                overlay?.setMood(MascotMood.CONFUSED, autoResetMs = 2_000L)
                mainHandler.post { Toast.makeText(this, "Could not hear command", Toast.LENGTH_SHORT).show() }
                speakBlocking(apiKey, "புரியல, திரும்ப சொல்லுங்க.", cacheKey = "no_hear", fallbackTone = AudioIO.Tone.ERROR)
                resumeWakeWordIfIdle()
                return@Thread
            }
            Log.d(TAG, "stt_ok chars=${transcript.length} text=\"$transcript\"")
            mainHandler.post {
                if (stopped.get()) {
                    transcribing.set(false)
                    resumeWakeWordIfIdle()
                    return@post
                }
                overlay?.showStatus(MayaUiState.THINKING, "Thinking...", transcript.take(60))
                runTask(transcript, speakOutcome = true, sttLanguage = streamed?.language ?: sttClient.lastLanguageCode, heard = true)
                transcribing.set(false)
            }
            handedOff = true
        } finally {
            releaseBtIfHeld()
            if (!handedOff) releaseInterruptSession()
            stream.close()
            if (activeStreamStt === stream) activeStreamStt = null
        }
    }, "maya-voice-in").start()
}

/**
 * After a finished task, listens up to [FOLLOW_UP_WINDOW_MS] for the next command, with no
 * wake word. Audio goes to Sarvam only after the phone's own VAD heard speech, so a silent
 * window costs nothing. [depth] counts the windows before this one in a row.
 */
internal fun MayaService.openFollowUpWindow(depth: Int) {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        resumeWakeWordIfIdle()
        return
    }
    val apiKey = readApiKey()
    if (apiKey.isEmpty() || !recording.compareAndSet(false, true)) {
        resumeWakeWordIfIdle()
        return
    }
    followUpCancelled.set(false)
    followUpOpen.set(true)
    turnLanguage = currentLanguage()
    startMicForeground()
    wakeDetector?.pause()
    overlay?.setMood(MascotMood.LISTENING)
    overlay?.showStatus(MayaUiState.LISTENING, "Listening...", "Speak next command")
    activateInterruptSession()
    val isCancelled = { stopped.get() || followUpCancelled.get() }
    val client = SarvamClient(apiKey = apiKey, isCancelled = isCancelled)
    followUpClient = client
    Thread({
        var heard: String? = null
        var command: String? = null
        try {
            wakeDetector?.pauseAndWait(timeoutMs = 1_500L, isCancelled = isCancelled)
            if (!isCancelled()) audioIO.playTone(AudioIO.Tone.WAKE_CHIME, this)
            RawLog.log("followup", "open depth=$depth")
            activeClient = client
            heard = captureAndTranscribe(
                client = client,
                savedContacts = readTrustedContacts(),
                maxDurationMs = 10_000L,
                noSpeechTimeoutMs = FOLLOW_UP_WINDOW_MS,
                silenceStopMs = LOCAL_SILENCE_STOP_MS,
                includeAppKeyterms = true,
                isCancelled = isCancelled,
                logPrefix = "followup",
            )
            command = heard?.takeIf { !isCancelled() && FollowUp.isCommand(it) }
        } finally {
            if (activeClient === client) activeClient = null
            if (followUpClient === client) followUpClient = null
            // A heard command keeps Maya busy until it runs, so a tap in between cannot start a second turn.
            if (command != null) transcribing.set(true)
            followUpOpen.set(false)
            recording.set(false)
        }
        if (command == null) {
            // Silence, a stray yes/no, a cancel word, background talk, or a newer command.
            RawLog.log("followup", "closed heard=${heard != null} preempted=${followUpCancelled.get()}")
            if (!running.get() && !followUpCancelled.get()) overlay?.setMood(MascotMood.IDLE)
            resumeWakeWordIfIdle()
            return@Thread
        }
        RawLog.log("followup", "command chars=${command.length} text=\"$command\"")
        val heardLanguage = client.lastLanguageCode
        mainHandler.post {
            transcribing.set(false)
            val started = !stopped.get() &&
                runTask(command, speakOutcome = true, sttLanguage = heardLanguage, heard = true, followUpDepth = depth + 1)
            if (!started) resumeWakeWordIfIdle()
        }
    }, "maya-follow-up").start()
}

/** Closes the follow-up window if it is open; true when it was. */
internal fun MayaService.cancelFollowUp(): Boolean {
    if (!followUpOpen.get()) return false
    followUpCancelled.set(true)
    // A transcription already on the way is cut off too, not waited for.
    followUpClient?.cancel()
    RawLog.log("followup", "preempt")
    return true
}

/**
 * Runs [action] on the main thread once nothing is recording, transcribing or running. A stop
 * in the meantime cancels it.
 */
internal fun MayaService.whenIdle(attempt: Int = 0, stopsAtStart: Long = stopCount.get(), action: () -> Unit) {
    if (stopCount.get() != stopsAtStart) return
    if (!recording.get() && !transcribing.get() && !running.get()) {
        action()
        return
    }
    if (attempt >= IDLE_WAIT_TRIES) {
        RawLog.log("followup", "preempt_timeout")
        if (!running.get()) overlay?.setMood(MascotMood.IDLE)
        return
    }
    mainHandler.postDelayed({ whenIdle(attempt + 1, stopsAtStart, action) }, IDLE_WAIT_STEP_MS)
}

internal fun MayaService.playWakeCue() {
    val expectedSeq = speechSeq.incrementAndGet()
    val start = System.currentTimeMillis()
    val useVoiceCue = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(MainActivity.KEY_VOICE_WAKE_CUE, false)
    if (!useVoiceCue) {
        if (!isSpeechAborted(expectedSeq) { false }) {
            audioIO.playTone(AudioIO.Tone.WAKE_CHIME, this)
        }
        RawLog.log("wake_cue", "chime=true ms=${System.currentTimeMillis() - start}")
        return
    }
    val lang = currentLanguage()
    val cacheFile = renderCached(Phrases.say(WAKE_CUE_TEXT, lang), lang)?.let { wakeCueFile(it, lang) }
    val bytes = if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 44L) {
        runCatching { cacheFile.readBytes() }.getOrNull()
    } else {
        precacheWakeCue(lang)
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
        audioIO.playTone(AudioIO.Tone.LISTEN_START, this)
    }
    RawLog.log("wake_cue", "voice=$playedVoice ms=${System.currentTimeMillis() - start}")
}

@Suppress("DEPRECATION")
internal fun MayaService.vibratePattern(timings: LongArray) {
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vibrator.hasVibrator()) return
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
    }
}

/** Immediate eyes-free feedback when the microphone stops capturing. */
internal fun MayaService.signalMicStopped(reason: String) {
    when (reason) {
        "no_speech", "failed" -> {
            vibratePattern(longArrayOf(0L, 25L, 45L, 25L))
            audioIO.playTone(AudioIO.Tone.ERROR, this)
        }
        "cancelled" -> vibrateWake(durationMs = 20L, amplitude = 100)
        else -> {
            vibrateWake(durationMs = 35L, amplitude = 160)
            audioIO.playTone(AudioIO.Tone.LISTEN_END, this)
        }
    }
}

/** Trims spoken TTS text at a sentence or word boundary so words are never chopped in half. */
internal fun trimForSpeech(text: String, maxChars: Int = 420): String {
    val clean = text.trim()
    if (clean.length <= maxChars) return clean
    val window = clean.substring(0, maxChars)
    val sentenceEnd = maxOf(window.lastIndexOf('.'), window.lastIndexOf('?'), window.lastIndexOf('!'), window.lastIndexOf('।'))
    if (sentenceEnd >= maxChars / 2) return window.substring(0, sentenceEnd + 1).trim()
    val wordEnd = window.lastIndexOf(' ')
    return if (wordEnd > 0) window.substring(0, wordEnd).trim() else window.trim()
}

@Suppress("DEPRECATION")
internal fun MayaService.vibrateWake(durationMs: Long, amplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE) {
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

internal fun MayaService.formatMessagePreviewSpeech(prompt: String, allowRevise: Boolean): String {
    val lines = prompt.lineSequence().toList()
    val header = lines.getOrNull(0).orEmpty().replace(Regex("^\\[[^\\]]+\\]\\s*"), "")
    val recipient = Regex("Send to\\s+(.+?):?$").find(header)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    val body = lines.getOrNull(1).orEmpty().replace("\"", "").trim()
    val hasRecipient = recipient.isNotEmpty() && !recipient.equals("chat", ignoreCase = true)
    val hasBody = body.isNotEmpty() && !body.equals("this message", ignoreCase = true)
    val sep = if (body.endsWith(".") || body.endsWith("!") || body.endsWith("?")) " " else ". "
    val choices = if (allowRevise) "Send, cancel, or change?" else "Send இல்ல cancel?"
    return when {
        hasRecipient && hasBody -> "$recipient-க்கு: $body$sep$choices"
        hasRecipient -> "$recipient-க்கு send?"
        hasBody -> "$body$sep$choices"
        else -> choices
    }
}

internal fun MayaService.formatConfirmForSpeech(prompt: String): String =
    VoiceConfirm.formatSpeech(prompt)

internal fun MayaService.isSpeechAborted(expectedSeq: Long?, stopIf: () -> Boolean): Boolean {
    if (stopped.get() || stopIf()) return true
    return expectedSeq != null && speechSeq.get() != expectedSeq
}

internal fun MayaService.speakAsync(apiKey: String, text: String, cacheKey: String? = null, pace: Double = 1.0) {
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

/**
 * Speaks [text] and waits until it has been said. Maya's lines are written in Tamil at the call
 * sites and spoken in the turn's language; [localize] is false for text that must be read
 * exactly as it is, such as a message someone sent.
 */
internal fun MayaService.speakBlocking(
    apiKey: String,
    text: String,
    cacheKey: String? = null,
    fallbackTone: AudioIO.Tone? = null,
    stopIf: () -> Boolean = { false },
    pace: Double = 1.0,
    localize: Boolean = true,
): Boolean {
    val expectedSeq = speechSeq.incrementAndGet()
    cancelSpeech()
    return speakPhrase(
        apiKey = apiKey,
        text = text,
        cacheKey = cacheKey,
        waitForCompletion = true,
        fallbackTone = fallbackTone,
        expectedSeq = expectedSeq,
        stopIf = stopIf,
        pace = pace,
        localize = localize,
    )
}

internal fun MayaService.speakPhrase(
    apiKey: String,
    text: String,
    cacheKey: String?,
    waitForCompletion: Boolean,
    fallbackTone: AudioIO.Tone?,
    expectedSeq: Long?,
    stopIf: () -> Boolean,
    pace: Double = 1.0,
    localize: Boolean = true,
): Boolean {
    val lang = turnLanguage
    val line = if (localize) Phrases.say(text, lang) else Spoken(text)
    val rendered = when {
        !line.needsTranslation -> line.plain()
        apiKey.isEmpty() -> renderCached(line, lang) ?: line.plain()
        else -> renderLine(line, lang, SarvamClient(apiKey = apiKey, isCancelled = { isSpeechAborted(expectedSeq, stopIf) }))
    }
    val clean = trimForSpeech(rendered)
    if (clean.isEmpty() || isSpeechAborted(expectedSeq, stopIf)) return false
    val (speaker, speakerTag) = resolveSpeakerChoice()
    val fallbackSpeaker = ReplyLanguages.pinned(readReplyLanguagePref())?.speaker ?: ReplyLanguages.DEFAULT.speaker
    val effectiveCacheKey = cacheKey ?: FIXED_PHRASES_BY_TEXT[clean]
    val cacheFile = effectiveCacheKey?.let { key -> phraseCacheFile(key, clean, pace, lang) }
    var bytes: ByteArray? = if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 44L) {
        runCatching { cacheFile.readBytes() }.getOrNull()
    } else {
        null
    }
    val cacheHit = bytes != null
    val btOut = AudioIO.isBtOutputActive(this)
    val preRollMs = if (btOut) StreamingTts.BT_PRE_ROLL_MS else 0
    if (btOut && System.currentTimeMillis() - lastMicEndedAtMs < 350L) {
        val wait = 350L - (System.currentTimeMillis() - lastMicEndedAtMs)
        if (wait > 0L) runCatching { Thread.sleep(wait) }
    }
    var shownSpeaking = false
    fun showSpeakingOverlay() {
        if (waitForCompletion) {
            shownSpeaking = true
            overlay?.showStatus(MayaUiState.SPEAKING, "Speaking · Tap to stop", clean.take(60))
            activateInterruptSession()
        }
    }
    if (cacheHit) showSpeakingOverlay()
    val isCustomVoice = speakerTag == "custom"
    RawLog.log("tts_req", "chars=${clean.length} cacheKey=$effectiveCacheKey cacheHit=$cacheHit wait=$waitForCompletion lang=${lang.code} speaker=$speakerTag pace=$pace btOut=$btOut preRollMs=$preRollMs text=\"$clean\"")
    val focusReq = AudioIO.requestSpeechFocus(this, exclusive = waitForCompletion)
    var focusTransferredToAsync = false
    try {
        var usedFallbackSpeaker = false
        if (bytes == null && apiKey.isNotEmpty() && !isSpeechAborted(expectedSeq, stopIf)) {
            val tts = StreamingTts(apiKey = apiKey, onLog = { RawLog.log("tts_stream", it) })
            activeStreamTts = tts
            val streamed = try {
                val firstTry = tts.speak(
                    clean,
                    languageCode = lang.code,
                    speaker = speaker,
                    pace = pace,
                    btPreRollMs = preRollMs,
                    useCloneEndpoint = isCustomVoice,
                    isCancelled = { isSpeechAborted(expectedSeq, stopIf) },
                    beforeFirstAudio = {
                        audioIO.stopPlayback()
                        showSpeakingOverlay()
                    },
                )
                if (firstTry.pcm == null && !firstTry.startedAudio && isCustomVoice && !isSpeechAborted(expectedSeq, stopIf)) {
                    usedFallbackSpeaker = true
                    RawLog.log("tts_stream", "retry=default_speaker lang=${lang.code}")
                    tts.speak(
                        clean,
                        languageCode = lang.code,
                        speaker = fallbackSpeaker,
                        pace = pace,
                        btPreRollMs = preRollMs,
                        useCloneEndpoint = false,
                        isCancelled = { isSpeechAborted(expectedSeq, stopIf) },
                        beforeFirstAudio = {
                            audioIO.stopPlayback()
                            showSpeakingOverlay()
                        },
                    )
                } else {
                    firstTry
                }
            } catch (err: Exception) {
                RawLog.log("tts_stream", "error type=${err.javaClass.simpleName}")
                null
            } finally {
                if (activeStreamTts === tts) activeStreamTts = null
            }
            val pcm = streamed?.pcm
            if (pcm != null && pcm.isNotEmpty()) {
                val label = if (isCustomVoice && !usedFallbackSpeaker) "clone" else "bulbul:v4"
                pushModelTrace("$label stream ${streamed.firstAudioMs}ms")
                if (cacheFile != null && !usedFallbackSpeaker) runCatching { cacheFile.writeBytes(AudioIO.wrapWav(pcm, streamed.sampleRate, 1, 16)) }
                RawLog.log("tts_play", "ok=true stream=true firstMs=${streamed.firstAudioMs} bytes=${pcm.size} chars=${clean.length} btOut=$btOut focus=${focusReq != null} mode=$label")
                return true
            }
            if (isSpeechAborted(expectedSeq, stopIf)) {
                RawLog.log("tts_play", "aborted stream=true started=${streamed?.startedAudio} chars=${clean.length}")
                return false
            }
            val ttsClient = SarvamClient(apiKey = apiKey, isCancelled = { isSpeechAborted(expectedSeq, stopIf) })
            activeSpeechClient = ttsClient
            val ttsStart = System.currentTimeMillis()
            bytes = try {
                if (isCustomVoice) {
                    try {
                        usedFallbackSpeaker = false
                        ttsClient.synthesizeClone(clean, languageCode = lang.code, voiceId = speaker)
                    } catch (err: Exception) {
                        if (isSpeechAborted(expectedSeq, stopIf)) throw err
                        usedFallbackSpeaker = true
                        RawLog.log("tts_err", "clone_failed type=${err.javaClass.simpleName} retry=default_speaker lang=${lang.code}")
                        ttsClient.synthesize(clean, languageCode = lang.code, speaker = fallbackSpeaker, pace = pace)
                    }
                } else {
                    try {
                        ttsClient.synthesize(clean, languageCode = lang.code, speaker = speaker, pace = pace)
                    } catch (err: SarvamException) {
                        if (err.statusCode != 400 || speaker == SarvamClient.DEFAULT_SPEAKER || isSpeechAborted(expectedSeq, stopIf)) throw err
                        usedFallbackSpeaker = true
                        RawLog.log("tts_err", "status=400 retry=default_speaker lang=${lang.code}")
                        ttsClient.synthesize(clean, languageCode = lang.code, speaker = fallbackSpeaker, pace = pace)
                    }
                }
            } catch (err: Exception) {
                if (!isSpeechAborted(expectedSeq, stopIf)) {
                    RawLog.log("tts_err", "type=${err.javaClass.simpleName}")
                }
                null
            } finally {
                if (activeSpeechClient === ttsClient) activeSpeechClient = null
            }
            val ttsMs = System.currentTimeMillis() - ttsStart
            val label = if (isCustomVoice && !usedFallbackSpeaker) "clone" else "bulbul:v4"
            if (bytes != null && bytes.isNotEmpty()) pushModelTrace("$label ${ttsMs}ms")
            RawLog.log("tts_synth", "ms=$ttsMs bytes=${bytes?.size ?: 0} chars=${clean.length} mode=$label")
            if (bytes != null && bytes.isNotEmpty() && cacheFile != null && !usedFallbackSpeaker) {
                runCatching { cacheFile.writeBytes(bytes) }
            }
        } else if (cacheHit) {
            pushModelTrace(if (isCustomVoice) "clone cached" else "bulbul:v4 cached")
        }
        if (isSpeechAborted(expectedSeq, stopIf)) {
            RawLog.log("tts_play", "aborted chars=${clean.length}")
            return false
        }
        if (bytes == null || bytes.isEmpty()) {
            RawLog.log("tts_play", "fallbackTone=$fallbackTone chars=${clean.length}")
            if (fallbackTone != null) audioIO.playTone(fallbackTone, this)
            return false
        }
        val playStart = System.currentTimeMillis()
        showSpeakingOverlay()
        val releaseFocusLater = if (!waitForCompletion && focusReq != null) {
            focusTransferredToAsync = true
            { AudioIO.abandonSpeechFocus(this, focusReq) }
        } else {
            null
        }
        val played = audioIO.playAudio(
            context = this,
            audioBytes = bytes,
            waitForCompletion = waitForCompletion,
            isCancelled = { isSpeechAborted(expectedSeq, stopIf) },
            onComplete = releaseFocusLater,
        )
        RawLog.log("tts_play", "ok=$played ms=${System.currentTimeMillis() - playStart} wait=$waitForCompletion bytes=${bytes.size} chars=${clean.length} btOut=$btOut focus=${focusReq != null}")
        if (!played && !isSpeechAborted(expectedSeq, stopIf) && fallbackTone != null) {
            audioIO.playTone(fallbackTone, this)
        }
        return played
    } finally {
        if (shownSpeaking && !isSpeechAborted(expectedSeq, stopIf)) {
            overlay?.clearModelTrace()
        }
        if (!focusTransferredToAsync) AudioIO.abandonSpeechFocus(this, focusReq)
    }
}

/** Waits briefly for any app to start playing audio. */
internal fun MayaService.waitForPlayback(timeoutMs: Long = PLAYBACK_CHECK_MS): Boolean {
    val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline && !stopped.get()) {
        if (am.isMusicActive) return true
        Thread.sleep(250L)
    }
    return am.isMusicActive
}
