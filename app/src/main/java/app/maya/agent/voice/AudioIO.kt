package app.maya.agent.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

class AudioIO {
    private val stopFlag = AtomicBoolean(false)
    private val playerLock = Any()
    private var activePlayer: MediaPlayer? = null

    fun stopRecording() {
        stopFlag.set(true)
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
        }
    }

    @SuppressLint("MissingPermission")
    fun recordWav(context: Context? = null, maxDurationMs: Long = 7_000L): ByteArray? {
        stopFlag.set(false)
        val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val btRouted = audioManager?.let { enableBtMic(it) } ?: false
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
        if (minBuf <= 0) {
            if (btRouted && audioManager != null) disableBtMic(audioManager)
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
            if (btRouted && audioManager != null) disableBtMic(audioManager)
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
            while (!stopFlag.get()) {
                val now = System.currentTimeMillis()
                if (now >= deadline) break
                if (heardSpeech && now - lastSpeechMs >= SILENCE_STOP_MS) break
                if (!heardSpeech && now - startMs >= NO_SPEECH_TIMEOUT_MS) return null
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
            if (btRouted && audioManager != null) disableBtMic(audioManager)
        }
        if (!heardSpeech) return null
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

    fun playAudio(context: Context, audioBytes: ByteArray): Boolean {
        if (audioBytes.isEmpty()) return false
        stopPlayback()
        val tempFile = File(context.cacheDir, "maya_tts.wav")
        return try {
            tempFile.writeBytes(audioBytes)
            val player = MediaPlayer()
            synchronized(playerLock) {
                activePlayer = player
            }
            player.setDataSource(tempFile.absolutePath)
            player.setOnCompletionListener { mp ->
                synchronized(playerLock) {
                    mp.release()
                    if (activePlayer === mp) activePlayer = null
                }
                tempFile.delete()
            }
            player.setOnErrorListener { mp, _, _ ->
                synchronized(playerLock) {
                    mp.release()
                    if (activePlayer === mp) activePlayer = null
                }
                tempFile.delete()
                true
            }
            player.prepare()
            player.start()
            true
        } catch (_: IOException) {
            stopPlayback()
            tempFile.delete()
            false
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val SPEECH_RMS_THRESHOLD = 700.0
        private const val SILENCE_STOP_MS = 900L
        private const val NO_SPEECH_TIMEOUT_MS = 3_500L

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
