package app.maya.agent.voice

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

class AudioIO {
    enum class Tone {
        WAKE_CHIME,
        LISTEN_START,
        LISTEN_END,
        CONFIRM,
        ERROR,
    }

    sealed class RecordResult {
        class Audio(val wav: ByteArray) : RecordResult()
        object NoSpeech : RecordResult()
        object Failed : RecordResult()
        object Cancelled : RecordResult()
    }

    /**
     * Audio that stands in for the microphone, for tests: PCM16 mono 16 kHz, delivered at the pace a
     * microphone would deliver it.
     */
    interface PcmInput {
        /** Blocks like [AudioRecord.read] until [size] bytes are ready; returns the count, or -1 on failure. */
        fun read(buffer: ByteArray, size: Int): Int

        fun close() {}
    }

    private val stopFlag = AtomicBoolean(false)
    private val btLock = Object()
    private var btHoldCount = 0
    private var btHoldFailed = false
    private var btActive = false
    private var btConnecting = false
    private var btClaimedByRecord = false
    private var btTeardownCount = 0
    private var btWarmUntilMs = 0L
    private var btWarmReleaseGen = 0L
    private var btAudioManager: AudioManager? = null
    private var btDevice: AudioDeviceInfo? = null
    private val playerLock = Any()
    private var activePlayer: MediaPlayer? = null
    private var activeLatch: CountDownLatch? = null
    private var activeTempFile: File? = null

    fun stopRecording() {
        stopFlag.set(true)
        synchronized(btLock) {
            if (!btClaimedByRecord && btHoldCount == 0) {
                btWarmReleaseGen++
            }
            btLock.notifyAll()
        }
    }

    private fun awaitBtTeardown() {
        val deadline = System.currentTimeMillis() + 500L
        synchronized(btLock) {
            while (btTeardownCount > 0) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                try {
                    btLock.wait(minOf(remaining, 20L))
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun teardownBtLocked(am: AudioManager?) {
        if (am == null) return
        synchronized(btLock) { btTeardownCount++ }
        try {
            disableBtMic(am)
        } finally {
            synchronized(btLock) {
                if (btTeardownCount > 0) btTeardownCount--
                btLock.notifyAll()
            }
        }
    }

    fun warmBtMic(
        context: Context,
        ttlMs: Long = BT_WARM_TTL_MS,
        isCancelled: () -> Boolean = { false },
    ) {
        val appCtx = context.applicationContext ?: context
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (!hasBtInputDevice(am)) return
        val gen: Long
        synchronized(btLock) {
            if (btActive) {
                if (btHoldCount == 0 && !btClaimedByRecord) {
                    btWarmUntilMs = System.currentTimeMillis() + ttlMs
                    btWarmReleaseGen++
                    btLock.notifyAll()
                }
                return
            }
            if (btConnecting) {
                if (btHoldCount == 0 && !btClaimedByRecord) {
                    btWarmUntilMs = System.currentTimeMillis() + ttlMs
                }
                return
            }
            if (isCallActive(am)) return
            btConnecting = true
            btAudioManager = am
            btWarmUntilMs = System.currentTimeMillis() + ttlMs
            gen = ++btWarmReleaseGen
        }
        Thread({
            awaitBtTeardown()
            val result = connectBtRoute(appCtx, am) {
                val unclaimedStale = synchronized(btLock) {
                    btHoldCount == 0 && !btClaimedByRecord && btWarmReleaseGen != gen
                }
                unclaimedStale || (synchronized(btLock) { btHoldCount == 0 && !btClaimedByRecord } && isCancelled())
            }
            var toTeardown: AudioManager? = null
            synchronized(btLock) {
                btConnecting = false
                if (result.routed && (btHoldCount > 0 || btClaimedByRecord || btWarmReleaseGen == gen)) {
                    btActive = true
                    btDevice = result.device
                    btLock.notifyAll()
                    while (btActive && btHoldCount == 0 && !btClaimedByRecord && btWarmReleaseGen == gen) {
                        val remaining = btWarmUntilMs - System.currentTimeMillis()
                        if (remaining <= 0L) break
                        try {
                            btLock.wait(minOf(remaining, 100L))
                        } catch (_: InterruptedException) {
                            break
                        }
                        if (btHoldCount == 0 && !btClaimedByRecord && isCancelled()) break
                    }
                    if (btActive && btHoldCount == 0 && !btClaimedByRecord && btWarmReleaseGen == gen) {
                        btActive = false
                        btDevice = null
                        toTeardown = btAudioManager
                        btAudioManager = null
                        btLock.notifyAll()
                    }
                } else {
                    if (result.routed) toTeardown = am
                    btActive = false
                    btDevice = null
                    if (btHoldCount == 0 && !btClaimedByRecord) btAudioManager = null
                    btLock.notifyAll()
                }
            }
            if (toTeardown != null) teardownBtLocked(toTeardown)
        }, "maya-bt-warm").apply { isDaemon = true }.start()
    }

    fun holdBtMic(
        context: Context,
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        val appCtx = context.applicationContext ?: context
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        if (!hasBtInputDevice(am)) return false
        val startConnect: Boolean
        synchronized(btLock) {
            if (!btActive && !btConnecting && isCallActive(am)) return false
            btHoldCount++
            btWarmUntilMs = 0L
            btWarmReleaseGen++
            btAudioManager = am
            startConnect = !btActive && !btConnecting
            if (startConnect) btConnecting = true
            btLock.notifyAll()
        }
        if (startConnect) {
            Thread({
                awaitBtTeardown()
                val result = connectBtRoute(appCtx, am) {
                    val dropped = synchronized(btLock) { btHoldCount == 0 && !btClaimedByRecord }
                    dropped || isCancelled()
                }
                var toTeardown: AudioManager? = null
                synchronized(btLock) {
                    btConnecting = false
                    if (result.routed && (btHoldCount > 0 || btClaimedByRecord)) {
                        btActive = true
                        btDevice = result.device
                        btHoldFailed = false
                    } else {
                        if (result.routed) toTeardown = am
                        btActive = false
                        btDevice = null
                        if (btHoldCount > 0) btHoldFailed = true
                        if (btHoldCount == 0 && !btClaimedByRecord) btAudioManager = null
                    }
                    btLock.notifyAll()
                }
                if (toTeardown != null) teardownBtLocked(toTeardown)
            }, "maya-bt-hold").apply { isDaemon = true }.start()
        }
        return true
    }

    fun releaseBtMic(context: Context? = null) {
        val fallbackAm = (context?.applicationContext ?: context)?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var toTeardown: AudioManager? = null
        synchronized(btLock) {
            if (btHoldCount > 0) btHoldCount--
            if (btHoldCount == 0) {
                btHoldFailed = false
                if (!btClaimedByRecord) {
                    if (btActive) {
                        toTeardown = btAudioManager ?: fallbackAm
                        btActive = false
                        btDevice = null
                        btWarmReleaseGen++
                    }
                    if (!btConnecting) btAudioManager = null
                }
            }
            btLock.notifyAll()
        }
        if (toTeardown != null) teardownBtLocked(toTeardown)
    }

    fun isPlaying(): Boolean {
        synchronized(playerLock) {
            return activePlayer?.let { runCatching { it.isPlaying }.getOrDefault(false) } ?: false
        }
    }

    fun stopPlayback() {
        synchronized(playerLock) {
            activePlayer?.let { player ->
                runCatching {
                    if (player.isPlaying) player.stop()
                    player.release()
                }
                activePlayer = null
            }
            activeTempFile?.delete()
            activeTempFile = null
            activeLatch?.countDown()
            activeLatch = null
        }
    }

    fun playTone(tone: Tone, context: Context) {
        val pcm = when (tone) {
            Tone.WAKE_CHIME -> buildTonePcm(listOf(587.33, 880.0), noteMs = 70, amplitude = 0.70)
            Tone.LISTEN_START -> buildTonePcm(listOf(523.25, 783.99), noteMs = 80, amplitude = 0.65)
            Tone.LISTEN_END -> buildTonePcm(listOf(783.99, 523.25), noteMs = 65, amplitude = 0.65)
            Tone.CONFIRM -> buildTonePcm(listOf(587.33, 880.0), noteMs = 75, amplitude = 0.60)
            Tone.ERROR -> buildTonePcm(listOf(329.63, 246.94), noteMs = 110, amplitude = 0.65)
        }
        val preRoll = if (isBtOutputActive(context)) {
            ByteArray((SAMPLE_RATE * 2L * TONE_BT_PRE_ROLL_MS / 1000L).toInt() and -2)
        } else {
            ByteArray(0)
        }
        val fullPcm = if (preRoll.isNotEmpty()) preRoll + pcm else pcm
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(ENCODING)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, ENCODING)
            val padded = fullPcm.copyOf(maxOf(minBuf, fullPcm.size))
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(padded.size)
                .build()
            try {
                track.write(padded, 0, padded.size)
                track.play()
                val durationMs = (fullPcm.size / 2L) * 1000L / SAMPLE_RATE
                Thread.sleep(durationMs + 25L)
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        }
    }

    private data class BtRouteResult(val routed: Boolean, val waitMs: Long, val device: AudioDeviceInfo? = null)

    @SuppressLint("MissingPermission")
    fun recordWav(
        context: Context? = null,
        maxDurationMs: Long = 7_000L,
        noSpeechTimeoutMs: Long = NO_SPEECH_TIMEOUT_MS,
        silenceStopMs: Long = SILENCE_STOP_MS,
        isCancelled: () -> Boolean = { false },
        onReady: (() -> Unit)? = null,
        onStats: ((String) -> Unit)? = null,
        onPcm: ((ByteArray) -> Unit)? = null,
        externalStop: () -> Boolean = { false },
        /** Overrides [silenceStopMs] while recording, e.g. to wait longer after an unfinished sentence. */
        silenceStopProvider: (() -> Long)? = null,
        /** Called as soon as capture stops, before AudioRecord/BT teardown finishes. */
        onStop: ((reason: String) -> Unit)? = null,
    ): RecordResult {
        stopFlag.set(false)
        if (isCancelled()) return RecordResult.Cancelled
        val injected = inputOverride?.invoke()
        val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val btAttempted = injected == null && context != null && audioManager != null
        val btResult = if (btAttempted) {
            acquireBtForRecord(context, audioManager, isCancelled)
        } else {
            BtRouteResult(false, 0L)
        }
        var btRouted = btResult.routed
        var btFallbackUsed = false
        var recorder: AudioRecord? = null
        var agc: AutomaticGainControl? = null
        var vad: SileroVad? = null
        var stopNotified = false
        var pendingStopReason: String? = null
        fun notifyStop(reason: String) {
            if (!stopNotified) {
                stopNotified = true
                pendingStopReason = reason
            }
        }
        try {
            if (isCancelled() || stopFlag.get()) return RecordResult.Cancelled
            val minBuf = if (injected != null) INPUT_OVERRIDE_MIN_BUFFER else AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
            if (minBuf <= 0) return RecordResult.Failed
            val bufferSize = maxOf(minBuf * 2, 4096)
            if (injected == null) {
                val primarySource = if (btRouted) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION
                recorder = createRecorder(primarySource, bufferSize, if (btRouted) audioManager else null)
                if ((recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) && btRouted) {
                    recorder?.release()
                    recorder = null
                    btRouted = false
                    btFallbackUsed = true
                    releaseRecordBtClaim(fallbackUsed = true)
                    recorder = createRecorder(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize, null)
                }
                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) return RecordResult.Failed
            }
            agc = recorder?.let { rec ->
                runCatching {
                    if (AutomaticGainControl.isAvailable()) {
                        AutomaticGainControl.create(rec.audioSessionId)?.apply { enabled = true }
                    } else {
                        null
                    }
                }.getOrNull()
            }
            val useSwAgc = btRouted && agc == null
            var swAgcGain = 1.0
            val vadThreshold = speechThresholdVad(btRouted)
            val rmsThreshold = speechThresholdRms(btRouted)
            vad = context?.let { SileroVad.create(it) }
            val preRoll = ByteArrayOutputStream()
            val pcm = ByteArrayOutputStream()
            val chunk = ByteArray(bufferSize)
            var startMs = System.currentTimeMillis()
            var deadline = startMs + maxDurationMs
            var heardSpeech = false
            var lastSpeechMs = startMs
            var rawCapturedBytes = 0
            var maxVadSeen = 0f
            var sumVadMean = 0f
            var vadChunks = 0
            var readFailed = false
            var stopReason = "speech_end"
            onReady?.invoke()
            if (isCancelled() || stopFlag.get()) {
                notifyStop("cancelled")
                return RecordResult.Cancelled
            }
            vad?.reset()
            startMs = System.currentTimeMillis()
            deadline = startMs + maxDurationMs
            lastSpeechMs = startMs
            recorder?.startRecording()
            while (true) {
                if (stopFlag.get() || isCancelled()) {
                    stopReason = "cancelled"
                    break
                }
                val now = System.currentTimeMillis()
                if (now >= deadline) {
                    stopReason = "max_duration"
                    break
                }
                if (heardSpeech && now - lastSpeechMs >= (silenceStopProvider?.invoke() ?: silenceStopMs)) {
                    stopReason = "speech_end"
                    break
                }
                // The caller already knows the turn is over, e.g. streaming STT has the whole command.
                if (externalStop()) {
                    stopReason = "external_stop"
                    break
                }
                if (!heardSpeech && now - startMs >= noSpeechTimeoutMs) {
                    notifyStop("no_speech")
                    onStats?.invoke("bt=$btRouted scoWaitMs=${btResult.waitMs} audioMs=0 reason=no_speech elapsedMs=${now - startMs} byFlag=${stopFlag.get()} vad=${vad != null} agc=${agc != null} swAgc=$useSwAgc vadThr=${"%.2f".format(vadThreshold)}")
                    return RecordResult.NoSpeech
                }
                val read = injected?.read(chunk, chunk.size) ?: recorder?.read(chunk, 0, chunk.size) ?: -1
                if (read > 0) {
                    rawCapturedBytes += read
                    val processed = if (useSwAgc) {
                        val (boosted, nextGain) = applySoftwareAgcChunk(chunk, read, swAgcGain)
                        swAgcGain = nextGain
                        boosted
                    } else {
                        chunk.copyOf(read)
                    }
                    onPcm?.invoke(processed)
                    val isSpeech = if (vad != null) {
                        // Sustained speech only: one loud frame (a click, a tap on the phone) must
                        // neither start the turn nor hold the microphone open after the user stopped.
                        val stats = vad.updateBytesDetailed(processed, processed.size, vadThreshold)
                        if (stats.maxProb > maxVadSeen) maxVadSeen = stats.maxProb
                        sumVadMean += stats.meanProb
                        vadChunks++
                        stats.isSustainedSpeech()
                    } else {
                        rmsPcm16(processed, processed.size) >= rmsThreshold
                    }
                    // Silence before the first speech stays out of the uploaded clip, apart from a
                    // short pre-roll that keeps the onset the VAD confirms only a frame or two late.
                    // Streaming STT still gets every chunk through onPcm.
                    if (!heardSpeech) {
                        // Never less than the whole chunk: on a phone whose recorder buffer is longer
                        // than the pre-roll, the speech can start early in the chunk that confirms it.
                        appendPreRoll(preRoll, chunk, read, maxOf(PRE_ROLL_BYTES, read))
                        if (isSpeech) {
                            heardSpeech = true
                            lastSpeechMs = System.currentTimeMillis()
                            val head = preRoll.toByteArray()
                            pcm.write(head, 0, head.size)
                            preRoll.reset()
                        }
                    } else {
                        pcm.write(chunk, 0, read)
                        if (isSpeech) {
                            lastSpeechMs = System.currentTimeMillis()
                        }
                    }
                } else if (read < 0) {
                    readFailed = true
                    break
                }
            }
            if (isCancelled()) {
                notifyStop("cancelled")
                return RecordResult.Cancelled
            }
            if (readFailed && !heardSpeech) {
                notifyStop("failed")
                return RecordResult.Failed
            }
            if (!heardSpeech) {
                notifyStop(if (stopFlag.get()) "cancelled" else "no_speech")
                onStats?.invoke("bt=$btRouted scoWaitMs=${btResult.waitMs} audioMs=0 reason=no_speech elapsedMs=${System.currentTimeMillis() - startMs} byFlag=${stopFlag.get()} vad=${vad != null} agc=${agc != null} swAgc=$useSwAgc vadThr=${"%.2f".format(vadThreshold)}")
                return RecordResult.NoSpeech
            }
            notifyStop(stopReason)
            val raw = pcm.toByteArray()
            if (raw.isEmpty()) return RecordResult.Failed
            val (normalized, stats) = analyzeAndNormalizePcm16(raw)
            val audioMs = raw.size / (SAMPLE_RATE * 2 / 1000)
            val rawMs = rawCapturedBytes / (SAMPLE_RATE * 2 / 1000)
            val vadMean = if (vadChunks > 0) sumVadMean / vadChunks else 0f
            onStats?.invoke(
                "bt=$btRouted scoWaitMs=${btResult.waitMs} audioMs=$audioMs rawMs=$rawMs rms=${stats.rms.toInt()} peak=${stats.peak} gain=${"%.2f".format(stats.gain)} vadMax=${"%.2f".format(maxVadSeen)} vadMean=${"%.2f".format(vadMean)} vad=${vad != null} agc=${agc != null} swAgc=$useSwAgc vadThr=${"%.2f".format(vadThreshold)}",
            )
            return RecordResult.Audio(wrapWav(normalized, SAMPLE_RATE, 1, 16))
        } catch (_: Exception) {
            return RecordResult.Failed
        } finally {
            runCatching { vad?.close() }
            runCatching { recorder?.stop() }
            runCatching { agc?.release() }
            recorder?.release()
            runCatching { injected?.close() }
            if (btAttempted && !btFallbackUsed) releaseRecordBtClaim(fallbackUsed = false)
            pendingStopReason?.let { onStop?.invoke(it) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(audioSource: Int, bufferSize: Int, btAudioManager: AudioManager?): AudioRecord? {
        val recorder = runCatching {
            AudioRecord(audioSource, SAMPLE_RATE, CHANNEL_IN, ENCODING, bufferSize)
        }.getOrNull() ?: return null
        if (recorder.state == AudioRecord.STATE_INITIALIZED && btAudioManager != null) {
            val btInput = runCatching {
                btAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { isBtCommunicationDevice(it) }
            }.getOrNull()
            if (btInput != null) runCatching { recorder.setPreferredDevice(btInput) }
        }
        return recorder
    }

    private fun acquireBtForRecord(
        context: Context,
        am: AudioManager,
        isCancelled: () -> Boolean,
    ): BtRouteResult {
        val waitStart = System.currentTimeMillis()
        val needConnect: Boolean
        synchronized(btLock) {
            btClaimedByRecord = true
            btWarmReleaseGen++
            if (btActive) {
                return BtRouteResult(true, 0L, btDevice)
            }
            if (btHoldCount > 0 && btHoldFailed && !btConnecting) {
                btClaimedByRecord = false
                btLock.notifyAll()
                return BtRouteResult(false, 0L)
            }
            if (btConnecting) {
                val deadline = waitStart + SCO_CONNECT_TIMEOUT_MS
                while (btConnecting && System.currentTimeMillis() < deadline && !stopFlag.get() && !isCancelled()) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) break
                    runCatching { btLock.wait(minOf(remaining, 40L)) }
                }
                val waited = System.currentTimeMillis() - waitStart
                if (!btConnecting && btActive && !stopFlag.get() && !isCancelled()) {
                    return BtRouteResult(true, waited, btDevice)
                }
                btClaimedByRecord = false
                btLock.notifyAll()
                return BtRouteResult(false, waited)
            }
            if (!hasBtInputDevice(am) || isCallActive(am)) {
                btClaimedByRecord = false
                btLock.notifyAll()
                return BtRouteResult(false, 0L)
            }
            btConnecting = true
            btAudioManager = am
            needConnect = true
        }
        if (!needConnect) return BtRouteResult(false, 0L)
        awaitBtTeardown()
        val appCtx = context.applicationContext ?: context
        val result = connectBtRoute(appCtx, am) { stopFlag.get() || isCancelled() }
        var toTeardown: AudioManager? = null
        val accepted: Boolean
        synchronized(btLock) {
            btConnecting = false
            if (result.routed && !stopFlag.get() && !isCancelled()) {
                btActive = true
                btDevice = result.device
                accepted = true
            } else {
                if (result.routed) toTeardown = am
                btActive = false
                btDevice = null
                btClaimedByRecord = false
                if (btHoldCount == 0) btAudioManager = null
                accepted = false
            }
            btLock.notifyAll()
        }
        if (toTeardown != null) teardownBtLocked(toTeardown)
        return if (accepted) result else BtRouteResult(false, result.waitMs)
    }

    private fun releaseRecordBtClaim(fallbackUsed: Boolean) {
        var toTeardown: AudioManager? = null
        synchronized(btLock) {
            btClaimedByRecord = false
            if (fallbackUsed && btHoldCount > 0) btHoldFailed = true
            if (btActive && (fallbackUsed || btHoldCount == 0)) {
                toTeardown = btAudioManager
                btActive = false
                btDevice = null
                if (btHoldCount == 0) btAudioManager = null
            }
            btLock.notifyAll()
        }
        if (toTeardown != null) teardownBtLocked(toTeardown)
    }

    @Suppress("DEPRECATION")
    private fun hasBtInputDevice(am: AudioManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.availableCommunicationDevices.any { isBtCommunicationDevice(it) }
        } else {
            am.getDevices(AudioManager.GET_DEVICES_INPUTS).any { isBtCommunicationDevice(it) }
        }

    private fun isBtCommunicationDevice(device: AudioDeviceInfo?): Boolean =
        device != null && (
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            )

    @Suppress("DEPRECATION")
    private fun connectBtRoute(
        context: Context,
        am: AudioManager,
        isCancelled: () -> Boolean,
    ): BtRouteResult {
        if (!hasBtInputDevice(am)) return BtRouteResult(false, 0L)
        if (isCallActive(am)) return BtRouteResult(false, 0L)

        val connectedLatch = CountDownLatch(1)
        val failed = AtomicBoolean(false)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val state = intent?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) ?: return
                when (state) {
                    AudioManager.SCO_AUDIO_STATE_CONNECTED -> connectedLatch.countDown()
                    AudioManager.SCO_AUDIO_STATE_ERROR -> {
                        failed.set(true)
                        connectedLatch.countDown()
                    }
                }
            }
        }
        val waitStart = System.currentTimeMillis()
        var receiverRegistered = false
        var routeRequested = false
        var chosenDevice: AudioDeviceInfo? = null
        try {
            val filter = IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
            val alreadyConnected = sticky?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) ==
                AudioManager.SCO_AUDIO_STATE_CONNECTED ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isBtCommunicationDevice(am.communicationDevice))
            routeRequested = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val bt = am.availableCommunicationDevices.firstOrNull { isBtCommunicationDevice(it) }
                        ?: return@runCatching false
                    chosenDevice = bt
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    val ok = am.setCommunicationDevice(bt)
                    if (!ok) am.mode = AudioManager.MODE_NORMAL
                    ok
                } else {
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    am.startBluetoothSco()
                    am.isBluetoothScoOn = true
                    true
                }
            }.getOrDefault(false)
            if (!routeRequested) return BtRouteResult(false, 0L)
            if (!alreadyConnected) {
                val deadline = waitStart + SCO_CONNECT_TIMEOUT_MS
                while (System.currentTimeMillis() < deadline && !isCancelled()) {
                    if (connectedLatch.await(40L, TimeUnit.MILLISECONDS)) break
                }
            }
            val scoReady = alreadyConnected ||
                (connectedLatch.count == 0L && !failed.get()) ||
                am.isBluetoothScoOn ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isBtCommunicationDevice(am.communicationDevice))
            val waitMs = System.currentTimeMillis() - waitStart
            if (!scoReady || isCancelled()) {
                disableBtMic(am)
                return BtRouteResult(false, waitMs)
            }
            return BtRouteResult(true, waitMs, chosenDevice)
        } catch (_: Exception) {
            if (routeRequested) disableBtMic(am)
            return BtRouteResult(false, System.currentTimeMillis() - waitStart)
        } finally {
            if (receiverRegistered) {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun disableBtMic(am: AudioManager) {
        runCatching {
            val mode = am.mode
            if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode == AudioManager.MODE_CALL_SCREENING)
            ) {
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
            if (am.mode == AudioManager.MODE_IN_COMMUNICATION) {
                am.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    fun playAudio(
        context: Context,
        audioBytes: ByteArray,
        waitForCompletion: Boolean = false,
        isCancelled: () -> Boolean = { false },
        onComplete: (() -> Unit)? = null,
    ): Boolean {
        if (audioBytes.isEmpty() || isCancelled()) {
            onComplete?.invoke()
            return false
        }
        stopPlayback()
        val tempFile = runCatching { File.createTempFile("maya_tts_", ".wav", context.cacheDir) }.getOrNull() ?: run {
            onComplete?.invoke()
            return false
        }
        val done = CountDownLatch(1)
        val started = try {
            tempFile.writeBytes(audioBytes)
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
            }
            synchronized(playerLock) {
                activePlayer = player
                activeLatch = done
                activeTempFile = tempFile
            }
            player.setDataSource(tempFile.absolutePath)
            player.setOnCompletionListener { mp ->
                synchronized(playerLock) {
                    runCatching { mp.release() }
                    if (activePlayer === mp) {
                        activePlayer = null
                        activeLatch = null
                        activeTempFile = null
                    }
                }
                done.countDown()
                tempFile.delete()
                onComplete?.invoke()
            }
            player.setOnErrorListener { mp, _, _ ->
                synchronized(playerLock) {
                    runCatching { mp.release() }
                    if (activePlayer === mp) {
                        activePlayer = null
                        activeLatch = null
                        activeTempFile = null
                    }
                }
                done.countDown()
                tempFile.delete()
                onComplete?.invoke()
                true
            }
            player.prepare()
            player.start()
            true
        } catch (_: Exception) {
            stopPlayback()
            done.countDown()
            tempFile.delete()
            onComplete?.invoke()
            false
        }
        if (!started) return false
        if (waitForCompletion) {
            val waitDeadline = System.currentTimeMillis() + MAX_PLAYBACK_WAIT_MS
            while (System.currentTimeMillis() < waitDeadline) {
                if (isCancelled()) {
                    stopPlayback()
                    return false
                }
                if (done.await(50L, TimeUnit.MILLISECONDS)) break
            }
        }
        return true
    }

    data class PcmStats(val rms: Double, val peak: Int, val gain: Double)

    companion object {
        /**
         * Test hook, set only by debug builds: when it returns an input, the next recording reads it
         * instead of the microphone, through the same VAD and end-of-speech logic. Null otherwise.
         */
        @Volatile
        var inputOverride: (() -> PcmInput?)? = null

        /** A phone call (ringing, active or screening) or a VoIP call such as WhatsApp is in progress. */
        fun isCallActive(am: AudioManager): Boolean = isCallAudioMode(am.mode)

        fun isCallActive(context: Context): Boolean {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            return isCallActive(am)
        }

        fun isBtOutputActive(context: Context): Boolean {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { d ->
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }

        fun requestSpeechFocus(context: Context, exclusive: Boolean = false): AudioFocusRequest? {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val gain = if (exclusive) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            val req = AudioFocusRequest.Builder(gain)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .build()
            return if (am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) req else null
        }

        fun abandonSpeechFocus(context: Context, req: AudioFocusRequest?) {
            if (req == null) return
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            runCatching { am.abandonAudioFocusRequest(req) }
        }

        internal fun isCallAudioMode(mode: Int): Boolean = when (mode) {
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_RINGTONE,
            -> true
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode == AudioManager.MODE_CALL_SCREENING
        }

        private const val SAMPLE_RATE = 16_000
        private const val TONE_BT_PRE_ROLL_MS = 220
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val SPEECH_RMS_THRESHOLD = 350.0
        private const val BT_SPEECH_RMS_THRESHOLD = 150.0
        private const val VAD_SPEECH_THRESHOLD = 0.50f
        private const val BT_VAD_SPEECH_THRESHOLD = 0.35f
        private const val BT_WARM_TTL_MS = 4_000L
        // Default end-of-turn silence. The command turn passes its own value and a
        // silenceStopProvider, which waits longer after an unfinished sentence.
        private const val SILENCE_STOP_MS = 1_100L
        /** 250 ms of audio before the first speech is kept, so the first syllable is never clipped. */
        private const val PRE_ROLL_BYTES = SAMPLE_RATE * 2 * 250 / 1000
        private const val NO_SPEECH_TIMEOUT_MS = 4_000L
        private const val SCO_CONNECT_TIMEOUT_MS = 1_200L
        // Bluetooth headset microphones can deliver much quieter speech than the phone's own, so
        // speech down to RMS 95 is still boosted; gain above 8x is allowed only while the loudest
        // sample stays under MAX_NORMALIZE_PEAK, which leaves headroom below clipping.
        private const val MIN_NORMALIZE_RMS = 95.0
        private const val TARGET_NORMALIZE_RMS = 6_000.0
        private const val TARGET_BT_AGC_RMS = 3_500.0
        private const val BT_AGC_ATTACK = 0.5
        private const val BT_AGC_RELEASE = 0.85
        private const val BASE_NORMALIZE_GAIN = 8.0
        private const val MAX_NORMALIZE_GAIN = 16.0
        private const val MAX_NORMALIZE_PEAK = 28_000.0
        private const val MAX_PLAYBACK_WAIT_MS = 15_000L

        internal fun speechThresholdRms(btRouted: Boolean): Double =
            if (btRouted) BT_SPEECH_RMS_THRESHOLD else SPEECH_RMS_THRESHOLD

        internal fun speechThresholdVad(btRouted: Boolean): Float =
            if (btRouted) BT_VAD_SPEECH_THRESHOLD else VAD_SPEECH_THRESHOLD

        internal fun applySoftwareAgcChunk(
            pcm: ByteArray,
            length: Int,
            currentGain: Double,
        ): Pair<ByteArray, Double> {
            val samples = length / 2
            if (samples <= 0) return ByteArray(0) to currentGain
            var sumSq = 0.0
            var peak = 0
            var i = 0
            while (i + 1 < length) {
                val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
                val absS = if (s == Short.MIN_VALUE.toInt()) 32767 else kotlin.math.abs(s)
                if (absS > peak) peak = absS
                sumSq += s.toDouble() * s.toDouble()
                i += 2
            }
            val rms = kotlin.math.sqrt(sumSq / samples)
            val nextGain = if (rms < MIN_NORMALIZE_RMS) {
                (1.0 + (currentGain - 1.0) * BT_AGC_RELEASE).coerceAtLeast(1.0)
            } else {
                val desired = (TARGET_BT_AGC_RMS / rms).coerceIn(1.0, MAX_NORMALIZE_GAIN)
                val smoothed = currentGain + (desired - currentGain) * BT_AGC_ATTACK
                if (peak > 0) {
                    val peakCap = (MAX_NORMALIZE_PEAK / peak.toDouble()).coerceAtLeast(1.0)
                    smoothed.coerceAtMost(peakCap).coerceAtLeast(1.0)
                } else {
                    smoothed.coerceIn(1.0, MAX_NORMALIZE_GAIN)
                }
            }
            val effectiveGain = if (peak > 0) {
                nextGain.coerceAtMost((MAX_NORMALIZE_PEAK / peak.toDouble()).coerceAtLeast(1.0))
            } else {
                nextGain
            }
            if (effectiveGain <= 1.05) return pcm.copyOf(length) to nextGain
            val out = ByteArray(length)
            i = 0
            while (i + 1 < length) {
                val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
                val scaled = (s * effectiveGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[i] = (scaled and 0xFF).toByte()
                out[i + 1] = ((scaled ushr 8) and 0xFF).toByte()
                i += 2
            }
            return out to nextGain
        }

        /** An injected input is read in the chunk size most phones get: 4096 bytes, 128 ms. */
        private const val INPUT_OVERRIDE_MIN_BUFFER = 2_048

        /** Appends a chunk to [buffer] and keeps only its newest [maxBytes] bytes. */
        internal fun appendPreRoll(buffer: ByteArrayOutputStream, chunk: ByteArray, length: Int, maxBytes: Int) {
            if (length <= 0 || maxBytes <= 0) return
            buffer.write(chunk, 0, length)
            val current = buffer.toByteArray()
            if (current.size > maxBytes) {
                buffer.reset()
                buffer.write(current, current.size - maxBytes, maxBytes)
            }
        }

        fun analyzeAndNormalizePcm16(pcm: ByteArray): Pair<ByteArray, PcmStats> {
            val samples = pcm.size / 2
            if (samples <= 0) return pcm to PcmStats(0.0, 0, 1.0)
            var sumSq = 0.0
            var peak = 0
            var i = 0
            while (i + 1 < pcm.size) {
                val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
                val absS = if (s == Short.MIN_VALUE.toInt()) 32767 else kotlin.math.abs(s)
                if (absS > peak) peak = absS
                sumSq += s.toDouble() * s.toDouble()
                i += 2
            }
            val rms = kotlin.math.sqrt(sumSq / samples)
            val gain = if (rms >= MIN_NORMALIZE_RMS && rms < TARGET_NORMALIZE_RMS) {
                val rawGain = (TARGET_NORMALIZE_RMS / rms).coerceAtMost(MAX_NORMALIZE_GAIN)
                if (rawGain > BASE_NORMALIZE_GAIN && peak > 0) {
                    val peakCap = MAX_NORMALIZE_PEAK / peak.toDouble()
                    rawGain.coerceAtMost(maxOf(BASE_NORMALIZE_GAIN, peakCap))
                } else {
                    rawGain
                }
            } else {
                1.0
            }
            if (gain <= 1.05) return pcm to PcmStats(rms, peak, 1.0)
            val out = ByteArray(pcm.size)
            i = 0
            while (i + 1 < pcm.size) {
                val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
                val scaled = (s * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[i] = (scaled and 0xFF).toByte()
                out[i + 1] = ((scaled ushr 8) and 0xFF).toByte()
                i += 2
            }
            return out to PcmStats(rms, peak, gain)
        }

        fun buildTonePcm(
            freqsHz: List<Double>,
            noteMs: Int,
            sampleRate: Int = SAMPLE_RATE,
            amplitude: Double = 0.50,
        ): ByteArray {
            val noteSamples = (sampleRate * noteMs) / 1000
            if (freqsHz.isEmpty() || noteSamples <= 0) return ByteArray(0)
            val totalSamples = freqsHz.size * noteSamples
            val out = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
            val fadeSamples = minOf(noteSamples / 5, sampleRate / 100).coerceAtLeast(1)
            for (freq in freqsHz) {
                for (i in 0 until noteSamples) {
                    val env = when {
                        i < fadeSamples -> i.toDouble() / fadeSamples
                        i >= noteSamples - fadeSamples -> (noteSamples - i).toDouble() / fadeSamples
                        else -> 1.0
                    }
                    val amp = sin(2.0 * PI * freq * i / sampleRate) * env * amplitude
                    val s = (amp * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(s.toShort())
                }
            }
            return out.array()
        }

        fun rmsPcm16(bytes: ByteArray, length: Int): Double {
            val samples = length / 2
            if (samples <= 0) return 0.0
            var sumSq = 0.0
            var i = 0
            while (i + 1 < length) {
                val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toDouble()
                sumSq += sample * sample
                i += 2
            }
            return kotlin.math.sqrt(sumSq / samples)
        }

        fun wrapWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = channels * bitsPerSample / 8
            val out = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            out.put("RIFF".toByteArray(Charsets.US_ASCII))
            out.putInt(36 + pcm.size)
            out.put("WAVE".toByteArray(Charsets.US_ASCII))
            out.put("fmt ".toByteArray(Charsets.US_ASCII))
            out.putInt(16)
            out.putShort(1.toShort())
            out.putShort(channels.toShort())
            out.putInt(sampleRate)
            out.putInt(byteRate)
            out.putShort(blockAlign.toShort())
            out.putShort(bitsPerSample.toShort())
            out.put("data".toByteArray(Charsets.US_ASCII))
            out.putInt(pcm.size)
            out.put(pcm)
            return out.array()
        }
    }
}
