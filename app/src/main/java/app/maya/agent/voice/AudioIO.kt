package app.maya.agent.voice

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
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
    private val playerLock = Any()
    private var activePlayer: MediaPlayer? = null
    private var activeLatch: CountDownLatch? = null
    private var activeTempFile: File? = null

    fun stopRecording() {
        stopFlag.set(true)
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

    fun playTone(tone: Tone) {
        val pcm = when (tone) {
            Tone.LISTEN_START -> buildTonePcm(listOf(523.25, 783.99), noteMs = 85, amplitude = 0.55)
            Tone.LISTEN_END -> buildTonePcm(listOf(783.99, 523.25), noteMs = 70, amplitude = 0.45)
            Tone.CONFIRM -> buildTonePcm(listOf(587.33, 880.0), noteMs = 80, amplitude = 0.50)
            Tone.ERROR -> buildTonePcm(listOf(329.63, 246.94), noteMs = 100, amplitude = 0.50)
        }
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(ENCODING)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, ENCODING)
            val padded = pcm.copyOf(maxOf(minBuf, pcm.size))
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(padded.size)
                .build()
            try {
                track.write(padded, 0, padded.size)
                track.play()
                val durationMs = (pcm.size / 2L) * 1000L / SAMPLE_RATE
                Thread.sleep(durationMs + 20L)
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        }
    }

    private data class BtRouteResult(val routed: Boolean, val waitMs: Long)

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
    ): RecordResult {
        stopFlag.set(false)
        if (isCancelled()) return RecordResult.Cancelled
        val injected = inputOverride?.invoke()
        val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val btResult = if (injected == null && context != null && audioManager != null) {
            enableBtMic(context, audioManager, isCancelled)
        } else {
            BtRouteResult(false, 0L)
        }
        val btRouted = btResult.routed
        if (isCancelled()) {
            if (btRouted) audioManager?.let { disableBtMic(it) }
            injected?.close()
            return RecordResult.Cancelled
        }
        val minBuf = if (injected != null) INPUT_OVERRIDE_MIN_BUFFER else AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
        if (minBuf <= 0) {
            if (btRouted) audioManager?.let { disableBtMic(it) }
            injected?.close()
            return RecordResult.Failed
        }
        val bufferSize = maxOf(minBuf * 2, 4096)
        val audioSource = if (btRouted) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val recorder = if (injected != null) null else runCatching {
            AudioRecord(
                audioSource,
                SAMPLE_RATE,
                CHANNEL_IN,
                ENCODING,
                bufferSize,
            )
        }.getOrNull()
        if (injected == null && (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED)) {
            recorder?.release()
            if (btRouted) audioManager?.let { disableBtMic(it) }
            return RecordResult.Failed
        }
        val agc = recorder?.let { rec ->
            runCatching {
                if (AutomaticGainControl.isAvailable()) {
                    AutomaticGainControl.create(rec.audioSessionId)?.apply { enabled = true }
                } else {
                    null
                }
            }.getOrNull()
        }
        val vad = context?.let { SileroVad.create(it) }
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
        try {
            onReady?.invoke()
            if (isCancelled()) return RecordResult.Cancelled
            vad?.reset()
            startMs = System.currentTimeMillis()
            deadline = startMs + maxDurationMs
            lastSpeechMs = startMs
            recorder?.startRecording()
            while (!stopFlag.get() && !isCancelled()) {
                val now = System.currentTimeMillis()
                if (now >= deadline) break
                if (heardSpeech && now - lastSpeechMs >= (silenceStopProvider?.invoke() ?: silenceStopMs)) break
                // The caller already knows the turn is over, e.g. streaming STT has the whole command.
                if (externalStop()) break
                if (!heardSpeech && now - startMs >= noSpeechTimeoutMs) {
                    onStats?.invoke("bt=$btRouted scoWaitMs=${btResult.waitMs} audioMs=0 reason=no_speech elapsedMs=${now - startMs} byFlag=${stopFlag.get()} vad=${vad != null} agc=${agc != null}")
                    return RecordResult.NoSpeech
                }
                val read = injected?.read(chunk, chunk.size) ?: recorder?.read(chunk, 0, chunk.size) ?: -1
                if (read > 0) {
                    rawCapturedBytes += read
                    onPcm?.invoke(chunk.copyOf(read))
                    val isSpeech = if (vad != null) {
                        // Sustained speech only: one loud frame (a click, a tap on the phone) must
                        // neither start the turn nor hold the microphone open after the user stopped.
                        val stats = vad.updateBytesDetailed(chunk, read, VAD_SPEECH_THRESHOLD)
                        if (stats.maxProb > maxVadSeen) maxVadSeen = stats.maxProb
                        sumVadMean += stats.meanProb
                        vadChunks++
                        stats.isSustainedSpeech()
                    } else {
                        rmsPcm16(chunk, read) >= SPEECH_RMS_THRESHOLD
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
            if (isCancelled()) return RecordResult.Cancelled
            if (readFailed && !heardSpeech) return RecordResult.Failed
            if (!heardSpeech) {
                onStats?.invoke("bt=$btRouted scoWaitMs=${btResult.waitMs} audioMs=0 reason=no_speech elapsedMs=${System.currentTimeMillis() - startMs} byFlag=${stopFlag.get()} vad=${vad != null} agc=${agc != null}")
                return RecordResult.NoSpeech
            }
            val raw = pcm.toByteArray()
            if (raw.isEmpty()) return RecordResult.Failed
            val (normalized, stats) = analyzeAndNormalizePcm16(raw)
            val audioMs = raw.size / (SAMPLE_RATE * 2 / 1000)
            val rawMs = rawCapturedBytes / (SAMPLE_RATE * 2 / 1000)
            val vadMean = if (vadChunks > 0) sumVadMean / vadChunks else 0f
            onStats?.invoke(
                "bt=$btRouted scoWaitMs=${btResult.waitMs} audioMs=$audioMs rawMs=$rawMs rms=${stats.rms.toInt()} peak=${stats.peak} gain=${"%.2f".format(stats.gain)} vadMax=${"%.2f".format(maxVadSeen)} vadMean=${"%.2f".format(vadMean)} vad=${vad != null} agc=${agc != null}",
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
            if (btRouted) audioManager?.let { disableBtMic(it) }
        }
    }

    @Suppress("DEPRECATION")
    private fun enableBtMic(
        context: Context,
        am: AudioManager,
        isCancelled: () -> Boolean,
    ): BtRouteResult {
        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.availableCommunicationDevices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        } else {
            am.getDevices(AudioManager.GET_DEVICES_INPUTS).any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }
        }
        if (!hasBt) return BtRouteResult(false, 0L)
        // Never take over audio routing during a phone or VoIP call: changing the mode or the
        // communication device here would move or cut the call's audio.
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
        try {
            val filter = IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
            val alreadyConnected = sticky?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) ==
                AudioManager.SCO_AUDIO_STATE_CONNECTED
            routeRequested = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val bt = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    } ?: return@runCatching false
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
                while (System.currentTimeMillis() < deadline && !stopFlag.get() && !isCancelled()) {
                    if (connectedLatch.await(40L, TimeUnit.MILLISECONDS)) break
                }
            }
            val scoReady = alreadyConnected || (connectedLatch.count == 0L && !failed.get()) || am.isBluetoothScoOn
            val waitMs = System.currentTimeMillis() - waitStart
            if (!scoReady || stopFlag.get() || isCancelled()) {
                disableBtMic(am)
                return BtRouteResult(false, waitMs)
            }
            return BtRouteResult(true, waitMs)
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
            // Only undo the mode this class set; a call that started meanwhile keeps its own mode.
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
    ): Boolean {
        if (audioBytes.isEmpty() || isCancelled()) return false
        stopPlayback()
        val tempFile = runCatching { File.createTempFile("maya_tts_", ".wav", context.cacheDir) }.getOrNull() ?: return false
        val done = CountDownLatch(1)
        val started = try {
            tempFile.writeBytes(audioBytes)
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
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
                true
            }
            player.prepare()
            player.start()
            true
        } catch (_: Exception) {
            stopPlayback()
            done.countDown()
            tempFile.delete()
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

        internal fun isCallAudioMode(mode: Int): Boolean = when (mode) {
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_RINGTONE,
            -> true
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode == AudioManager.MODE_CALL_SCREENING
        }

        private const val SAMPLE_RATE = 16_000
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val SPEECH_RMS_THRESHOLD = 350.0
        private const val VAD_SPEECH_THRESHOLD = 0.50f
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
        private const val BASE_NORMALIZE_GAIN = 8.0
        private const val MAX_NORMALIZE_GAIN = 16.0
        private const val MAX_NORMALIZE_PEAK = 28_000.0
        private const val MAX_PLAYBACK_WAIT_MS = 15_000L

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
