package app.maya.agent.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.PowerManager
import android.util.Log
import app.maya.agent.service.RawLog
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean

class WakeWordDetector(
    private val context: Context,
    private val isCallActive: () -> Boolean = { false },
    private val onDetected: () -> Unit,
) {
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val micLock = Object()
    private val sessionLock = Any()

    @Volatile
    private var micHeld = false
    private var worker: Thread? = null
    private var env: OrtEnvironment? = null
    private var melSession: OrtSession? = null
    private var embSession: OrtSession? = null
    private var wakeSession: OrtSession? = null
    private var vad: SileroVad? = null

    fun start() {
        val existing = worker
        if (existing != null && existing.isAlive && !running.get()) {
            runCatching { existing.join(500L) }
        }
        if (!running.compareAndSet(false, true)) {
            paused.set(false)
            return
        }
        paused.set(false)
        worker = Thread({ loop() }, "maya-wake-word").also { it.start() }
    }

    fun pause() {
        paused.set(true)
    }

    fun pauseAndWait(timeoutMs: Long = 1_500L, isCancelled: () -> Boolean = { false }): Boolean {
        paused.set(true)
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(micLock) {
            while (micHeld && !isCancelled()) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) return false
                try {
                    micLock.wait(minOf(remaining, 50L))
                } catch (_: InterruptedException) {
                    return !micHeld
                }
            }
            return !micHeld
        }
    }

    fun resume() {
        paused.set(false)
    }

    fun stop() {
        running.set(false)
        paused.set(true)
        worker?.interrupt()
        worker?.join(1_000L)
        if (worker?.isAlive != true) {
            worker = null
        }
    }

    private fun ensureSessions(): Boolean = synchronized(sessionLock) {
        if (melSession != null && embSession != null && wakeSession != null) return@synchronized true
        return@synchronized try {
            val ort = OrtEnvironment.getEnvironment()
            env = ort
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            melSession = ort.createSession(readAsset("onnx/melspectrogram.onnx"), opts)
            embSession = ort.createSession(readAsset("onnx/embedding_model.onnx"), opts)
            wakeSession = ort.createSession(readAsset("onnx/hey_maya.onnx"), opts)
            opts.close()
            vad = SileroVad.create(context)
            RawLog.log("wake_init", "ok vad=${vad != null} ${powerState()}")
            true
        } catch (e: Exception) {
            Log.d(TAG, "wake_init_error type=${e.javaClass.simpleName}")
            closeSessions()
            false
        }
    }

    private fun readAsset(path: String): ByteArray {
        return context.assets.open(path).use { it.readBytes() }
    }

    private fun closeSessions() = synchronized(sessionLock) {
        runCatching { vad?.close() }
        runCatching { wakeSession?.close() }
        runCatching { embSession?.close() }
        runCatching { melSession?.close() }
        vad = null
        wakeSession = null
        embSession = null
        melSession = null
    }

    internal fun isCallNow(): Boolean =
        runCatching { isCallActive() }.getOrDefault(false) ||
            runCatching { AudioIO.isCallActive(context) }.getOrDefault(false)

    internal fun shouldPauseNow(callActive: Boolean = isCallNow()): Boolean =
        shouldPause(paused.get(), callActive)

    private fun powerState(): String {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return "pm=null"
        return "interactive=${pm.isInteractive} doze=${pm.isDeviceIdleMode} whitelisted=${pm.isIgnoringBatteryOptimizations(context.packageName)}"
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maya:wake")?.apply { setReferenceCounted(false) }
        }.getOrNull()
        try {
            if (!ensureSessions()) {
                running.set(false)
                return
            }
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
            if (minBuf <= 0) {
                running.set(false)
                return
            }
            val chunk = ShortArray(STEP_SAMPLES)
            val ring = FloatArray(WINDOW_SAMPLES)
            var ringFilled = 0
            var hitStreak = 0
            var hangoverRemaining = 0
            var cooldownUntilMs = 0L
            var pausedForCall = false

            while (running.get()) {
                val callActive = isCallNow()
                if (callActive != pausedForCall) {
                    pausedForCall = callActive
                    RawLog.log("wake_call_pause", "paused=$callActive")
                }
                if (shouldPause(paused.get(), callActive)) {
                    runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                    ringFilled = 0
                    hitStreak = 0
                    hangoverRemaining = 0
                    vad?.reset()
                    try {
                        Thread.sleep(120L)
                    } catch (_: InterruptedException) {
                        if (!running.get()) break
                    }
                    continue
                }

                val bufBytes = maxOf(minBuf * 2, STEP_SAMPLES * 4)
                synchronized(micLock) { micHeld = true }
                runCatching { if (wakeLock?.isHeld == false) wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS) }
                var triggered = false
                var recorder: AudioRecord? = null
                try {
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE,
                        CHANNEL_IN,
                        ENCODING,
                        bufBytes,
                    )
                    if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                        RawLog.log("wake_loop_error", "audio_init_failed ${powerState()}")
                        recorder.release()
                        recorder = null
                        synchronized(micLock) {
                            micHeld = false
                            micLock.notifyAll()
                        }
                        try {
                            Thread.sleep(500L)
                        } catch (_: InterruptedException) {
                            if (!running.get()) break
                        }
                        continue
                    }
                    recorder.startRecording()
                    Log.d(TAG, "wake_listen_start")
                    while (running.get() && !shouldPauseNow()) {
                        val read = recorder.read(chunk, 0, chunk.size)
                        if (read <= 0) {
                            if (read < 0) {
                                RawLog.log("wake_loop_error", "read=$read ${powerState()}")
                                break
                            }
                            continue
                        }
                        if (read < ring.size) {
                            System.arraycopy(ring, read, ring, 0, ring.size - read)
                            for (i in 0 until read) {
                                ring[ring.size - read + i] = chunk[i].toFloat()
                            }
                        } else {
                            for (i in 0 until ring.size) {
                                ring[i] = chunk[read - ring.size + i].toFloat()
                            }
                        }
                        ringFilled = (ringFilled + read).coerceAtMost(WINDOW_SAMPLES)
                        if (ringFilled < WINDOW_SAMPLES) continue
                        val now = System.currentTimeMillis()
                        if (now < cooldownUntilMs) continue
                        val frameRms = rms(chunk, read)
                        val vadProb = vad?.updateShorts(chunk, read)
                        val speechActive = if (vadProb != null) vadProb >= VAD_THRESHOLD else frameRms >= MIN_SPEECH_RMS
                        if (speechActive) {
                            hangoverRemaining = HANGOVER_STEPS
                        } else if (hangoverRemaining > 0) {
                            hangoverRemaining--
                        } else {
                            hitStreak = 0
                            continue
                        }
                        if (shouldPauseNow()) break
                        val score = scoreWindow(ring)
                        if (score >= 0.25f) {
                            val vadLabel = vadProb?.let { "%.2f".format(it) } ?: "na"
                            RawLog.log("wake_score", "score=${"%.3f".format(score)} vad=$vadLabel rms=${frameRms.toInt()} streak=$hitStreak hang=$hangoverRemaining")
                        }
                        if (score >= THRESHOLD) {
                            hitStreak++
                            if (hitStreak >= REQUIRED_STREAK) {
                                hitStreak = 0
                                hangoverRemaining = 0
                                if (isCallNow()) break
                                cooldownUntilMs = now + COOLDOWN_MS
                                paused.set(true)
                                triggered = true
                                break
                            }
                        } else {
                            hitStreak = 0
                        }
                    }
                } catch (e: Exception) {
                    RawLog.log("wake_loop_error", "type=${e.javaClass.simpleName} ${powerState()}")
                    Log.d(TAG, "wake_loop_error type=${e.javaClass.simpleName}")
                } finally {
                    recorder?.let {
                        runCatching { it.stop() }
                        it.release()
                    }
                    runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                    synchronized(micLock) {
                        micHeld = false
                        micLock.notifyAll()
                    }
                }

                if (triggered && running.get() && !isCallNow()) {
                    RawLog.log("wake", "detected ${powerState()} wakeLock=${wakeLock != null}")
                    Log.d(TAG, "wake_triggered")
                    onDetected()
                }
            }
        } finally {
            runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            closeSessions()
            running.set(false)
            Log.d(TAG, "wake_listen_stop")
        }
    }

    private fun scoreWindow(samples: FloatArray): Float {
        val ort = env ?: return 0f
        val mel = melSession ?: return 0f
        val emb = embSession ?: return 0f
        val wake = wakeSession ?: return 0f

        val melInputName = mel.inputNames.first()
        val embInputName = emb.inputNames.first()
        val wakeInputName = wake.inputNames.first()

        var melTensor: OnnxTensor? = null
        var melResult: OrtSession.Result? = null
        var embTensor: OnnxTensor? = null
        var embResult: OrtSession.Result? = null
        var wakeTensor: OnnxTensor? = null
        var wakeResult: OrtSession.Result? = null

        return try {
            melTensor = OnnxTensor.createTensor(
                ort,
                FloatBuffer.wrap(samples),
                longArrayOf(1L, samples.size.toLong()),
            )
            melResult = mel.run(mapOf(melInputName to melTensor))
            @Suppress("UNCHECKED_CAST")
            val melRaw = melResult[0].value as Array<Array<Array<FloatArray>>>
            val tSteps = melRaw[0][0].size
            if (tSteps < EMB_WINDOW) return 0f
            val mels = FloatArray(tSteps * MEL_BINS)
            for (t in 0 until tSteps) {
                val row = melRaw[0][0][t]
                val base = t * MEL_BINS
                for (b in 0 until MEL_BINS) {
                    mels[base + b] = row[b] / 10f + 2f
                }
            }

            val frameCount = (tSteps - EMB_WINDOW) / EMB_STRIDE + 1
            if (frameCount < WAKE_FRAMES) return 0f
            val embBatch = FloatArray(frameCount * EMB_WINDOW * MEL_BINS)
            val perFrame = EMB_WINDOW * MEL_BINS
            for (f in 0 until frameCount) {
                val srcStart = f * EMB_STRIDE * MEL_BINS
                System.arraycopy(mels, srcStart, embBatch, f * perFrame, perFrame)
            }
            embTensor = OnnxTensor.createTensor(
                ort,
                FloatBuffer.wrap(embBatch),
                longArrayOf(frameCount.toLong(), EMB_WINDOW.toLong(), MEL_BINS.toLong(), 1L),
            )
            embResult = emb.run(mapOf(embInputName to embTensor))
            @Suppress("UNCHECKED_CAST")
            val embRaw = embResult[0].value as Array<Array<Array<FloatArray>>>
            val wakeInput = FloatArray(WAKE_FRAMES * EMB_DIM)
            val startFrame = frameCount - WAKE_FRAMES
            for (i in 0 until WAKE_FRAMES) {
                val vec = embRaw[startFrame + i][0][0]
                System.arraycopy(vec, 0, wakeInput, i * EMB_DIM, EMB_DIM)
            }
            wakeTensor = OnnxTensor.createTensor(
                ort,
                FloatBuffer.wrap(wakeInput),
                longArrayOf(1L, WAKE_FRAMES.toLong(), EMB_DIM.toLong()),
            )
            wakeResult = wake.run(mapOf(wakeInputName to wakeTensor))
            @Suppress("UNCHECKED_CAST")
            val scoreOut = wakeResult[0].value as Array<FloatArray>
            scoreOut[0][0]
        } catch (e: Exception) {
            Log.d(TAG, "wake_score_error type=${e.javaClass.simpleName}")
            0f
        } finally {
            runCatching { wakeResult?.close() }
            runCatching { wakeTensor?.close() }
            runCatching { embResult?.close() }
            runCatching { embTensor?.close() }
            runCatching { melResult?.close() }
            runCatching { melTensor?.close() }
        }
    }

    private fun rms(pcm: ShortArray, count: Int): Double {
        if (count <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until count) {
            val s = pcm[i].toDouble()
            sum += s * s
        }
        return kotlin.math.sqrt(sum / count)
    }

    companion object {
        private const val TAG = "Maya"
        private const val SAMPLE_RATE = 16_000
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val WINDOW_SAMPLES = 32_000
        private const val STEP_SAMPLES = 1_280
        private const val MEL_BINS = 32
        private const val EMB_WINDOW = 76
        private const val EMB_STRIDE = 8
        private const val EMB_DIM = 96
        private const val WAKE_FRAMES = 16
        private const val THRESHOLD = 0.65f
        private const val REQUIRED_STREAK = 3
        private const val HANGOVER_STEPS = 25
        private const val COOLDOWN_MS = 3_000L
        private const val MIN_SPEECH_RMS = 120.0
        private const val VAD_THRESHOLD = 0.40f
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L

        internal fun shouldPause(paused: Boolean, callActive: Boolean): Boolean = paused || callActive
    }
}
