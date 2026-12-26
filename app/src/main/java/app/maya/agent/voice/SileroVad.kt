package app.maya.agent.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.Closeable
import java.nio.FloatBuffer

class SileroVad private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    private val srTensor: OnnxTensor,
) : Closeable {
    private val state = FloatArray(STATE_SIZE)
    private val context = FloatArray(CONTEXT_SAMPLES)
    private val frame = FloatArray(FRAME_SAMPLES)
    private val inputBuf = FloatArray(CONTEXT_SAMPLES + FRAME_SAMPLES)
    private val stateShape = longArrayOf(2L, 1L, 128L)
    private val inputShape = longArrayOf(1L, (CONTEXT_SAMPLES + FRAME_SAMPLES).toLong())
    private var frameFilled = 0
    private var lastProb = 0f

    fun reset() {
        state.fill(0f)
        context.fill(0f)
        frame.fill(0f)
        frameFilled = 0
        lastProb = 0f
    }

    fun updateShorts(samples: ShortArray, count: Int): Float {
        var idx = 0
        var maxProb = -1f
        while (idx < count) {
            val take = minOf(FRAME_SAMPLES - frameFilled, count - idx)
            for (i in 0 until take) {
                frame[frameFilled + i] = samples[idx + i] / 32768f
            }
            frameFilled += take
            idx += take
            if (frameFilled == FRAME_SAMPLES) {
                val p = runFrame()
                if (p > maxProb) maxProb = p
                frameFilled = 0
            }
        }
        return if (maxProb >= 0f) maxProb else lastProb
    }

    data class VadStats(
        val activeFrames: Int,
        val totalFrames: Int,
        val maxProb: Float,
        val meanProb: Float,
    ) {
        fun isSustainedSpeech(): Boolean =
            activeFrames >= 2 || (meanProb >= SUSTAINED_MEAN_THRESHOLD && maxProb >= SUSTAINED_MAX_THRESHOLD)
    }

    fun updateBytesDetailed(bytes: ByteArray, length: Int, threshold: Float = DEFAULT_SPEECH_THRESHOLD): VadStats {
        val sampleCount = length / 2
        var idx = 0
        var active = 0
        var total = 0
        var maxProb = 0f
        var sumProb = 0f
        while (idx < sampleCount) {
            val take = minOf(FRAME_SAMPLES - frameFilled, sampleCount - idx)
            for (i in 0 until take) {
                val bi = (idx + i) * 2
                val s = ((bytes[bi + 1].toInt() shl 8) or (bytes[bi].toInt() and 0xFF)).toShort()
                frame[frameFilled + i] = s / 32768f
            }
            frameFilled += take
            idx += take
            if (frameFilled == FRAME_SAMPLES) {
                val p = runFrame()
                if (p > maxProb) maxProb = p
                sumProb += p
                total++
                if (p >= threshold) active++
                frameFilled = 0
            }
        }
        return if (total > 0) {
            VadStats(active, total, maxProb, sumProb / total)
        } else {
            VadStats(if (lastProb >= threshold) 1 else 0, 1, lastProb, lastProb)
        }
    }

    fun updateBytes(bytes: ByteArray, length: Int): Float = updateBytesDetailed(bytes, length).maxProb

    private fun runFrame(): Float {
        System.arraycopy(context, 0, inputBuf, 0, CONTEXT_SAMPLES)
        System.arraycopy(frame, 0, inputBuf, CONTEXT_SAMPLES, FRAME_SAMPLES)

        var inputTensor: OnnxTensor? = null
        var stateTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        return try {
            inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(inputBuf), inputShape)
            stateTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(state), stateShape)
            result = session.run(
                mapOf(
                    "input" to inputTensor,
                    "state" to stateTensor,
                    "sr" to srTensor,
                ),
            )
            @Suppress("UNCHECKED_CAST")
            val out = result[0].value as Array<FloatArray>
            @Suppress("UNCHECKED_CAST")
            val nextState = result[1].value as Array<Array<FloatArray>>
            var pos = 0
            for (i in 0 until 2) {
                val row = nextState[i][0]
                System.arraycopy(row, 0, state, pos, 128)
                pos += 128
            }
            System.arraycopy(inputBuf, FRAME_SAMPLES, context, 0, CONTEXT_SAMPLES)
            lastProb = out[0][0]
            lastProb
        } catch (e: Exception) {
            Log.d(TAG, "vad_run_error type=${e.javaClass.simpleName}")
            lastProb
        } finally {
            runCatching { result?.close() }
            runCatching { stateTensor?.close() }
            runCatching { inputTensor?.close() }
        }
    }

    override fun close() {
        runCatching { srTensor.close() }
        runCatching { session.close() }
    }

    companion object {
        private const val TAG = "Maya"
        private const val ASSET_PATH = "onnx/silero_vad.onnx"
        private const val SAMPLE_RATE = 16_000L
        private const val FRAME_SAMPLES = 512
        private const val CONTEXT_SAMPLES = 64
        private const val STATE_SIZE = 2 * 1 * 128
        private const val DEFAULT_SPEECH_THRESHOLD = 0.50f
        private const val SUSTAINED_MEAN_THRESHOLD = 0.40f
        private const val SUSTAINED_MAX_THRESHOLD = 0.55f

        fun create(context: Context): SileroVad? {
            return runCatching {
                val env = OrtEnvironment.getEnvironment()
                val bytes = context.assets.open(ASSET_PATH).use { it.readBytes() }
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(1)
                    setInterOpNumThreads(1)
                }
                val session = env.createSession(bytes, opts)
                opts.close()
                val srTensor = OnnxTensor.createTensor(env, SAMPLE_RATE)
                SileroVad(env, session, srTensor)
            }.onFailure { e ->
                Log.d(TAG, "vad_init_error type=${e.javaClass.simpleName}")
            }.getOrNull()
        }
    }
}
