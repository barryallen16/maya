package app.maya.agent.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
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

    private val stopFlag = AtomicBoolean(false)
    private val playerLock = Any()
    private var activePlayer: MediaPlayer? = null
    private var activeLatch: CountDownLatch? = null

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
            activeLatch?.countDown()
            activeLatch = null
        }
    }

    fun playTone(tone: Tone) {
        val pcm = when (tone) {
            Tone.LISTEN_START -> buildTonePcm(listOf(523.25, 659.25), noteMs = 65)
            Tone.LISTEN_END -> buildTonePcm(listOf(659.25, 523.25), noteMs = 55)
            Tone.CONFIRM -> buildTonePcm(listOf(587.33, 783.99), noteMs = 65)
            Tone.ERROR -> buildTonePcm(listOf(329.63, 246.94), noteMs = 90)
        }
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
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

    @SuppressLint("MissingPermission")
    fun recordWav(
        context: Context? = null,
        maxDurationMs: Long = 7_000L,
        noSpeechTimeoutMs: Long = NO_SPEECH_TIMEOUT_MS,
        isCancelled: () -> Boolean = { false },
        onReady: (() -> Unit)? = null,
    ): ByteArray? {
        stopFlag.set(false)
        if (isCancelled()) return null
        val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val btRouted = audioManager?.let { enableBtMic(it) } ?: false
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
        if (minBuf <= 0) {
            if (btRouted) audioManager?.let { disableBtMic(it) }
            return null
        }
        val bufferSize = maxOf(minBuf * 2, 4096)
        val audioSource = if (btRouted) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC
        val recorder = AudioRecord(
            audioSource,
            SAMPLE_RATE,
            CHANNEL_IN,
            ENCODING,
            bufferSize,
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            if (btRouted) audioManager?.let { disableBtMic(it) }
            return null
        }
        onReady?.invoke()
        if (isCancelled()) {
            recorder.release()
            if (btRouted) audioManager?.let { disableBtMic(it) }
            return null
        }
        val pcm = ByteArrayOutputStream()
        val chunk = ByteArray(bufferSize)
        val startMs = System.currentTimeMillis()
        val deadline = startMs + maxDurationMs
        var heardSpeech = false
        var lastSpeechMs = startMs
        try {
            recorder.startRecording()
            while (!stopFlag.get() && !isCancelled()) {
                val now = System.currentTimeMillis()
                if (now >= deadline) break
                if (heardSpeech && now - lastSpeechMs >= SILENCE_STOP_MS) break
                if (!heardSpeech && now - startMs >= noSpeechTimeoutMs) return null
                val read = recorder.read(chunk, 0, chunk.size)
                if (read > 0) {
                    pcm.write(chunk, 0, read)
                    if (rmsPcm16(chunk, read) >= SPEECH_RMS_THRESHOLD) {
                        heardSpeech = true
                        lastSpeechMs = System.currentTimeMillis()
                    }
                } else if (read < 0) {
                    break
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            if (btRouted) audioManager?.let { disableBtMic(it) }
        }
        if (isCancelled() || !heardSpeech) return null
        val raw = pcm.toByteArray()
        if (raw.isEmpty()) return null
        return wrapWav(raw, SAMPLE_RATE, 1, 16)
    }

    @Suppress("DEPRECATION")
    private fun enableBtMic(am: AudioManager): Boolean {
        return runCatching {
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
                val hasBt = am.getDevices(AudioManager.GET_DEVICES_INPUTS).any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
                if (!hasBt) return@runCatching false
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
                true
            }
        }.getOrDefault(false)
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
            am.mode = AudioManager.MODE_NORMAL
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
        val tempFile = File(context.cacheDir, "maya_tts.wav")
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
            }
            player.setDataSource(tempFile.absolutePath)
            player.setOnCompletionListener { mp ->
                synchronized(playerLock) {
                    runCatching { mp.release() }
                    if (activePlayer === mp) {
                        activePlayer = null
                        activeLatch = null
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

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val SPEECH_RMS_THRESHOLD = 700.0
        private const val SILENCE_STOP_MS = 900L
        private const val NO_SPEECH_TIMEOUT_MS = 3_500L
        private const val MAX_PLAYBACK_WAIT_MS = 15_000L

        fun buildTonePcm(freqsHz: List<Double>, noteMs: Int, sampleRate: Int = SAMPLE_RATE): ByteArray {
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
                    val amp = sin(2.0 * PI * freq * i / sampleRate) * env * 0.25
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
