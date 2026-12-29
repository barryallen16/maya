package app.maya.probe

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build

/** Audio latency probes: capture first buffer/audible sample, playback first head position. No audio saved. */
internal object AudioTimingProbe {

    private const val CAPTURE_MAX_MS = 3000L
    private const val PLAYBACK_MAX_MS = 2000L
    private const val PLAY_BUFFER_MS = 100L

    data class CaptureResult(
        val ok: Boolean,
        val source: String,
        val route: String,
        val sampleRate: Int,
        val firstBufferMs: Long?,
        val firstAudibleMs: Long?,
        val status: String,
        val error: String? = null,
    )

    data class PlaybackResult(
        val ok: Boolean,
        val usage: String,
        val route: String,
        val sampleRate: Int,
        val firstPlaybackMs: Long?,
        val status: String,
        val error: String? = null,
    )

    private fun sourceValue(name: String): Int = when (name) {
        "voiceRecognition" -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        "voiceCommunication" -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
        "mic" -> MediaRecorder.AudioSource.MIC
        else -> MediaRecorder.AudioSource.DEFAULT
    }

    private fun usageValue(name: String): Int = when (name) {
        "voiceCommunication" -> AudioAttributes.USAGE_VOICE_COMMUNICATION
        "notification" -> AudioAttributes.USAGE_NOTIFICATION
        else -> AudioAttributes.USAGE_MEDIA
    }

    /** Applies the requested communication device on API 31+; returns whether it was applied. */
    private fun applyRoute(am: AudioManager, route: String): Boolean {
        if (route != "earpiece" && route != "speaker" && route != "bluetooth") return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val deviceType = when (route) {
            "earpiece" -> AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            "speaker" -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            else -> AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        val device = am.availableCommunicationDevices.firstOrNull { it.type == deviceType } ?: return false
        return am.setCommunicationDevice(device)
    }

    fun capture(ctx: Context, source: String, route: String, sampleRate: Int): CaptureResult {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        var routed = false
        var record: AudioRecord? = null
        try {
            routed = applyRoute(am, route)
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setSampleRate(sampleRate)
                .build()
            record = AudioRecord.Builder()
                .setAudioSource(sourceValue(source))
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096))
                .build()
            record.startRecording()
            val start = System.currentTimeMillis()
            var firstBufferMs: Long? = null
            var firstAudibleMs: Long? = null
            val buffer = ShortArray(maxOf(sampleRate / 10, 256))
            while (System.currentTimeMillis() - start < CAPTURE_MAX_MS) {
                val read = record.read(buffer, 0, buffer.size)
                val now = System.currentTimeMillis() - start
                if (read > 0) {
                    if (firstBufferMs == null) firstBufferMs = now
                    if (firstAudibleMs == null && (0 until read).any { buffer[it].toInt() != 0 }) firstAudibleMs = now
                    if (firstAudibleMs != null) break
                }
            }
            val status = if (firstAudibleMs != null) "OK" else "TIMEOUT"
            return CaptureResult(firstAudibleMs != null, source, if (routed) route else "none", sampleRate, firstBufferMs, firstAudibleMs, status)
        } catch (e: SecurityException) {
            return CaptureResult(false, source, route, sampleRate, null, null, "TIMEOUT", "PERMISSION")
        } catch (t: Throwable) {
            return CaptureResult(false, source, route, sampleRate, null, null, "TIMEOUT", t.javaClass.simpleName)
        } finally {
            try { record?.stop() } catch (_: Throwable) {}
            try { record?.release() } catch (_: Throwable) {}
            if (routed) {
                try { am.clearCommunicationDevice() } catch (_: Throwable) {}
            }
        }
    }

    fun playback(ctx: Context, usage: String, route: String, sampleRate: Int): PlaybackResult {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        var routed = false
        var track: AudioTrack? = null
        try {
            routed = applyRoute(am, route)
            val attributes = AudioAttributes.Builder()
                .setUsage(usageValue(usage))
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setSampleRate(sampleRate)
                .build()
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(sampleRate * 2 * 2, 4096))
                .build()
            val samples = maxOf((sampleRate * PLAY_BUFFER_MS / 1000).toInt(), 1)
            val tone = ShortArray(samples) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
            track.play()
            track.write(tone, 0, tone.size)
            val start = System.currentTimeMillis()
            var firstPlaybackMs: Long? = null
            while (System.currentTimeMillis() - start < PLAYBACK_MAX_MS) {
                if (track.playbackHeadPosition > 0) {
                    firstPlaybackMs = System.currentTimeMillis() - start
                    break
                }
                Thread.sleep(5)
            }
            val status = if (firstPlaybackMs != null) "OK" else "TIMEOUT"
            return PlaybackResult(firstPlaybackMs != null, usage, if (routed) route else "none", sampleRate, firstPlaybackMs, status)
        } catch (e: SecurityException) {
            return PlaybackResult(false, usage, route, sampleRate, null, "TIMEOUT", "PERMISSION")
        } catch (t: Throwable) {
            return PlaybackResult(false, usage, route, sampleRate, null, "TIMEOUT", t.javaClass.simpleName)
        } finally {
            try { track?.stop() } catch (_: Throwable) {}
            try { track?.release() } catch (_: Throwable) {}
            if (routed) {
                try { am.clearCommunicationDevice() } catch (_: Throwable) {}
            }
        }
    }
}
