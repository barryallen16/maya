package app.maya.stubs.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock

/**
 * Real media playback of silence: a MediaSession in PLAYING state plus an AudioTrack writing
 * zeros on the music stream, so `dumpsys media_session` shows PLAYING, AudioManager.isMusicActive
 * is true and media keys (Maya's "pause", "next") reach this app as they would the real one.
 * It runs as a mediaPlayback foreground service so playback survives the screen being covered.
 * It never requests audio focus, so other audio never pauses it.
 *
 * Apps that use it declare it in their manifest with foregroundServiceType="mediaPlayback".
 */
class PlaybackService : Service() {
    private var session: MediaSession? = null
    private var track: AudioTrack? = null
    @Volatile private var pumping = false
    private var pump: Thread? = null
    private var title = ""
    private var artist = ""
    private var itemId = ""
    private var positionMs = 0L
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                artist = intent.getStringExtra(EXTRA_ARTIST).orEmpty()
                itemId = intent.getStringExtra(EXTRA_ID).orEmpty()
                positionMs = 0L
                play("app")
            }
            ACTION_RESUME -> play("app")
            ACTION_PAUSE -> pause("app")
            ACTION_STOP -> stop("app")
            else -> if (session == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ensureSession(): MediaSession = session ?: MediaSession(this, "StubPlayback").also { s ->
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = play("media_button")
            override fun onPause() = pause("media_button")
            override fun onStop() = stop("media_button")
            override fun onSkipToNext() = skip("next")
            override fun onSkipToPrevious() = skip("previous")
        }, Handler(Looper.getMainLooper()))
        s.isActive = true
        session = s
    }

    private fun play(source: String) {
        val s = ensureSession()
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, itemId)
                .build(),
        )
        startForeground(NOTIFICATION_ID, notification(s), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        val audio = startSilence()
        startedAt = SystemClock.elapsedRealtime()
        setState(PlaybackState.STATE_PLAYING)
        EventLog.record(this, "playback", linkedMapOf("state" to "playing", "source" to source, "title" to title, "artist" to artist, "id" to itemId, "audio" to audio))
    }

    private fun pause(source: String) {
        if (session == null) return
        positionMs += SystemClock.elapsedRealtime() - startedAt
        stopSilence(pauseOnly = true)
        setState(PlaybackState.STATE_PAUSED)
        EventLog.record(this, "playback", linkedMapOf("state" to "paused", "source" to source, "title" to title))
    }

    private fun stop(source: String) {
        stopSilence(pauseOnly = false)
        session?.let {
            setState(PlaybackState.STATE_STOPPED)
            it.isActive = false
            it.release()
        }
        session = null
        EventLog.record(this, "playback", linkedMapOf("state" to "stopped", "source" to source, "title" to title))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun skip(direction: String) {
        EventLog.record(this, "playback", linkedMapOf("state" to "skip", "source" to "media_button", "direction" to direction, "title" to title))
    }

    private fun setState(state: Int) {
        currentState = state
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(state, positionMs, if (state == PlaybackState.STATE_PLAYING) 1f else 0f)
                .build(),
        )
        main.post { listeners.toList().forEach { it(state) } }
    }

    /** Starts writing silence; false when this device has no audio output. */
    private fun startSilence(): Boolean {
        if (pumping) return true
        val t = track ?: runCatching {
            val rate = 44_100
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(min * 2)
                .build()
        }.getOrNull()?.also { track = it } ?: return false
        return runCatching {
            t.play()
            pumping = true
            pump = Thread({
                // 4096 bytes is about 23 ms of 44.1 kHz stereo PCM16. A write normally blocks for
                // that long; without an audio device (emulator -no-audio) it may return at once,
                // so pace the loop instead of spinning a CPU.
                val zeros = ByteArray(4096)
                while (pumping) {
                    val t0 = SystemClock.elapsedRealtime()
                    if (t.write(zeros, 0, zeros.size) < 0) break
                    if (SystemClock.elapsedRealtime() - t0 < 5) Thread.sleep(20)
                }
            }, "silence").apply { start() }
            true
        }.getOrDefault(false)
    }

    private fun stopSilence(pauseOnly: Boolean) {
        pumping = false
        pump?.join(500)
        pump = null
        track?.let {
            runCatching { if (pauseOnly) it.pause() else it.stop() }
            if (!pauseOnly) {
                it.release()
                track = null
            }
        }
    }

    private fun notification(s: MediaSession): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW))
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(artist)
            .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken))
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopSilence(pauseOnly = false)
        session?.release()
        session = null
        currentState = PlaybackState.STATE_NONE
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "app.maya.stubs.action.PLAY"
        const val ACTION_RESUME = "app.maya.stubs.action.RESUME"
        const val ACTION_PAUSE = "app.maya.stubs.action.PAUSE"
        const val ACTION_STOP = "app.maya.stubs.action.STOP"
        const val EXTRA_TITLE = "title"
        const val EXTRA_ARTIST = "artist"
        const val EXTRA_ID = "id"
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 7
        private val main = Handler(Looper.getMainLooper())
        private val listeners = LinkedHashSet<(Int) -> Unit>()

        @Volatile
        var currentState: Int = PlaybackState.STATE_NONE
            private set

        fun play(context: Context, id: String, title: String, artist: String) {
            context.startForegroundService(
                Intent(context, PlaybackService::class.java).setAction(ACTION_PLAY)
                    .putExtra(EXTRA_ID, id).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_ARTIST, artist),
            )
        }

        fun send(context: Context, action: String) {
            context.startService(Intent(context, PlaybackService::class.java).setAction(action))
        }

        /** Main-thread callback on every state change; remove it in onDestroy. */
        fun addListener(l: (Int) -> Unit) { listeners.add(l) }
        fun removeListener(l: (Int) -> Unit) { listeners.remove(l) }
    }
}
